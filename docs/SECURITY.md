# Cairn — Security & Privacy Notes

## Guarantees

1. **No network capability.** The manifest has no `android.permission.INTERNET`.
   Android denies socket creation to the process. This is stronger than "we don't
   call the network": even a compromised dependency cannot exfiltrate data. Both debug
   and release merged manifests, packaged APKs, and resolved runtime classpaths are
   verified by `scripts/verify-privacy.sh --strict` and CI.
2. **Encrypted at rest.** The Room database is opened through SQLCipher with a random
   256-bit DEK. No plaintext database, WAL, or SHM file is ever written. DataStore
   contains only UI preferences and AES-GCM-wrapped key material.
3. **Zero-knowledge vault.** The passphrase is never persisted. The DEK is stored only
   wrapped under a PBKDF2-derived KEK or an Android Keystore key. Missing, incomplete,
   or unreadable vault metadata fails closed to a retry screen rather than offering
   destructive first-run replacement.
4. **Keys are ephemeral and locks win races.** On lock, screen-off, or immediate
   backgrounding, `VaultSession` increments the unlock epoch so any in-flight
   passphrase or biometric unlock aborts before installing keys, closes any newly
   opened Room instance, zero-fills the DEK, clears passphrase buffers, and unmounts
   every decrypted screen.
5. **No cloud backup.** `allowBackup=false`, `fullBackupContent=false`,
   `dataExtractionRules` disabled, and no `INTERNET` permission.
6. **Screenshot protection on by default.** `FLAG_SECURE` blocks screenshots and
   recents previews; configurable in Settings. The lock screen is always secure.
7. **No third-party telemetry.** No analytics, crash reporting, ads, or remote config.
8. **Verifiable wipe.** Confirmed wipe writes a durable disk marker outside the data
   being deleted (`noBackupFilesDir/cairn_wipe_in_progress.marker`), deletes Room
   database/WAL/SHM/journal files, DataStore preferences/wrapped keys, both biometric
   Keystore aliases (`cairn.biometric.v1` and `cairn.biometric.v2`), and `cacheDir`,
   and automatically resumes incomplete cleanup on restart until every target is gone.

## Cryptographic choices

| Purpose | Algorithm / parameters |
| --- | --- |
| Passphrase KDF | PBKDF2-HMAC-SHA256, 600,000 iterations (bounded `600,000..5,000,000` on read), 32-byte random salt |
| Key wrapping | AES-256-GCM, 96-bit random IV, v2 AAD `cairn:vault-key:v2|<ver>|<kdf>|<iter>|<salt_b64>` (v1 compat `cairn:vault-key:v1`) |
| Database | SQLCipher 4.x (`4.6.1`), 256-bit raw DEK, HMAC-SHA512 page authentication |
| Backups | Independent backup passphrase via PBKDF2-HMAC-SHA256 (`>= 600k` / `<= 5M`), AES-256-GCM, fresh 32-byte salt + 96-bit IV, v2 AAD `cairn:backup:v2|<kdf>|<iter>|<salt_b64>|<cipher>` (v1 compat `cairn:backup:v1`) |
| Biometric wrapper | Android Keystore AES-256-GCM, auth-per-use, `BIOMETRIC_STRONG`, dual aliases (`cairn.biometric.v1`, `cairn.biometric.v2`) |
| Randomness | `java.security.SecureRandom` (Android's `/dev/urandom`-backed CSPRNG) |

PBKDF2 was chosen over Argon2id to avoid bundling a native crypto library; 600,000
iterations meets the OWASP 2023 recommendation for PBKDF2-HMAC-SHA256, while an upper
bound of `5,000,000` prevents malformed/tampered metadata from causing a CPU denial of
service on unlock. The KDF is parameterized and versioned in vault and backup metadata.

### Why PBKDF2 at 600k is acceptable here

The attacker who steals the device gets the wrapped DEK, not a password hash database.
Each guess costs a full 600k-iteration derivation plus an AES-GCM unwrap attempt. The
salt is unique per vault and per backup, so precomputation is impossible. A strong
passphrase remains the user's responsibility; the UI enforces a minimum length (8) and
shows guidance without imposing composition rules.

## Threat model

**Mitigated**

- Lost/stolen device with app storage extracted offline.
- ADB backup / cloud backup exfiltration (disabled).
- Screenshot and recents-preview leakage (`FLAG_SECURE`).
- Shoulder surfing on the lock screen (secure window, masked input, input cleared on
  unlock and lock return).
- Malicious app reading app-private storage (Android sandbox; SQLCipher defense in
  depth).
- Plaintext export surprises: encrypted export (with an independent backup passphrase)
  is the primary path; both plaintext JSON and Markdown ZIP require explicit pre-picker
  confirmation explaining that archived and trashed notes are readable to anyone holding
  the exported file.
- Tampered, truncated, wrong-mode, or structurally invalid backups: `BackupImportMode`
  (`ENCRYPTED` vs `PLAINTEXT`) prevents plaintext files from silently passing encrypted
  import, GCM authentication fails closed, and all database writes run in a single
  atomic transaction that rolls back cleanly on error.

**Not mitigated / boundaries**

- **User-chosen Storage Access Framework (SAF) destinations.** While Cairn itself has no
  `INTERNET` permission and cannot open sockets, the Android document provider selected by
  the user during SAF export/import runs in its own process and may store files in synced
  folders or remote providers (e.g., cloud drives). Protecting exported confidentiality in
  those destinations depends on using **encrypted backup export** with a strong
  independent passphrase rather than plaintext JSON or Markdown ZIP.
- Rooted or otherwise compromised OS, kernel, or hardware.
- A malicious keyboard, clipboard manager, or accessibility service observing input.
- Screen recording performed below the app layer (OEM/OS), though `FLAG_SECURE` blocks
  the standard path.
- Coercion to reveal the passphrase (no duress mode in this version).
- Memory dumps from a live, unlocked process by a privileged attacker.
- Weak user passphrases. The app enforces a minimum length (8) and warns, but cannot
  measure entropy.

## Known limitations

- **Compose text state.** `TextField` holds the passphrase as a `String`, which cannot
  be zeroized in place. The UI clears its input fields on unlock and lock return, copies
  into a `CharArray`, and zero-fills the copy after derivation, though a transient
  immutable `String` may remain in managed heap until GC.
- **SQLCipher key representation.** `DatabaseProvider` passes a copy of the DEK to
  SQLCipher's `SupportOpenHelperFactory(passphrase, null, true)` (where the boolean enables
  write-ahead logging, not key clearing). `SQLiteOpenHelper` retains that `byte[]` while
  connections are open, and `DatabaseProvider` retains a reference so it zero-fills the
  buffer in `close()` and on open failure. Native SQLite/SQLCipher page caches are torn
  down when connections close.
- **No secure element binding for passphrase unlock.** The DEK is not hardware-bound for
  passphrase unlock; biometric unlock is Keystore-bound across rotating aliases
  (`cairn.biometric.v1` / `cairn.biometric.v2`).
- **Markdown preview** is rendered as styled plain text with bounded input scanning,
  not HTML. This avoids an HTML engine and any script surface.
- **No screenshot detection.** The app cannot know if a user disabled `FLAG_SECURE` and
  took a screenshot; that is their explicit choice.
- **System-picker grace window & save teardown window.** While a SAF picker or biometric
  enrollment prompt is open, background auto-lock is paused so a backup flow is not
  aborted prematurely (`EXTERNAL_FLOW_TIMEOUT_MS = 120,000 ms`, while screen-off locks
  immediately). On lock/teardown, decrypted UI hides immediately while any already
  pending encrypted write is given up to `1,500 ms` (`PENDING_FLUSH_TIMEOUT_MS`) to
  commit before Room closes; interrupted/failed writes warn the user after reauthentication
  without ever writing plaintext drafts outside the encrypted database.

## Secure development checklist

- [x] No `INTERNET` permission in source, merged, or packaged manifests (enforced by CI).
- [x] Resolved `debugRuntimeClasspath` and `releaseRuntimeClasspath` scanned for network/telemetry libs.
- [x] No logging of note content, keys, passphrases, or decrypted bytes.
- [x] Keys and passphrase copies zero-filled in `finally` blocks and on Room close/open failure.
- [x] GCM IVs are random per operation and never reused.
- [x] AAD binds v2 wrapped keys and v2 backups to their KDF/cipher metadata (with v1 compat reads).
- [x] KDF bounds, format versions, and structural JSON/ZIP checks enforced before decryption or DB writes.
- [x] Metadata read failures and partial storage fail closed (`StorageError`) rather than offering key-overwriting setup.
- [x] Lock / screen-off / immediate background invalidate pending unlocks and close rejected DB opens.
- [x] Verified wipe tracks all cleanup targets with a durable restart marker outside wiped storage.
- [x] Release build has no debuggable flag; `FLAG_SECURE` applied before first frame.
- [x] Dependencies limited to AndroidX, SQLCipher, Hilt, Kotlin.
