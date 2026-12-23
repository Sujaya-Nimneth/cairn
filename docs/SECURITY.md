# Cairn — Security & Privacy Model

## Core guarantees

1. **No network capability.** The manifest omits `android.permission.INTERNET`, so the OS
   denies socket creation even if a dependency were compromised. Source manifests, merged
   manifests, packaged APKs, runtime classpaths, and app sources (including logging APIs)
   are verified by `scripts/verify-privacy.sh --strict` in CI.
2. **Encrypted at rest.** Room runs over SQLCipher with a random 256-bit DEK. No
   plaintext DB, WAL, or SHM file is written; DataStore stores only UI preferences and
   AES-GCM-wrapped key material.
3. **Zero-knowledge vault.** Passphrases are never persisted. Missing, incomplete, or
   unreadable vault metadata fails closed to a retry screen rather than offering
   destructive first-run setup.
4. **Ephemeral keys & lock precedence.** Lock, screen-off, and immediate backgrounding
   advance the unlock epoch so in-flight passphrase or biometric unlocks abort before
   installing keys, close any newly opened DB handle, zero-fill key/passphrase buffers,
   and unmount decrypted screens.
5. **No cloud backup or cleartext traffic.** `allowBackup=false`,
   `fullBackupContent=false`, `usesCleartextTraffic=false`, and `dataExtractionRules`
   exclusions are enforced on source and merged manifests.
6. **Screen privacy.** `FLAG_SECURE` and `setRecentsScreenshotEnabled(false)` (API 33+)
   are enabled by default before the first frame; the lock screen is always secure.
7. **Verifiable wipe.** Confirmed wipe persists an `fd.sync()` marker outside wiped
   storage (`noBackupFilesDir/cairn_wipe_in_progress.marker`), deletes Room files,
   DataStore, both biometric Keystore aliases (`cairn.biometric.v1`, `cairn.biometric.v2`),
   and `cacheDir`, and resumes incomplete cleanup on restart until every target is clear.

## Cryptographic choices

| Purpose | Algorithm / parameters |
| --- | --- |
| Passphrase KDF | PBKDF2-HMAC-SHA256, 600,000 iterations (`600,000..5,000,000` read bound), 32-byte salt |
| Vault key wrap | AES-256-GCM, 96-bit random IV, v2 AAD `cairn:vault-key:v2\|<ver>\|<kdf>\|<iter>\|<salt_b64>` (v1 read compat) |
| Database | SQLCipher 4.x, 256-bit random DEK, HMAC-SHA512 page authentication |
| Backups | Independent passphrase, PBKDF2-HMAC-SHA256 (`600k..5M`), AES-256-GCM, fresh salt & IV, v2 AAD `cairn:backup:v2\|...` (v1 read compat) |
| Biometrics | Android Keystore AES-256-GCM, auth-per-use, `BIOMETRIC_STRONG`, dual rotating aliases |
| CSPRNG | `java.security.SecureRandom` |

### Why PBKDF2 at 600k is acceptable here

PBKDF2 avoids bundling an extra native crypto library while meeting the OWASP 2023 floor
for PBKDF2-HMAC-SHA256, and the `5,000,000` upper bound blocks CPU DoS from tampered
metadata. An attacker who extracts device storage gets only a uniquely salted wrapped
DEK—each guess pays a full 600k-iteration derivation plus GCM unwrap. The KDF is
versioned in metadata for future migration. Passphrase strength remains the user's
responsibility (UI enforces length >= 8 without composition rules).

## Threat model

**Mitigated**

- Offline extraction of app storage from a lost or stolen device.
- ADB backup and cloud backup exfiltration.
- Screenshot and recents-preview leakage (`FLAG_SECURE`).
- Shoulder surfing on the lock screen (secure window, masked input, input cleared on
  unlock and return to lock).
- Malicious non-root apps reading private storage (Android sandbox + SQLCipher).
- Plaintext export surprises: encrypted export is primary; plaintext JSON and Markdown
  ZIP require explicit pre-picker confirmation covering archived and trashed notes.
- Tampered, truncated, wrong-mode, or structurally invalid backups: `BackupImportMode`
  (`ENCRYPTED` vs `PLAINTEXT`), GCM authentication, shared size caps, and atomic
  rollback transactions fail closed.

**Not mitigated / boundaries**

- **User-chosen Storage Access Framework (SAF) destinations.** The document provider
  picked by the user runs outside Cairn's process and may sync to cloud storage.
  Confidentiality across untrusted/synced providers depends on using **encrypted backup
  export** with a strong independent passphrase.
- Rooted or compromised OS, kernel, or hardware.
- Malicious keyboard, clipboard manager, or accessibility service observing input.
- OS/OEM-level screen recording below `FLAG_SECURE`.
- Coercion to reveal the passphrase (no duress mode).
- Live memory dumps from an unlocked process by a privileged attacker.
- Weak user passphrases.

## Known limitations

- **Compose text state.** `TextField` holds the passphrase in an immutable `String` until
  GC. UI state clears fields on unlock and lock return, copies into a `CharArray`, and
  zero-fills the array after derivation.
- **SQLCipher key buffer.** `DatabaseProvider` passes a DEK copy to SQLCipher's
  `SupportOpenHelperFactory(passphrase, null, true)` (WAL enabled; buffer not auto-cleared)
  and zero-fills its retained reference on `close()` and failed `open()`.
- **Hardware binding.** Passphrase unlock is not hardware-bound; biometric unlock is
  Keystore-bound across rotating aliases (`cairn.biometric.v1` / `cairn.biometric.v2`).
- **Markdown preview.** Rendered as bounded styled plain text rather than HTML to avoid
  an HTML engine and script surface.
- **Screenshot toggle.** Disabling `FLAG_SECURE` in Settings is an explicit user choice;
  Cairn does not detect screenshots.
- **External-flow & teardown windows.** Background auto-lock pauses up to
  `EXTERNAL_FLOW_TIMEOUT_MS` (120 s) during SAF/biometric pickers (screen-off still locks
  immediately). On lock, decrypted UI hides immediately while pending encrypted writes get
  up to `PENDING_FLUSH_TIMEOUT_MS` (1,500 ms) before Room closes; interrupted writes warn
  after next unlock without writing plaintext drafts outside Room.
