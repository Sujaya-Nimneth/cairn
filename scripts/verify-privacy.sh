#!/usr/bin/env bash
# Verifies offline-only invariants across manifests, packaged APKs,
# Gradle build files, resolved runtime dependency graphs, and app sources.
#
# Usage:
#   ./scripts/verify-privacy.sh [--strict] [--self-test]
#
# Options:
#   --strict     Require built debug/release merged manifests, APKs, aapt/aapt2,
#                and live Gradle runtime dependency resolution to be present and pass.
#   --self-test  Run disposable fixture self-tests for positive and negative cases.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

exec python3 - "$ROOT" "$@" <<'PY'
from __future__ import annotations

import os
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"

FORBIDDEN_PERMISSIONS = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_WIFI_STATE",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_BACKGROUND_LOCATION",
}

FORBIDDEN_BUILD_TOKENS = (
    "com.google.firebase",
    "com.google.android.gms",
    "com.facebook",
    "com.appsflyer",
    "io.sentry",
    "com.bugsnag",
    "com.newrelic",
    "com.amplitude",
    "com.mixpanel",
    "com.segment",
    "com.adjust",
    "com.squareup.okhttp",
    "com.squareup.okhttp3",
    "com.squareup.retrofit2",
    "io.ktor:ktor-client",
    "io.ktor.client",
    "com.android.volley",
    "org.chromium.net",
    "cz.msebera.android.httpclient",
    "org.apache.httpcomponents",
)

FORBIDDEN_DEP_GROUPS = (
    "com.google.firebase:",
    "com.google.android.gms:",
    "com.facebook.",
    "com.appsflyer:",
    "io.sentry:",
    "com.bugsnag:",
    "com.newrelic.",
    "com.amplitude:",
    "com.mixpanel.",
    "com.segment.",
    "com.adjust.",
    "com.squareup.okhttp:",
    "com.squareup.okhttp3:",
    "com.squareup.retrofit2:",
    "io.ktor:ktor-client",
    "com.android.volley:",
    "org.chromium.net:",
    "cz.msebera.android.httpclient:",
    "org.apache.httpcomponents:",
)

SOURCE_CODE_PATTERN = re.compile(
    r"\b(?:HttpURLConnection|HttpsURLConnection|OkHttpClient|Retrofit|"
    r"java\.net\.(?:Socket|ServerSocket|DatagramSocket|URL)|InetAddress|WebView|CronetEngine|Volley|"
    r"android\.util\.Log|System\.out\.print)\b|"
    r"\b(?:URL|Log\.[dviwe]|println)\s*\("
)

DEP_COORD_PATTERN = re.compile(r"([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+)(?::[^\s()]+)?")


def parse_manifest_issues(manifest_path: Path, label: str, is_release: bool = False) -> list[str]:
    issues: list[str] = []
    if not manifest_path.is_file():
        return [f"Missing manifest: {label} ({manifest_path})"]

    try:
        tree = ET.parse(manifest_path)
    except ET.ParseError as exc:
        return [f"Invalid XML in {label} ({manifest_path}): {exc}"]

    root = tree.getroot()
    for tag in ("uses-permission", "uses-permission-sdk-23"):
        for elem in root.findall(tag):
            perm_name = (
                elem.attrib.get(f"{ANDROID_NS}name")
                or elem.attrib.get("android:name")
                or elem.attrib.get("name")
                or ""
            ).strip()
            if perm_name in FORBIDDEN_PERMISSIONS:
                issues.append(f"Forbidden permission {perm_name} declared in {label} ({manifest_path})")

    app_elem = root.find("application")
    if app_elem is None:
        issues.append(f"Missing <application> element in {label} ({manifest_path})")
    else:
        def attr(name: str) -> str | None:
            return (
                app_elem.attrib.get(f"{ANDROID_NS}{name}")
                or app_elem.attrib.get(f"android:{name}")
                or app_elem.attrib.get(name)
            )

        allow_backup = attr("allowBackup")
        if allow_backup != "false":
            issues.append(
                f"Expected android:allowBackup=\"false\" in {label} ({manifest_path}), found {allow_backup!r}"
            )
        full_backup = attr("fullBackupContent")
        if full_backup != "false":
            issues.append(
                f"Expected android:fullBackupContent=\"false\" in {label} ({manifest_path}), found {full_backup!r}"
            )
        cleartext = attr("usesCleartextTraffic")
        if cleartext != "false":
            issues.append(
                f"Expected android:usesCleartextTraffic=\"false\" in {label} ({manifest_path}), found {cleartext!r}"
            )
        extraction_rules = attr("dataExtractionRules")
        if not extraction_rules:
            issues.append(
                f"Expected android:dataExtractionRules to be set in {label} ({manifest_path})"
            )
        if is_release and attr("debuggable") == "true":
            issues.append(
                f"Release manifest must not set android:debuggable=\"true\" in {label} ({manifest_path})"
            )

    return issues


def find_aapt_binary() -> tuple[str, str] | None:
    sdk_roots: list[Path] = []
    for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        val = os.environ.get(env_var)
        if val:
            sdk_roots.append(Path(val))
    sdk_roots.extend(
        [
            Path.home() / "Library" / "Android" / "sdk",
            Path.home() / "Android" / "Sdk",
            Path("/usr/local/lib/android/sdk"),
        ]
    )

    candidates: list[tuple[tuple[int, ...], str, str]] = []
    for sdk_root in sdk_roots:
        build_tools = sdk_root / "build-tools"
        if not build_tools.is_dir():
            continue
        for version_dir in build_tools.iterdir():
            if not version_dir.is_dir():
                continue
            version_parts: list[int] = []
            for part in re.split(r"[.\-]", version_dir.name):
                if part.isdigit():
                    version_parts.append(int(part))
                else:
                    version_parts.append(0)
            for tool_name in ("aapt", "aapt2"):
                tool_path = version_dir / tool_name
                if tool_path.is_file() and os.access(tool_path, os.X_OK):
                    candidates.append((tuple(version_parts), tool_name, str(tool_path)))

    if candidates:
        # Prefer highest build-tools version, then aapt over aapt2.
        candidates.sort(key=lambda item: (item[0], 1 if item[1] == "aapt" else 0), reverse=True)
        _, name, path = candidates[0]
        return name, path

    for tool_name in ("aapt", "aapt2"):
        found = shutil.which(tool_name)
        if found:
            return tool_name, found
    return None


def inspect_apk_permissions(apk_path: Path, aapt_tool: tuple[str, str]) -> list[str]:
    issues: list[str] = []
    _, tool_path = aapt_tool
    proc = subprocess.run(
        [tool_path, "dump", "permissions", str(apk_path)],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        stderr = (proc.stderr or proc.stdout).strip()
        return [f"Failed to inspect APK permissions with {tool_path} for {apk_path}: {stderr}"]

    for line in proc.stdout.splitlines():
        match = re.search(r"uses-permission:\s*name='([^']+)'", line)
        if not match:
            match = re.search(r"uses-permission:\s*name=([^\s]+)", line)
        if match:
            perm = match.group(1).strip("'\"")
            if perm in FORBIDDEN_PERMISSIONS:
                issues.append(f"Forbidden packaged APK permission {perm} in {apk_path}")
    return issues


def scan_build_files(root: Path) -> list[str]:
    issues: list[str] = []
    scan_dirs = [root / "app", root / "gradle"]
    for base in scan_dirs:
        if not base.exists():
            continue
        for file_path in sorted(base.rglob("*")):
            if not file_path.is_file():
                continue
            if file_path.name.endswith(".gradle.kts") or file_path.name.endswith(".toml"):
                text = file_path.read_text(encoding="utf-8", errors="ignore")
                for token in FORBIDDEN_BUILD_TOKENS:
                    if token in text:
                        issues.append(f"Forbidden dependency reference '{token}' in {file_path}")
    return issues


def scan_resolved_dependency_text(deps_text: str, configuration: str) -> list[str]:
    issues: list[str] = []
    for line in deps_text.splitlines():
        stripped = line.lstrip()
        if "+--- " not in stripped and "\\--- " not in stripped:
            continue
        for match in DEP_COORD_PATTERN.finditer(stripped):
            coord = match.group(1).lower()
            for prefix in FORBIDDEN_DEP_GROUPS:
                if coord.startswith(prefix):
                    issues.append(
                        f"Forbidden resolved runtime dependency '{coord}' in {configuration}"
                    )
    return issues


def resolve_gradle_dependencies(root: Path, configuration: str) -> tuple[str | None, str | None]:
    gradlew = root / "gradlew"
    if not gradlew.is_file():
        return None, f"Missing Gradle wrapper: {gradlew}"
    proc = subprocess.run(
        [str(gradlew), "-q", ":app:dependencies", "--configuration", configuration],
        cwd=str(root),
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()
        return None, f"Failed to resolve {configuration} via gradlew: {detail}"
    return proc.stdout, None


def scan_kotlin_sources(root: Path) -> list[str]:
    issues: list[str] = []
    src_main = root / "app" / "src" / "main"
    if not src_main.exists():
        return issues
    for file_path in sorted(src_main.rglob("*")):
        if not file_path.is_file():
            continue
        if file_path.suffix not in (".kt", ".java"):
            continue
        content = file_path.read_text(encoding="utf-8", errors="ignore")
        match = SOURCE_CODE_PATTERN.search(content)
        if match:
            issues.append(f"Forbidden network/WebView symbol '{match.group(0)}' in {file_path}")
    return issues


def run_verification(
    root: Path,
    strict: bool,
    synthetic_deps: dict[str, str] | None = None,
    require_apks: bool = True,
) -> tuple[list[str], list[str]]:
    issues: list[str] = []
    notes: list[str] = []

    source_manifest = root / "app" / "src" / "main" / "AndroidManifest.xml"
    issues.extend(parse_manifest_issues(source_manifest, "source AndroidManifest.xml"))

    merged_dir = root / "app" / "build" / "intermediates" / "merged_manifests"
    merged_manifests = sorted(merged_dir.rglob("AndroidManifest.xml")) if merged_dir.is_dir() else []
    if strict:
        variant_names = {p.as_posix() for p in merged_manifests}
        if not any("/debug/" in p for p in variant_names):
            issues.append(f"Strict mode: missing debug merged manifest under {merged_dir}")
        if not any("/release/" in p for p in variant_names):
            issues.append(f"Strict mode: missing release merged manifest under {merged_dir}")
    elif not merged_manifests:
        notes.append("Merged manifests not present yet; run debug/release build or pass --strict.")

    for mf in merged_manifests:
        rel = mf.relative_to(root)
        is_release = "/release/" in mf.as_posix()
        issues.extend(parse_manifest_issues(mf, f"merged manifest {rel}", is_release=is_release))

    apk_dir = root / "app" / "build" / "outputs" / "apk"
    apks = sorted(apk_dir.rglob("*.apk")) if apk_dir.is_dir() else []
    if require_apks:
        if strict:
            apk_paths = [p.as_posix() for p in apks]
            if not any("/debug/" in p for p in apk_paths):
                issues.append(f"Strict mode: missing debug APK under {apk_dir}")
            if not any("/release/" in p for p in apk_paths):
                issues.append(f"Strict mode: missing release APK under {apk_dir}")
        if apks:
            aapt_tool = find_aapt_binary()
            if aapt_tool is None:
                if strict:
                    issues.append("Strict mode: aapt/aapt2 binary not found in Android SDK or PATH")
                else:
                    notes.append("aapt/aapt2 not found; skipped APK permission inspection.")
            else:
                for apk in apks:
                    issues.extend(inspect_apk_permissions(apk, aapt_tool))

    issues.extend(scan_build_files(root))

    for config in ("releaseRuntimeClasspath", "debugRuntimeClasspath"):
        if synthetic_deps is not None:
            deps_text = synthetic_deps.get(config, "")
            err = None
        else:
            deps_text, err = resolve_gradle_dependencies(root, config)
        if err is not None:
            issues.append(err)
        elif deps_text is not None:
            issues.extend(scan_resolved_dependency_text(deps_text, config))

    issues.extend(scan_kotlin_sources(root))
    return issues, notes


def write_clean_fixture(base: Path) -> None:
    clean_manifest = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.USE_BIOMETRIC" />
    <application
        android:allowBackup="false"
        android:fullBackupContent="false"
        android:usesCleartextTraffic="false"
        android:dataExtractionRules="@xml/data_extraction_rules" />
</manifest>
"""
    manifest = base / "app" / "src" / "main" / "AndroidManifest.xml"
    manifest.parent.mkdir(parents=True, exist_ok=True)
    manifest.write_text(clean_manifest, encoding="utf-8")
    for variant, task_dir in (("debug", "processDebugManifest"), ("release", "processReleaseManifest")):
        merged = base / "app" / "build" / "intermediates" / "merged_manifests" / variant / task_dir / "AndroidManifest.xml"
        merged.parent.mkdir(parents=True, exist_ok=True)
        merged.write_text(clean_manifest, encoding="utf-8")
    gradle_kts = base / "app" / "build.gradle.kts"
    gradle_kts.write_text("// clean test fixture\n", encoding="utf-8")
    toml = base / "gradle" / "libs.versions.toml"
    toml.parent.mkdir(parents=True, exist_ok=True)
    toml.write_text("[versions]\nroom = \"2.7.2\"\n", encoding="utf-8")
    kt = base / "app" / "src" / "main" / "java" / "Example.kt"
    kt.parent.mkdir(parents=True, exist_ok=True)
    kt.write_text("class Example { fun greet() = \"offline\" }\n", encoding="utf-8")


def run_self_test() -> int:
    clean_deps = {
        "releaseRuntimeClasspath": "+--- androidx.room:room-runtime:2.7.2\n\\--- net.zetetic:sqlcipher-android:4.6.1\n",
        "debugRuntimeClasspath": "+--- androidx.room:room-runtime:2.7.2\n\\--- net.zetetic:sqlcipher-android:4.6.1\n",
    }

    with tempfile.TemporaryDirectory(prefix="cairn-privacy-selftest.") as tmp:
        root = Path(tmp)

        # Case 1: Clean fixture must pass.
        clean_dir = root / "clean"
        write_clean_fixture(clean_dir)
        issues, _ = run_verification(clean_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if issues:
            print(f"SELF-TEST FAIL (clean fixture unexpectedly failed): {issues}", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: clean fixture accepted")

        # Case 2: Multiline INTERNET permission in source AndroidManifest.xml must fail.
        multiline_dir = root / "multiline_manifest"
        write_clean_fixture(multiline_dir)
        (multiline_dir / "app" / "src" / "main" / "AndroidManifest.xml").write_text(
            """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission
        android:name="android.permission.INTERNET" />
    <application android:allowBackup="false" />
</manifest>
""",
            encoding="utf-8",
        )
        issues, _ = run_verification(multiline_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if not any("INTERNET" in issue for issue in issues):
            print("SELF-TEST FAIL: multiline INTERNET manifest was not rejected", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: multiline INTERNET source manifest rejected")

        # Case 3: INTERNET added only during manifest merging must fail.
        merged_dir = root / "merged_manifest"
        write_clean_fixture(merged_dir)
        (
            merged_dir
            / "app"
            / "build"
            / "intermediates"
            / "merged_manifests"
            / "release"
            / "processReleaseManifest"
            / "AndroidManifest.xml"
        ).write_text(
            """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission
        android:name="android.permission.INTERNET" />
    <application android:allowBackup="false" />
</manifest>
""",
            encoding="utf-8",
        )
        issues, _ = run_verification(merged_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if not any("merged manifest" in issue and "INTERNET" in issue for issue in issues):
            print("SELF-TEST FAIL: merged INTERNET manifest was not rejected", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: merged manifest INTERNET rejected")

        # Case 4: Disallowed transitive dependency in resolved graph must fail.
        transitive_dir = root / "transitive_dep"
        write_clean_fixture(transitive_dir)
        bad_deps = {
            "releaseRuntimeClasspath": "+--- androidx.room:room-runtime:2.7.2\n|    \\--- com.squareup.okhttp3:okhttp:4.12.0\n",
            "debugRuntimeClasspath": clean_deps["debugRuntimeClasspath"],
        }
        issues, _ = run_verification(transitive_dir, strict=True, synthetic_deps=bad_deps, require_apks=False)
        if not any("com.squareup.okhttp3:okhttp" in issue for issue in issues):
            print("SELF-TEST FAIL: disallowed transitive dependency was not rejected", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: disallowed transitive dependency rejected")

        # Case 5: Missing allowBackup="false" must fail.
        backup_dir = root / "missing_allow_backup"
        write_clean_fixture(backup_dir)
        (backup_dir / "app" / "src" / "main" / "AndroidManifest.xml").write_text(
            """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.USE_BIOMETRIC" />
    <application
        android:allowBackup="true"
        android:fullBackupContent="false"
        android:usesCleartextTraffic="false"
        android:dataExtractionRules="@xml/data_extraction_rules" />
</manifest>
""",
            encoding="utf-8",
        )
        issues, _ = run_verification(backup_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if not any("allowBackup" in issue for issue in issues):
            print("SELF-TEST FAIL: allowBackup=true was not rejected", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: allowBackup=true rejected")

        # Case 6: fullBackupContent="true", cleartext traffic, or missing dataExtractionRules must fail.
        manifest_flags_dir = root / "manifest_flags"
        write_clean_fixture(manifest_flags_dir)
        (manifest_flags_dir / "app" / "src" / "main" / "AndroidManifest.xml").write_text(
            """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.USE_BIOMETRIC" />
    <application
        android:allowBackup="false"
        android:fullBackupContent="true"
        android:usesCleartextTraffic="true" />
</manifest>
""",
            encoding="utf-8",
        )
        issues, _ = run_verification(manifest_flags_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if not (
            any("fullBackupContent" in issue for issue in issues)
            and any("usesCleartextTraffic" in issue for issue in issues)
            and any("dataExtractionRules" in issue for issue in issues)
        ):
            print(f"SELF-TEST FAIL: manifest privacy flags were not all rejected: {issues}", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: fullBackupContent, usesCleartextTraffic, and dataExtractionRules enforced")

        # Case 7: Release manifest with debuggable="true" must fail.
        release_dbg_dir = root / "release_debuggable"
        write_clean_fixture(release_dbg_dir)
        (
            release_dbg_dir
            / "app"
            / "build"
            / "intermediates"
            / "merged_manifests"
            / "release"
            / "processReleaseManifest"
            / "AndroidManifest.xml"
        ).write_text(
            """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.USE_BIOMETRIC" />
    <application
        android:allowBackup="false"
        android:fullBackupContent="false"
        android:usesCleartextTraffic="false"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:debuggable="true" />
</manifest>
""",
            encoding="utf-8",
        )
        issues, _ = run_verification(release_dbg_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if not any("debuggable" in issue for issue in issues):
            print("SELF-TEST FAIL: release debuggable=true was not rejected", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: release debuggable=true rejected")

        # Case 8: android.util.Log / println in app/src/main must fail.
        logging_dir = root / "logging_source"
        write_clean_fixture(logging_dir)
        (logging_dir / "app" / "src" / "main" / "java" / "Example.kt").write_text(
            'import android.util.Log\nclass Example { fun leak(s: String) = Log.d("Cairn", s) }\n',
            encoding="utf-8",
        )
        issues, _ = run_verification(logging_dir, strict=True, synthetic_deps=clean_deps, require_apks=False)
        if not any("Log" in issue for issue in issues):
            print("SELF-TEST FAIL: android.util.Log usage was not rejected", file=sys.stderr)
            return 1
        print("SELF-TEST PASS: android.util.Log source usage rejected")

    print("ALL PRIVACY SELF-TESTS PASSED.")
    return 0


def main(argv: list[str]) -> int:
    root = Path(argv[1])
    args = argv[2:]
    strict = False
    self_test = False
    for arg in args:
        if arg == "--strict":
            strict = True
        elif arg == "--self-test":
            self_test = True
        else:
            print(f"Unknown argument: {arg}", file=sys.stderr)
            return 2

    if self_test:
        return run_self_test()

    issues, notes = run_verification(root, strict=strict)
    for note in notes:
        print(f"NOTE: {note}")
    if issues:
        for issue in issues:
            print(f"FAIL: {issue}", file=sys.stderr)
        return 1

    print(
        "PASS: offline privacy verification succeeded"
        + (" (strict: manifests, APKs, runtime dependencies, sources)." if strict else ".")
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
PY
