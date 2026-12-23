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
- Instant offline search across titles, bodies, checklist items, and labels; filter chips
  for color, label, and note type
- 10 theme-aware note tints; five Astryx presets (Neutral, Stone, Matcha, Butter,
  dark-only Gothic) with light/dark/system mode
- Safe vault startup (fails closed on read/storage errors without overwriting existing
  vaults), passphrase & optional biometric unlock where lock events take precedence over
  in-flight opens
- Encrypted `.enc.json` backups (independent passphrase, v2/v1 AAD), lossless plaintext
  JSON, and Markdown ZIP export/import via SAF with explicit pre-picker plaintext consent
  and strict encrypted vs. plaintext import modes
- Verified, retryable wipe-all-data action persisted outside app data with resume on restart
- `FLAG_SECURE` on by default

## Privacy posture

| Control | Implementation |
| --- | --- |
| No network | `INTERNET` permission absent from source, merged, and packaged manifests |
| Encrypted DB | Room + SQLCipher, random 256-bit DEK zeroized on lock and failed open |
| Key wrapping | PBKDF2-HMAC-SHA256 600k (`<= 5M` bound) + AES-256-GCM (v2 metadata-bound AAD, v1 compatible) |
| Biometrics | Android Keystore `CryptoObject`, auth-per-use across dual rotating aliases (`v1`/`v2`) |
| Screen privacy | `FLAG_SECURE` + recents preview disabled |
| No cloud backup | `allowBackup=false`, `fullBackupContent=false`, `usesCleartextTraffic=false`, `dataExtractionRules` |
| No telemetry | No analytics/crash/network SDKs or logging; enforced by `verify-privacy.sh --strict` |

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for design invariants and
[docs/SECURITY.md](docs/SECURITY.md) for the threat model and known limitations.

## Build & verify

Requirements: JDK 21 (e.g., Android Studio JBR), Android SDK 35.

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
lands in `app/build/outputs/apk/release/`. CI (`.github/workflows/ci.yml`) runs unit
tests (including `ArchitectureRulesTest`), lint, debug/release builds, instrumentation
compile, R8 warning check, and strict privacy checks on pushes and pull requests.

To run SQLCipher instrumentation tests on a connected device or API 35 emulator:

```bash
./gradlew :app:connectedDebugAndroidTest
```

## Release signing & upgrade runbook

1. **Keep signing secrets outside git.** Supply the release keystore path, store
   password, key alias, and key password via local gitignored files (`*.jks`,
   `*.keystore`, `keystore.properties`) or CI environment variables — never commit
   keystores or credentials.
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

## License

Source is provided as-is for review and personal use. The Astryx name and design
system belong to Meta; this project is an independent Compose port of its public
token semantics, not an official Astryx package.
