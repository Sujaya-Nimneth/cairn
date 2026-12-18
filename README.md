<p align="center"><img src="assets/icon.svg" width="88" height="88" alt="Cairn icon"></p>

<h1 align="center">Cairn</h1>

<p align="center">A privacy-first, offline-only notes app for Android.<br/>
Kotlin · Jetpack Compose · Room + SQLCipher · Astryx design tokens</p>

---

Cairn is a Google Keep–style capture app with a zero-network, zero-knowledge vault.
Notes, checklists, and labels live in an AES-256 SQLCipher database. The vault key is
derived from your passphrase with PBKDF2-HMAC-SHA256 (600,000 iterations) and exists
only in memory while the app is unlocked. There is no `INTERNET` permission, no
analytics, and no crash reporting — by design, not by configuration.

## Features

- Quick capture bar and expanding FAB for text notes or checklists
- Masonry grid (2 columns on phones, 3–4 on tablets) with Pinned / Others sections and
  a single-column list toggle
- Markdown-friendly text notes with debounced autosave, save status tracking, unchanged
  timestamp preservation, and bounded lock-time flush coordination
- Checklists with completed-last ordering (new unchecked items inserted above completed
  items), strikethrough, long-press drag reorder, and accessible Move up / Move down actions
- Labels with atomic duplicate-safe creation, drawer filtering, archive, and trash with
  restore / permanent delete
- Instant offline search across titles, bodies, checklist items, and labels
- Filter chips for color, label, and note type
- 10 theme-aware note tints; five Astryx presets (Neutral, Stone, Matcha, Butter,
  dark-only Gothic) with light/dark/system mode
- Safe vault startup (never overwrites existing vaults on read/storage errors),
  passphrase & optional biometric unlock where lock events take precedence over in-flight opens
- Encrypted `.enc.json` backups (independent passphrase, v2/v1 AAD), lossless
  plaintext JSON, and Markdown zip export/import via SAF with explicit pre-picker
  plaintext consent and strict encrypted vs. plaintext import modes
- Verified, retryable wipe-all-data action persisted outside app data with resume on restart
- `FLAG_SECURE` on by default

## Privacy posture

| Control | Implementation |
| --- | --- |
| No network | `INTERNET` permission is absent from source, merged, and packaged manifests |
| Encrypted DB | Room + SQLCipher, random 256-bit DEK zeroized on lock and failed open |
| Key wrapping | PBKDF2-HMAC-SHA256 600k (`<= 5M` bound) + AES-256-GCM (v2 metadata-bound AAD, v1 compatible) |
| Biometrics | Android Keystore `CryptoObject`, auth-per-use across dual rotating aliases (`v1`/`v2`) |
| Screen privacy | `FLAG_SECURE` + recents preview disabled |
| No cloud backup | `allowBackup=false` + `fullBackupContent=false` + `dataExtractionRules` |
| No telemetry | No analytics/crash SDKs; checked against resolved Gradle runtime classpaths |

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and
[docs/SECURITY.md](docs/SECURITY.md) for the full design and threat model.

## Build

Requirements: JDK 21, Android SDK 35, Android Studio (or command-line tools).

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:compileDebugAndroidTestKotlin
./scripts/verify-privacy.sh --self-test
./scripts/verify-privacy.sh --strict
```

The debug APK lands in `app/build/outputs/apk/debug/`, and the unsigned release APK
lands in `app/build/outputs/apk/release/`. GitHub Actions (`.github/workflows/ci.yml`)
runs the unit tests, lint, debug/release builds, instrumentation compile, R8 warning
check, and strict privacy checks on pushes and pull requests.

### Verification status

Verified on 2026-12-18 (AGP `8.10.1`, Kotlin `2.2.0`, Gradle `8.11.1`, JDK 21):

| Gate | Result |
| --- | --- |
| `:app:testDebugUnitTest` | 107 tests across 14 suites, 0 failures |
| `:app:lintDebug` | PASS (0 errors; only `OldTargetApi` non-dependency warning) |
| `:app:assembleDebug` | PASS |
| `:app:assembleRelease` | PASS (R8 + resource shrinking, 0 R8 error warnings; unsigned) |
| `:app:compileDebugAndroidTestKotlin` | PASS |
| `:app:connectedDebugAndroidTest` (`Pixel_API_35` AVD, Android 15 / API 35) | 6 tests, 0 failures |
| `scripts/verify-privacy.sh --self-test` | 5/5 fixture checks PASS |
| `scripts/verify-privacy.sh --strict` | PASS (manifests, packaged debug/release APKs, runtime classpaths, sources) |
| Packaged APK permissions (`aapt`) | `USE_BIOMETRIC`, `USE_FINGERPRINT` (<=27), `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` only |

The unit suite covers KDF determinism/bounds, AES-256-GCM round trips and tamper
detection, vault creation/startup recovery, lock precedence during open/biometric unlock,
key-store zeroization, retryable wipe state transitions, auto-lock boundaries, backup
envelope/codec structural validation, lossless export/import limits and conflict rules,
editor dirty/saving/timestamp behavior, label creation atomicity, Markdown preview
bounding, and checklist ordering.

The instrumentation suite runs against real SQLCipher on Android and verifies schema
`1 -> 2` migration (`index_notes_isTrashed_isArchived_isPinned_updatedAt`, foreign-key
cascades, WAL reopen), `DatabaseProvider` passphrase buffer zeroization on close and
bad-key open, lossless round-trips for encrypted JSON, plaintext JSON, and Markdown
ZIP (with Unicode and 64-char prefix labels), transaction rollback on invalid/tampered
imports, missing-URI failure handling, and concurrent duplicate label atomicity.

### Historical runtime smoke test

Previously exercised on 2026-12-09 on a headless AOSP ATD API 35 arm64 emulator
through UIAutomator and logcat (prior to the 2026-12-18 hardening changes):

- Verified vault creation, Markdown/checklist autosave across lock/unlock, checklist
  reordering, search/labels/archive/trash/themes, immediate auto-lock on background,
  `FLAG_SECURE` on the locked window, missing SAF picker handling, wipe clearing DB and
  DataStore, and absence of plaintext headers/note text in DB/WAL files on disk.

## Release signing & upgrade runbook

1. **Keep signing secrets outside git.** Supply the release keystore path, store
   password, key alias, and key password via local gitignored files or CI/release
   environment variables — never commit keystores or credentials into the repository.
2. **Verify the signed release artifact.** After signing, run:
   - `apksigner verify <signed-apk>`
   - `aapt dump permissions <signed-apk>` (confirm zero network permissions)
   - `zipalign -c -P 16 -v 4 <signed-apk>`
   Record the APK SHA-256 checksum, `app/build/outputs/mapping/release/mapping.txt`,
   and the passing verification output with the release tag.
3. **Test in-place upgrades.** Before distributing a signed update, install the
   previous signed build with populated notes/checklists/labels, install the new build
   in place, and confirm unlock, notes, search, backup, and wipe succeed.
4. **Migration safety.** Never advise uninstalling or clearing app storage to work
   around a failed schema or vault migration. Halt rollout, preserve the existing
   files (`cairn.db*` and DataStore preferences), and ship a forward migration fix
   verified against a disposable copy first.

## Project layout

```
app/src/main/java/com/cairn/notes
├── core/crypto      KDF, AES-GCM, Keystore biometric wrapper, zeroizable key store
├── core/session     Vault state machine, auto-lock policy, wipe marker, save coordination
├── data             Room/SQLCipher, DataStore, SAF backup limits & transfer processor, repos
├── domain           models + repository contracts + pure policies
├── di               Hilt modules
└── ui/design/astryx tokens, themes, and Compose primitives
```

## License

Source is provided as-is for review and personal use. The Astryx name and design
system belong to Meta; this project is an independent Compose port of its public
token semantics, not an official Astryx package.
