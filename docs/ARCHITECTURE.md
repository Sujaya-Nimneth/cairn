# Cairn — Architecture

Cairn is an offline-only, privacy-first notes app for Android. This document is the
implementation contract: module boundaries, the Astryx-for-Compose token layer, the
encryption key lifecycle, the data model, and the state architecture.

## 1. Design goals

| Goal | Consequence |
| --- | --- |
| The app can never phone home | No `INTERNET` permission, no analytics, no crash reporting, no runtime font or asset fetches |
| Content is unreadable at rest | Room over SQLCipher (AES-256), passphrase-derived keys, no plaintext spill files |
| Zero-knowledge vault | Only wrapped key material is persisted; the passphrase and raw keys live in RAM only and are zero-filled on lock |
| Google Keep speed with Astryx calm | Masonry capture-first grid, instant local search, dense non-card chrome |
| Theme-agnostic screens | All visual values resolve through `AstryxTheme` tokens; presets are the only raw-color boundary |
| Auditable dependency surface | AndroidX + SQLCipher + Hilt + Compose only; no Play Services, no proprietary SDKs |

Non-goals: sync, sharing, collaboration, attachments, reminders, widgets, and
network-backed anything. Those would each require re-opening the threat model.

## 2. Gradle module structure

One `:app` module. A single module keeps the APK and dependency graph auditable and
makes the offline guarantee easy to verify (one manifest, one dependency report).
Layering is enforced by package boundaries and code review; the arrows below are the
only legal dependency directions.

```
:app
├── core/            no Android UI dependencies (crypto primitives are pure JVM)
│   ├── crypto       KeyDerivation, AesGcmCipher, SecretKey, VaultKeyStore
│   └── session      VaultSession, AutoLockPolicy, LockState
├── domain/          pure Kotlin models + repository interfaces + policies
├── data/            Room/SQLCipher, DataStore, SAF backup, repository impls
├── di/              Hilt modules (the only place implementations are wired)
└── ui/              Compose; depends on domain only (never on data)
    ├── design/astryx/token
    ├── design/astryx/theme
    ├── design/astryx/component
    ├── vault
    ├── notes
    ├── editor
    ├── labels
    ├── settings
    └── navigation
```

`ui` receives ViewModels through Hilt; ViewModels depend on domain repository
interfaces. `data` implements those interfaces. Nothing in `ui` imports
`data.local` or `data.backup`.

## 3. Package tree

```
com.cairn.notes
├── CairnApplication.kt            SQLCipher native load, process lifecycle hook
├── MainActivity.kt                FLAG_SECURE, edge-to-edge, biometric host
├── core
│   ├── crypto
│   │   ├── AesGcmCipher.kt        AES-256-GCM, 96-bit IV, AAD, versioned blob
│   │   ├── KeyDerivation.kt       PBKDF2-HMAC-SHA256, 600k iterations, 256-bit salt
│   │   ├── SecureRandomSource.kt  injectable randomness (tests)
│   │   ├── VaultKeyStore.kt       in-memory DEK holder with zeroization
│   │   └── BiometricVaultKey.kt   Android Keystore auth-per-use wrapper
│   └── session
│       ├── VaultSession.kt        state machine + DB open/close + wipe + timer
│       ├── AutoLockPolicy.kt      pure should-lock decision
│       ├── LockState.kt           Initializing | NoVault | Locked | Unlocked | Wiping | WipeIncomplete | StorageError
│       ├── VaultSaveCoordinator.kt bounded lock-time flush + save notice coordination
│       ├── WipeMarkerStore.kt     durable wipe-in-progress marker contract
│       └── AppLockObserver.kt     ProcessLifecycleOwner + screen-off receiver
├── domain
│   ├── model                      Note, ChecklistItem, Label, NoteType, NoteTint,
│   │                              NoteFilter, ThemePreset, DarkMode, AutoLockInterval,
│   │                              VaultMetadata, VaultMetadataLoadResult
│   ├── repository                 NotesRepository, LabelsRepository,
│   │                              SettingsRepository, BackupRepository, VaultMetadataStore
│   └── policy                     NoteOrdering, MarkdownPreview, SearchQuery, VaultMetadata
├── data
│   ├── local
│   │   ├── CairnDatabase.kt
│   │   ├── DatabaseProvider.kt    lazily opens SQLCipher after unlock; owns passphrase copy
│   │   ├── entity                 NoteEntity, ChecklistItemEntity, LabelEntity,
│   │   │                          NoteLabelCrossRef, NoteWithDetails
│   │   └── dao                    NoteDao, LabelDao
│   ├── preferences
│   │   ├── SettingsDataStore.kt   UI prefs + conditional wrapped vault key storage
│   │   └── FileWipeMarkerStore.kt noBackupFilesDir marker with fd.sync()
│   ├── backup
│   │   ├── BackupModels.kt        versioned JSON & envelope schemas
│   │   ├── BackupLimits.kt        shared STANDARD / LEGACY_RECOVERY bounds + validator
│   │   ├── BackupCodec.kt         strict JSON validation + v2/v1 .enc.json codec
│   │   └── MarkdownArchive.kt     bounded zip with manifest.json + notes/*.md
│   └── repository
│       ├── BackupRepositoryImpl.kt    SAF preflight read/write + passphrase zeroing
│       ├── BackupTransferProcessor.kt single-transaction snapshot export & rollback import
│       ├── FlowErrors.kt              expected closed-DB Flow collapsing on lock
│       ├── NotesRepositoryImpl.kt
│       ├── LabelsRepositoryImpl.kt
│       └── SettingsRepositoryImpl.kt
├── di
│   ├── AppModule.kt
│   ├── RepositoryModule.kt
│   └── SessionModule.kt
└── ui
    ├── design/astryx
    │   ├── token
    │   │   ├── AstryxColors.kt    semantic color groups + status roles
    │   │   ├── AstryxSpacing.kt   4dp scale, 0–48dp
    │   │   ├── AstryxTypography.kt geometric type scale + semantic styles
    │   │   ├── AstryxShapes.kt    inner/element/container/page/full
    │   │   ├── AstryxElevation.kt low/med/high shadow tokens
    │   │   └── AstryxSizing.kt    control heights, icon sizes, touch target
    │   ├── theme
    │   │   ├── AstryxTheme.kt     CompositionLocals + provider + accessors
    │   │   └── AstryxThemes.kt    Neutral, Stone, Matcha, Butter, Gothic
    │   └── component
    │       ├── AstryxButton.kt
    │       ├── AstryxIconButton.kt
    │       ├── AstryxCard.kt
    │       ├── AstryxTextInput.kt
    │       ├── AstryxBadge.kt
    │       ├── AstryxStatusDot.kt
    │       ├── AstryxTopBar.kt
    │       ├── AstryxSheet.kt
    │       ├── AstryxChip.kt
    │       └── AstryxLayout.kt    Divider, SectionHeader, Scrim
    ├── navigation
    │   ├── CairnNavHost.kt
    │   └── Destinations.kt
    ├── vault                        VaultLockScreen, VaultViewModel
    ├── notes                        NotesScreen, NotesViewModel, NoteCard,
    │                                QuickCaptureBar, FilterChips, AppDrawer
    ├── editor                       NoteEditorScreen, NoteEditorViewModel,
    │                                ChecklistEditor, ColorPickerSheet, LabelSheet
    ├── labels                       LabelsScreen, LabelsViewModel
    └── settings                     SettingsScreen, SettingsViewModel,
                                     BackupDialogs, WipeDialog
```

## 4. Astryx token architecture for Compose

Astryx is web-first; this project ports its **semantics**, not its CSS. The port has
three layers:

1. **Primitive palette** — reviewed Astryx palette stops per preset (Neutral, Stone,
   Matcha, Butter, Gothic), extracted from the official theme sources. These values
   exist only inside `AstryxThemes.kt`.
2. **Semantic tokens** — purpose-named groups mirroring Astryx's public tokens:
   - color: `backgroundBody`, `backgroundSurface`, `backgroundCard`,
     `backgroundPopover`, `backgroundMuted`, `textPrimary`, `textSecondary`,
     `textDisabled`, `textAccent`, `onAccent`, `iconPrimary`, `iconSecondary`,
     `border`, `borderEmphasized`, `overlay`, `overlayHover`, `overlayPressed`,
     `info/success/warning/error` (+ muted, on-, text- variants), `noteTints`
   - spacing: `space0` … `space12` (4dp base; `space0_5` = 2dp, `space1_5` = 6dp)
   - typography: geometric scale (16sp base, 1.2 ratio on mobile) exposed as
     semantic `heading1..6`, `body`, `large`, `label`, `supporting`, `code`,
     `display1..3`
   - shapes: `none`, `inner` (4dp), `element` (8dp), `container` (12dp),
     `page` (28dp), `full`
   - elevation: `low`, `med`, `high` (1/3/8dp shadow) + inset focus ring
   - sizing: control heights (36/44/52dp), icon sizes, min touch target (48dp),
     top-bar height, drawer width, rail width, content max width
3. **Component tokens** — each primitive resolves semantic tokens internally. Screens
   never see either layer's raw values.

`AstryxTheme` publishes six `staticCompositionLocalOf` values and is the only API
screens use:

```kotlin
AstryxTheme.colors.surface
AstryxTheme.spacing.space4
AstryxTheme.typography.body
AstryxTheme.shapes.container
AstryxTheme.elevation.low
AstryxTheme.sizing.touchTarget
```

`AstryxTheme` takes a `ThemePreset` and a resolved `isDark` boolean. `MainActivity`
resolves `DarkMode.System` against the system setting and passes the result. Gothic is
dark-only: its light palette equals its dark palette and the preset reports
`supportsLight = false`.

**Note tints.** Astryx categorical `background-*` tokens are not safe as card fills in
every preset (Butter's dark categoricals are pastels). Instead, `AstryxColors` stores
nine categorical seeds, and `noteSurface(tint)` blends a seed into `backgroundCard`
(22% light, 18% dark). Text always resolves to `textPrimary` / `textSecondary`, so
contrast is preserved across all presets and modes. `NoteTint.Default` returns the
plain card surface.

**Rules enforced by review and tests:**

- No `Color(0x…)` or `Color.Red` in `ui` outside `design/astryx/theme`.
- No raw `.dp` in screen files; layout values come from `AstryxTheme.spacing` /
  `AstryxTheme.sizing` or are derived from them.
- Cards only for masonry note tiles and modal surfaces. Settings/labels are dense
  rows with dividers.
- `AstryxBadge` only for counts/enumerated states. Encryption/privacy status uses
  `AstryxStatusDot` + inline supporting text ("Local only · Encrypted").
- Inputs are controlled: `value` + `onValueChange`, state hoisted to the ViewModel.

## 5. Security architecture

### 5.1 Threat model

In scope: lost/stolen device, offline forensic extraction of app storage, ADB backup,
screenshot/recents leakage, shoulder surfing, malicious apps without root, accidental
cloud backup, plaintext export leakage.

Out of scope: rooted/compromised OS, physical hardware attacks, screen recording by
the OS/OEM, a compromised keyboard or accessibility service, and coercion to reveal
the passphrase. These are documented in `docs/SECURITY.md`.

### 5.2 Network

- `AndroidManifest.xml` declares **no** `INTERNET` permission. The OS therefore
  denies all sockets regardless of library behavior.
- No analytics, crash reporting, ad, or remote-config dependencies; enforced against
  source/merged manifests, packaged APKs, and resolved runtime classpaths by
  `scripts/verify-privacy.sh --strict`.
- Fonts are system families; no downloadable fonts.
- `android:allowBackup="false"`, `android:fullBackupContent="false"`, and
  `dataExtractionRules` disable cloud backup and device transfer.
- User-selected SAF document providers execute outside Cairn's process and may be
  cloud-backed; encrypted backup export protects confidentiality across untrusted or
  synced providers, whereas plaintext exports require explicit pre-picker confirmation.

### 5.3 Key hierarchy

```
passphrase (CharArray, RAM only)
        │  PBKDF2-HMAC-SHA256, 600_000 iterations (bounded ≤ 5_000_000)
        │  salt = 32 random bytes (stored, non-secret)
        ▼
KEK (32 bytes, RAM only, zeroized after use)
        │  AES-256-GCM, v2 AAD = "cairn:vault-key:v2|<ver>|<kdf>|<iter>|<salt_b64>"
        │               (v1 compat read AAD = "cairn:vault-key:v1")
        │  wrapped blob = version ‖ IV(12) ‖ ciphertext+tag
        ▼
wrapped DEK (stored in DataStore via conditional absent/compare-exchange, non-secret ciphertext)
        │  unwrap on unlock
        ▼
DEK (32 random bytes, RAM only while unlocked)
        └── SQLCipher passphrase (provider-owned byte[] copy → SupportOpenHelperFactory)
```

Why a DEK instead of using the KEK directly as the SQLCipher key: passphrase changes
only re-wrap the DEK; the database never needs a full rekey. The DEK is generated from
`SecureRandom` at vault creation, never derived from user input, and never written
unwrapped. `DatabaseProvider` passes a dedicated copy (`dek.copyOf()`) to SQLCipher's
`SupportOpenHelperFactory(passphrase, null, true)` (where the third boolean enables
write-ahead logging rather than clearing the buffer) and retains the reference so
`close()` and failed `open()` calls explicitly zero-fill it.

**Biometric unlock.** Dual rotating wrappers (`cairn.biometric.v1` and
`cairn.biometric.v2`) for the same DEK:

```
DEK ──AES-256-GCM──▶ Android Keystore key (aliases cairn.biometric.v1 / v2)
                     auth-per-use, BIOMETRIC_STRONG, invalidated on enrollment
                     alias + IV + ciphertext stored in DataStore
```

`BiometricPrompt` is constructed with a `CryptoObject` around a decrypt `Cipher`
initialized with the stored IV. Enrolling or rotating stages under the inactive alias so
the live key keeps working until wrapping and persistence succeed. The DEK only exists
after `onAuthenticationSucceeded`, and any stale biometric callback invalidated by a
newer lock epoch aborts before installing keys or opening Room. Disabling biometrics
deletes Keystore aliases and the wrapped blob; wipe clears both `v1` and `v2` aliases.

**In-memory hygiene.** Keys are `ByteArray` in a `VaultKeyStore`; `lock()` and
`close()` zero-fill them alongside `DatabaseProvider.activePassphrase`. KDF output and
decrypted buffers are zero-filled in `finally`. Passphrases are cleared from UI state on
unlock success and return to auth, converted from the Compose `String` to `CharArray`,
and zero-filled after derivation; the transient immutable `String` is a documented
Compose limitation (`docs/SECURITY.md`). No key material is logged, serialized, or
placed in `SavedStateHandle`.

**Backups.** Encrypted export uses an **independent user-chosen backup passphrase**
(never the live vault DEK) in a self-describing envelope:

```json
{
  "format": "cairn-backup",
  "version": 1,
  "kdf": {"algorithm": "PBKDF2WithHmacSHA256", "iterations": 600000, "salt": "b64"},
  "cipher": {"algorithm": "AES-256-GCM", "iv": "b64"},
  "ciphertext": "b64"
}
```

Encryption writes v2 metadata-bound AAD
(`"cairn:backup:v2|$kdfAlgorithm|$iterations|${base64(salt)}|$cipherAlgorithm"`) and
decrypt retains v1 (`"cairn:backup:v1"`) backwards compatibility with a `5,000,000` KDF
iteration upper bound. Every export uses a fresh salt and IV and snapshots notes and
labels inside a single read transaction before requesting SAF writes. Both export and
import enforce shared `BackupLimits.STANDARD` caps (10,000 notes, 10,002 archive entries,
32 MiB JSON/manifest, 50 MiB file, 64 MiB decompressed, 4,096-char titles, 256-char
labels without silent truncation; `BackupLimits.LEGACY_RECOVERY` is available only via
explicit oversized-recovery opt-in on import). Imports require an explicit
`BackupImportMode` (`ENCRYPTED` vs `PLAINTEXT`), structurally validate envelopes and
documents, run inside one rollback-capable transaction using UUID conflict rules, and
report inserted, updated, skipped, and label counts. Both plaintext JSON and Markdown ZIP
exports require explicit pre-picker confirmation explaining that archived and trashed
notes remain readable.

### 5.4 Lock lifecycle

`VaultSession` is a process singleton:

```
Initializing ──pending wipe marker?──▶ Wiping ──incomplete?──▶ WipeIncomplete
     │                                                             │ retry
     ├──metadata missing + no DB──▶ NoVault ◀──────────────────────┘
     ├──metadata unreadable/corrupt/DB-only──▶ StorageError (retry preserves files)
     └──valid metadata──▶ Locked ◀──────────────────────┐
                             │ unlock (pass/biometric)   │
                             ▼                           │
                          Unlocked ─── lock() ───────────┘
                             │        manual, auto-timer, screen-off, wipe
                             └── opens Room/SQLCipher; coordinates pending saves
```

- **Startup & creation safety.** `VaultMetadataLoadResult` distinguishes `Missing`,
  `Valid`, `Incomplete`, and `Unreadable` storage states and checks
  `DatabaseProvider.hasDatabaseFiles()` before offering first-run setup. Non-missing
  error states surface `LockState.StorageError` (`VaultStorageErrorScreen`) with retry
  so existing vaults are preserved byte-for-byte. Vault creation runs under
  `transitionMutex` with conditional `saveVaultMetadataIfAbsent` and cleans up its
  created record if opening the fresh SQLCipher DB fails.
- **Lock precedence.** `VaultSession` tracks `unlockEpoch`, `openingAttemptActive`, and
  `isForeground`. Manual lock, screen-off, and immediate background lock advance the
  epoch immediately so any concurrent passphrase or biometric open aborts before
  installing the DEK, closes any newly opened Room handle, and zeroizes transient
  buffers. Background auto-lock honors `AutoLockPolicy` (`IMMEDIATELY`, 1, 5, or 15
  minutes using `elapsedRealtime()`), with an external-flow grace guard capped at
  `120,000 ms` (`EXTERNAL_FLOW_TIMEOUT_MS`); screen-off always locks immediately.
- **Teardown save coordination.** On `lock()`, state flips immediately so decrypted
  navigation/screens unmount cleanly, while `VaultSaveCoordinator` gives already pending
  encrypted writes a bounded flush window (`PENDING_FLUSH_TIMEOUT_MS = 1,500 ms`) before
  closing Room. If a pending write is interrupted or fails before closing, a session flag
  surfaces a non-sensitive notice after the next unlock without ever storing plaintext
  drafts outside the encrypted database.

### 5.5 Screen privacy

`FLAG_SECURE` is applied by default (configurable) via `MainActivity` observing the
setting, and `setRecentsScreenshotEnabled(false)` on API 33+. The vault lock screen
also uses `FLAG_SECURE` regardless of the setting, so the passphrase screen is never
capturable.

### 5.6 Wipe

Confirmed "Wipe all local data" executes independently of Settings navigation under
`NonCancellable`:

1. Persist durable marker `noBackupFilesDir/cairn_wipe_in_progress.marker` (`fd.sync()`),
   outside the database, DataStore, and cache directories being removed.
2. Transition to `LockState.Wiping`, advance the unlock epoch, close Room/SQLCipher, and
   zero-fill memory keys.
3. Track deletion results across `WipeTarget`:
   - `PREFERENCES`: clear DataStore and verify the map is empty.
   - `BIOMETRIC_KEYS`: delete both `cairn.biometric.v1` and `cairn.biometric.v2` aliases.
   - `DATABASE`: delete `cairn.db`, `-wal`, `-shm`, and `-journal` files (missing targets count clean).
   - `CACHE`: delete `cacheDir` contents.
   - `MARKER`: clear the wipe marker only after all cleanup targets succeed.
4. If interrupted mid-wipe or if any target fails, startup resumes from the durable
   marker and surfaces `LockState.WipeIncomplete` with retry at `CairnRoot` rather than
   falsely showing `NoVault`. Only full verified cleanup transitions to `NoVault`.

## 6. Data model

```
notes(id TEXT PK, title, body, type, color_index, is_pinned, is_archived,
      is_trashed, created_at, updated_at, trashed_at)
checklist_items(id TEXT PK, note_id FK→notes ON DELETE CASCADE, text,
                is_checked, sort_order)
labels(id TEXT PK, name UNIQUE, created_at)
note_label_cross_ref(note_id FK, label_id FK, PRIMARY KEY(note_id, label_id))
```

- Note IDs are UUIDs; timestamps are epoch millis.
- Checklist items are ordered by `sort_order`. Toggling a completed item renumbers:
  incomplete first (stable), completed last (stable), matching Keep behavior.
- Trash is soft delete (`is_trashed`, `trashed_at`); permanent delete cascades.
- Search is a SQL `LIKE` over title/body/checklist text/label names with
  `LOWER(...)`, filtered by archived/trashed, color, type, and label. SQLCipher
  decrypts pages in memory, so `LIKE` sees plaintext without any plaintext index on
  disk. Dataset is personal-notes scale; this is faster than maintaining a separate
  encrypted FTS index.
- Room `@Relation` loads checklist items and labels; DAO queries are `@Transaction`
  and return `Flow` for reactive UI.

## 7. State architecture

MVI-flavored MVVM with unidirectional flow:

```
UI event ──▶ ViewModel ──▶ repository (suspend) ──▶ Room/SQLCipher
   ▲              │                                      │
   └── StateFlow<UiState> ◀── Flow<domain> ◀─────────────┘
```

- One immutable `UiState` per screen; no mutable state exposed.
- Editor state is local `MutableStateFlow`, debounced at 450 ms, tracking
  `SaveStatus` (`IDLE`, `DIRTY`, `SAVING`, `SAVED`, `FAILED`) by monotonically
  increasing edit revisions. Unchanged notes skip saving inside `saveMutex` so
  opening and exiting without edits preserves `updatedAt` and note ordering;
  archive/trash actions commit independently; and explicit flush on back/teardown is
  epoch-checked so late jobs cannot write to a subsequent unlock session. New empty
  notes are not persisted.
- One-shot effects (snackbars, navigation) use `Channel` → `SharedFlow`.
- Search input is debounced 200 ms before hitting the DAO.
- Card previews bound scanned source length (`MarkdownPreview.render`) and cache within
  note composition (`id`, `updatedAt`, `body`).
- All Room I/O is on `Dispatchers.IO`; KDF runs on `Dispatchers.Default` (CPU-bound).

## 8. Navigation

Root switch on `VaultSession.state` in `CairnRoot`:

- `Initializing` → splash
- `Wiping` → status progress screen
- `WipeIncomplete` → incomplete cleanup retry screen
- `StorageError` → read/corruption retry screen (never offers setup overwrite)
- `NoVault` / `Locked` → `VaultLockScreen`
- `Unlocked` → `NavHost` with `notes/{mode}`, `editor/{noteId}`, `labels`, `settings`

Responsive shell inside `notes`: drawer on compact widths, permanent navigation rail
at ≥840dp. The editor is a full-screen destination. Archive/Trash reuse the notes
screen with a mode argument and their own empty states.

## 9. Dependencies

| Area | Choice | Why |
| --- | --- | --- |
| UI | Compose + Material 3 foundation, wrapped by Astryx | M3 gives accessibility/interaction plumbing; tokens override all visuals |
| DI | Hilt + KSP | Compile-time graph, standard Android support |
| DB | Room 2.7 + SQLCipher 4.6.1 | Audited AES-256 page encryption, Room ergonomics |
| Prefs | DataStore Preferences | No plaintext secrets; only UI prefs + wrapped keys |
| Crypto | `javax.crypto` + PBKDF2 | Platform-provided, no native crypto dependency |
| Biometric | `androidx.biometric` | AndroidX, FOSS, Keystore CryptoObject support |
| Tests | JUnit4 + coroutines-test + AndroidX Test / Room Testing | 107 JVM unit tests + 6 SQLCipher instrumented tests |

No Google Play Services, Firebase, analytics, crash reporting, image loaders, or
downloadable fonts.

## 10. Testing strategy

JVM unit tests (14 suites, 107 tests):

- KDF determinism, salt uniqueness, iteration bounds (`600k..5M`), wrong-passphrase failure.
- AES-256-GCM round trip, unique IV per encryption, v2/v1 AAD tamper detection,
  truncated blob rejection.
- Vault session startup failure preservation (`StorageError`, DB-without-metadata guard,
  conditional metadata write), lock precedence over in-flight/biometric unlocks, wipe
  target verification & restart resume, and teardown save coordinator.
- Vault key store zeroization and lock-state clearing.
- Auto-lock policy boundaries.
- Backup codec structural validation, strict `ENCRYPTED` / `PLAINTEXT` mode
  enforcement, shared limits, Markdown archive round trips up to 10,000 notes, and
  single-transaction import conflict rules.
- Editor dirty/saving/saved state machine, timestamp preservation on clean exit, and
  failed/interrupted save handling.
- Note ordering policy (pinned/others, completed-last checklist with unchecked
  insertion above completed items), bounded Markdown preview rendering, and atomic
  label duplicate handling.

Android instrumentation tests (`app/src/androidTest`, verified on `Pixel_API_35`):

- Encrypted SQLCipher schema `1 -> 2` migration (`CairnDatabase.MIGRATION_1_2` verified
  against checked-in Room schemas), composite index, foreign-key cascade, WAL reopen.
- `DatabaseProvider` pooled reads, `activePassphrase` zeroization on close and bad-key
  open, and reopen.
- Lossless encrypted JSON, plaintext JSON, and Markdown ZIP round-trips on real
  SQLCipher, invalid/tampered rollback, unavailable/missing URI failures, and
  concurrent duplicate label creation/rename atomicity.

## 11. Build and verification

- Kotlin `2.2.0`, AGP `8.10.1`, Gradle `8.11.1`, JDK 21 (Android Studio JBR),
  `compileSdk 35`, `minSdk 26`, `targetSdk 35`.
- Primary gate:
  `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:compileDebugAndroidTestKotlin`
- Release hardening: AGP `8.10.1` R8 emits zero Kotlin metadata/processing error
  warnings; `verify-privacy.sh --self-test` and `--strict` check source/merged
  manifests, packaged APKs (`aapt`), build files, resolved runtime classpaths, and app
  sources; `.github/workflows/ci.yml` automates all gates on CI.
