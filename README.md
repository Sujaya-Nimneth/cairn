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
- Markdown-friendly text notes with debounced autosave
- Checklists with completed-last ordering, strikethrough, and long-press drag reorder
- Labels with drawer filtering; archive and trash with restore / permanent delete
- Instant offline search across titles, bodies, checklist items, and labels
- Filter chips for color, label, and note type
- 10 theme-aware note tints; five Astryx presets (Neutral, Stone, Matcha, Butter,
  dark-only Gothic) with light/dark/system mode
- Vault lock with passphrase, optional biometric unlock, manual lock, and auto-lock
  (immediate / 1 / 5 / 15 minutes)
- Encrypted `.enc.json` backups, plaintext JSON, and Markdown zip export/import via SAF
- Wipe-all-data panic action that removes the DB, preferences, and Keystore keys
- `FLAG_SECURE` on by default

## Privacy posture

| Control | Implementation |
| --- | --- |
| No network | `INTERNET` permission is absent from the manifest |
| Encrypted DB | Room + SQLCipher, random 256-bit DEK |
| Key wrapping | PBKDF2-HMAC-SHA256 600k + AES-256-GCM |
| Biometrics | Android Keystore `CryptoObject`, auth-per-use |
| Screen privacy | `FLAG_SECURE` + recents preview disabled |
| No cloud backup | `allowBackup=false` + extraction rules |
| No telemetry | No analytics/crash SDKs; dependency allowlist |

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and
[docs/SECURITY.md](docs/SECURITY.md) for the full design and threat model.

## Build

Requirements: JDK 21, Android SDK 35, Android Studio (or command-line tools).

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./scripts/verify-privacy.sh
```

The debug APK lands in `app/build/outputs/apk/debug/`.

### Verification status

Checked locally on 2026-12-09:

| Gate | Result |
| --- | --- |
| `:app:assembleDebug` | PASS |
| `:app:assembleRelease` (R8, resource shrinking) | PASS |
| `:app:testDebugUnitTest` | 55 tests, 0 failures |
| `:app:lintDebug` | PASS |
| `scripts/verify-privacy.sh` | PASS |
| APK manifest permissions | `USE_BIOMETRIC`, `USE_FINGERPRINT` (≤27) only; no network permissions |

The unit suite covers KDF determinism and salt uniqueness, AES-256-GCM round trips and
tamper detection, vault re-wrap, key-store zeroization, auto-lock boundaries, backup
envelope tampering, Markdown archive round trips, Markdown preview rendering, and checklist ordering.

### Runtime smoke test

Exercised on a headless AOSP ATD API 35 arm64 emulator through UIAutomator and logcat:

- Created a vault (PBKDF2 + SQLCipher), created Markdown and checklist notes, and
  verified autosave/persistence across a manual lock and unlock.
- Verified completed checklist items move to the bottom and expose a checked state.
- Searched notes (including a no-match state), created/assigned a label, filtered by
  label, navigated Archive and Trash, restored a trashed note, and switched themes
  with the choice persisted in DataStore.
- Verified immediate auto-lock on background, FLAG_SECURE on the locked window, and
  graceful handling when the system has no SAF file picker.
- Wiped all data and confirmed the app returned to first-run state with the database
  directory empty and DataStore cleared.
- Pulled the live database and WAL: the header was random (not `SQLite format 3`) and
  `grep` found no note title or body plaintext in either file.

## Project layout

```
app/src/main/java/com/cairn/notes
├── core/crypto      KDF, AES-GCM, zeroizable key store
├── core/session     Vault state machine, auto-lock policy
├── data             Room/SQLCipher, DataStore, SAF backups
├── domain           models + repository contracts
├── di               Hilt modules
└── ui/design/astryx tokens, themes, and Compose primitives
```

## License

Source is provided as-is for review and personal use. The Astryx name and design
system belong to Meta; this project is an independent Compose port of its public
token semantics, not an official Astryx package.
