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
│       ├── VaultSession.kt        state machine + DB open/close + timer
│       ├── AutoLockPolicy.kt      pure should-lock decision
│       ├── LockState.kt           Initializing | NoVault | Locked | Unlocked
│       └── AppLockObserver.kt     ProcessLifecycleOwner + screen-off receiver
├── domain
│   ├── model                      Note, ChecklistItem, Label, NoteType, NoteTint,
│   │                              NoteFilter, ThemePreset, DarkMode, AutoLockInterval
│   ├── repository                 NotesRepository, LabelsRepository,
│   │                              SettingsRepository, BackupRepository
│   └── policy                     NoteOrdering, SearchQuery, VaultMetadata
├── data
│   ├── local
│   │   ├── CairnDatabase.kt
│   │   ├── DatabaseProvider.kt    lazily opens SQLCipher after unlock
│   │   ├── entity                 NoteEntity, ChecklistItemEntity, LabelEntity,
│   │   │                          NoteLabelCrossRef, NoteWithDetails
│   │   └── dao                    NoteDao, LabelDao
│   ├── preferences
│   │   └── SettingsDataStore.kt   UI prefs + wrapped vault key material
│   ├── backup
│   │   ├── BackupModels.kt        versioned JSON schema
│   │   ├── BackupCodec.kt         encrypt/decrypt .enc.json envelopes
│   │   ├── MarkdownArchive.kt     zip with manifest.json + notes/*.md
│   │   └── BackupRepositoryImpl.kt SAF read/write
│   └── repository
│       ├── NotesRepositoryImpl.kt
│       ├── LabelsRepositoryImpl.kt
│       └── SettingsRepositoryImpl.kt
├── di
│   ├── AppModule.kt
│   ├── CryptoModule.kt
│   └── DatabaseModule.kt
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
- No analytics, crash reporting, ad, or remote-config dependencies.
- Fonts are system families; no downloadable fonts.
- `android:allowBackup="false"`, `android:fullBackupContent="false"`, and
  `dataExtractionRules` disable cloud backup and device transfer.

### 5.3 Key hierarchy

```
passphrase (CharArray, RAM only)
        │  PBKDF2-HMAC-SHA256, 600_000 iterations
        │  salt = 32 random bytes (stored, non-secret)
        ▼
KEK (32 bytes, RAM only, zeroized after use)
        │  AES-256-GCM, AAD = "cairn:vault-key:v1"
        │  wrapped blob = version ‖ IV(12) ‖ ciphertext+tag
        ▼
wrapped DEK (stored in DataStore, non-secret ciphertext)
        │  unwrap on unlock
        ▼
DEK (32 random bytes, RAM only while unlocked)
        ├── SQLCipher passphrase (raw bytes → x'hex' pragma key)
        └── backup export KEK derivation input (never exported)
```

Why a DEK instead of using the KEK directly as the SQLCipher key: passphrase changes
only re-wrap the DEK; the database never needs a full rekey. The DEK is generated from
`SecureRandom` at vault creation, never derived from user input, and never written
unwrapped.

**Biometric unlock.** A second wrapper for the same DEK:

```
DEK ──AES-256-GCM──▶ Android Keystore key (alias cairn.biometric.v1)
                     auth-per-use, BIOMETRIC_STRONG, invalidated on enrollment
                     IV + ciphertext stored in DataStore
```

`BiometricPrompt` is constructed with a `CryptoObject` around a decrypt `Cipher`
initialized with the stored IV. The DEK only exists after `onAuthenticationSucceeded`.
Disabling biometrics deletes the Keystore alias and the wrapped blob. If the key is
invalidated (new fingerprint enrolled), the UI falls back to the passphrase and offers
to re-enable.

**In-memory hygiene.** Keys are `ByteArray` in a `VaultKeyStore`; `lock()` and
`close()` zero-fill them. KDF output and decrypted buffers are zero-filled in
`finally`. Passphrases are converted from the Compose `String` to `CharArray`
immediately and zero-filled after derivation; the transient `String` is a documented
Compose limitation (`docs/SECURITY.md`). No key material is logged, serialized, or
placed in `SavedStateHandle`.

**Backups.** Encrypted export is a self-describing envelope:

```json
{
  "format": "cairn-backup",
  "version": 1,
  "kdf": {"algorithm": "PBKDF2WithHmacSHA256", "iterations": 600000, "salt": "b64"},
  "cipher": {"algorithm": "AES-256-GCM", "iv": "b64"},
  "ciphertext": "b64"
}
```

AAD is `"cairn:backup:v1"`. Every export gets a fresh salt and IV. Import validates
the envelope, derives the key, decrypts, and validates the schema before writing.
Tampered ciphertext, wrong AAD, or wrong passphrase fail closed with a single
"could not decrypt" error (no oracle detail).

### 5.4 Lock lifecycle

`VaultSession` is a process singleton:

```
Initializing ──metadata?──▶ NoVault (first run)
     │                         │ create passphrase
     │                         ▼
     └──metadata exists──▶ Locked ◀──────────────┐
                              │ unlock (pass/biometric)
                              ▼                    │
                           Unlocked ─── lock() ────┘
                              │        manual, auto-timer,
                              │        screen-off, wipe
                              └── opens Room/SQLCipher; starts timer
```

Auto-lock options: immediately on background, 1, 5, 15 minutes. `AutoLockPolicy` is a
pure function over `(interval, backgroundedAt, now)` and is unit-tested. Foregrounding
cancels a pending timer. Lock closes the Room database (flushing WAL), zero-fills the
DEK, and emits `Locked`; the navigation host is removed from composition so no screen
retains decrypted state. ViewModels are scoped to the unlocked nav graph and are
cleared on lock.

System-owned surfaces (SAF file pickers and biometric enrollment prompts) would
otherwise trip the immediate-lock timer. `VaultSession` exposes a reference-counted
external-flow guard: background locking is paused while such a surface is open, with a
hard two-minute timeout that locks the vault if the flow never returns. Screen-off
still locks immediately, regardless of the guard.

### 5.5 Screen privacy

`FLAG_SECURE` is applied by default (configurable) via `MainActivity` observing the
setting, and `setRecentsScreenshotEnabled(false)` on API 33+. The vault lock screen
also uses `FLAG_SECURE` regardless of the setting, so the passphrase screen is never
capturable.

### 5.6 Wipe

"Wipe all local data" requires typed confirmation, then:

1. `VaultSession.lock()` closes Room and zeroizes keys.
2. Delete `cairn.db`, `cairn.db-wal`, `cairn.db-shm`, and journal files.
3. Clear the DataStore file (prefs + wrapped keys).
4. Delete Keystore alias `cairn.biometric.v1`.
5. Delete app `cacheDir` and any SAF temp files.
6. Reset to `NoVault`.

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
- Editor state is local `MutableStateFlow`, autosaved with a 450 ms debounce; explicit
  flush on back/dispose. New empty notes are not persisted.
- One-shot effects (snackbars, navigation) use `Channel` → `SharedFlow`.
- Search input is debounced 200 ms before hitting the DAO.
- All Room I/O is on `Dispatchers.IO`; KDF runs on `Dispatchers.Default` (CPU-bound).

## 8. Navigation

Root switch on `VaultSession.state`:

- `Initializing` → splash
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
| Tests | JUnit4 + coroutines-test | JVM-only, no device required |

No Google Play Services, Firebase, analytics, crash reporting, image loaders, or
downloadable fonts.

## 10. Testing strategy

JVM unit tests (no device):

- KDF determinism, salt uniqueness, iteration floor, wrong-passphrase failure.
- AES-256-GCM round trip, unique IV per encryption, ciphertext/AAD tamper detection,
  truncated blob rejection.
- Vault key store zeroization and lock-state clearing.
- Auto-lock policy boundaries.
- Backup envelope round trip + tamper + wrong passphrase.
- Note ordering policy (pinned/others, completed-last checklist).
- Markdown card preview cleanup (headings, emphasis, links, list markers).

Instrumented tests would cover Room/SQLCipher and biometric prompt behavior; they are
intentionally not part of the JVM gate because SQLCipher is a native Android library.

## 11. Build and verification

- Kotlin 2.2, AGP 8.7.3, Gradle 8.11.1, JDK 21 (Android Studio JBR), compileSdk 35,
  minSdk 26, targetSdk 35.
- `./gradlew :app:assembleDebug :app:testDebugUnitTest` is the verification gate.
- `scripts/verify-privacy.sh` fails if `INTERNET` or a known tracking SDK appears in
  the merged manifest or dependency graph.
