# Cairn — Architecture

Cairn is an offline-only, privacy-first notes app for Android. This document captures
the non-goals, architectural invariants, cryptographic lifecycle, and UI taste rules
that automated checks alone cannot express.

## 1. Design goals & non-goals

| Goal | Consequence |
| --- | --- |
| The app can never phone home | No `INTERNET` permission, no analytics, no crash reporting, no runtime font or asset fetches |
| Content is unreadable at rest | Room over SQLCipher (AES-256), passphrase-derived keys, no plaintext spill files |
| Zero-knowledge vault | Only wrapped key material is persisted; passphrase and raw keys live in RAM only and are zero-filled on lock |
| Google Keep speed with Astryx calm | Masonry capture-first grid, instant local search, dense non-card chrome |
| Theme-agnostic screens | All visual values resolve through `AstryxTheme` tokens; presets are the only raw-color boundary |
| Auditable dependency surface | AndroidX + SQLCipher + Hilt + Compose only; no Play Services, no proprietary SDKs |

**Non-goals:** sync, sharing, collaboration, attachments, reminders, widgets, and
anything network-backed. Each would require reopening the threat model.

## 2. Module & layer boundaries

Single `:app` module so the APK, manifest, and dependency graph stay auditable in one
place. Package boundaries are enforced deterministically by `ArchitectureRulesTest`:

- `domain/` — pure Kotlin models, policies, and repository contracts; never imports `core`, `data`, `di`, or `ui`.
- `core/` — vault crypto primitives and session state machine; never imports `data`, `di`, or `ui`. Pure crypto files in `core/crypto/` (all except `BiometricVaultKey.kt`) never import `android.*` or `androidx.*`.
- `data/` — Room/SQLCipher, DataStore, SAF backup transfer, and repository implementations; never imports `ui` or `di`.
- `di/` — Hilt modules; the only layer wiring implementations to contracts.
- `ui/` — Compose screens, ViewModels, and Astryx primitives; never imports `data` or `di`.

## 3. Astryx token architecture & UI standards

Astryx is web-first; Cairn ports its **semantics**, not its CSS, in three layers:

1. **Primitive palettes** — preset stops (Neutral, Stone, Matcha, Butter, dark-only Gothic) live exclusively in `AstryxThemes.kt`.
2. **Semantic tokens** — color, 4dp spacing, geometric type scale (16sp base, ~1.2 ratio), shapes, elevation, and sizing exposed via `AstryxTheme` (`CompositionLocal`).
3. **Component primitives** — resolve semantic tokens internally so screens stay theme-agnostic.

**Note tints.** Astryx categorical `background-*` tokens are not contrast-safe as card
fills in every preset (e.g., Butter's dark categoricals are pastels). `AstryxColors`
therefore blends categorical seeds into `backgroundCard` (22% light, 18% dark) so
`textPrimary` / `textSecondary` maintain contrast across all presets and modes.
`NoteTint.DEFAULT` uses the plain card surface.

**UX judgment rules** (raw `Color`, `.dp`, `.sp`, and `TextStyle` bans are enforced by
`ArchitectureRulesTest`):

- Use `AstryxCard` only for masonry note tiles and modal surfaces; settings and label
  lists use dense rows with dividers.
- Use `AstryxBadge` only for counts or enumerated states; encryption/privacy status uses
  `AstryxStatusDot` with inline supporting text ("Local only · Encrypted").
- Keep inputs controlled (`value` + `onValueChange`) with state hoisted to the ViewModel.

## 4. Vault cryptography, lock lifecycle & wipe

### Key hierarchy

```
passphrase (CharArray, RAM only)
  └─ PBKDF2-HMAC-SHA256 (600,000 iterations, bounded ≤ 5,000,000, 32-byte salt)
       └─ KEK (32 bytes, RAM only, zeroized in finally)
            └─ AES-256-GCM (v2 metadata-bound AAD, v1 read-compatible)
                 └─ wrapped DEK (DataStore, conditional write)
                      └─ DEK (32 random bytes, RAM only while unlocked)
                           └─ SQLCipher passphrase copy (owned & zeroed by DatabaseProvider)
```

- **Why a DEK separate from the KEK:** changing the passphrase only re-wraps the DEK
  without rekeying the SQLCipher database.
- **SQLCipher buffer ownership:** `DatabaseProvider` passes `dek.copyOf()` to
  `SupportOpenHelperFactory(passphrase, null, true)` (the boolean enables WAL, not key
  clearing) and retains the reference to zero-fill it on `close()` and failed `open()`.
- **Dual rotating biometric aliases:** biometric enrollment stages the new Keystore key
  under the inactive alias (`cairn.biometric.v1` / `cairn.biometric.v2`) so the live
  enrollment keeps working until wrapping and persistence succeed. Stale biometric
  callbacks invalidated by a newer lock epoch abort before installing keys or opening Room.

### Backups

- Encrypted exports use an **independent backup passphrase** (never the live vault DEK)
  with a fresh 32-byte salt, fresh 96-bit IV, and v2 metadata-bound AAD (v1 read
  compatible, `<= 5,000,000` KDF iteration cap).
- Export and import enforce shared `BackupLimits.STANDARD` caps without silent
  truncation; `BackupLimits.LEGACY_RECOVERY` is opt-in only on import.
- Exports snapshot notes and labels in a single read transaction before SAF writes;
  imports require an explicit `BackupImportMode` (`ENCRYPTED` vs `PLAINTEXT`) and run
  inside one rollback-capable transaction using UUID conflict rules.
- Plaintext JSON and Markdown ZIP exports require explicit pre-picker confirmation
  explaining that archived and trashed notes remain readable.

### Startup safety, lock precedence & wipe

- **Fail-closed startup:** `VaultMetadataLoadResult` distinguishes `Missing`, `Valid`,
  `Incomplete`, and `Unreadable` storage states and checks `hasDatabaseFiles()` before
  offering first-run setup. Error states surface `LockState.StorageError` with retry so
  existing vaults are never overwritten.
- **Lock precedence:** `VaultSession` increments `unlockEpoch` synchronously on manual
  lock, screen-off, and immediate backgrounding so any in-flight unlock aborts, closes
  any newly opened Room handle, and zeroizes transient buffers. External system flows
  (SAF picker, biometric prompt) pause background auto-lock for at most
  `EXTERNAL_FLOW_TIMEOUT_MS` (120 s); screen-off always locks immediately.
- **Bounded save teardown:** `lock()` unmounts decrypted UI immediately while
  `VaultSaveCoordinator` allows already-pending encrypted writes up to
  `PENDING_FLUSH_TIMEOUT_MS` (1,500 ms) before closing Room. Interrupted writes trigger
  a non-sensitive notice on next unlock; plaintext drafts are never written outside Room.
- **Durable verifiable wipe:** confirmed wipe runs under `NonCancellable`, writes an
  `fd.sync()` marker in `noBackupFilesDir` outside deleted storage, verifies every
  `WipeTarget` (`PREFERENCES`, `BIOMETRIC_KEYS`, `DATABASE`, `CACHE`, `MARKER`), and
  resumes incomplete cleanup on restart via `LockState.WipeIncomplete`.

## 5. Data, search & state tradeoffs

- **Search via SQL `LIKE` over encrypted pages:** SQLCipher decrypts pages in memory, so
  `LIKE` + `EXISTS` subqueries across titles, bodies, checklist items, and labels keep
  zero plaintext index material on disk while staying fast at personal-notes scale.
- **Checklist ordering:** toggling a completed item keeps incomplete items first and
  completed items last (stable order); new unchecked items insert ahead of completed items.
- **Editor state & timestamps:** edits debounce at 450 ms and track `SaveStatus` by
  monotonically increasing edit revisions. Unchanged notes skip writing inside `saveMutex`
  to preserve `updatedAt` and ordering; explicit back/teardown flushes are epoch-checked
  so late jobs cannot write into a subsequent unlock session. New empty notes are not
  persisted.
- **Card previews:** `MarkdownPreview.render` bounds scanned source length and caches per
  `(id, updatedAt, body)` without introducing an HTML engine.
- **Threading:** Room I/O runs on `Dispatchers.IO`; PBKDF2 KDF runs on `Dispatchers.Default`.
