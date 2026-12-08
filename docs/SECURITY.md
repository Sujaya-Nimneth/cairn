# Cairn — Security & Privacy Notes

## Guarantees

1. **No network capability.** The manifest has no `android.permission.INTERNET`.
   Android denies socket creation to the process. This is stronger than "we don't
   call the network": even a compromised dependency cannot exfiltrate data.
2. **Encrypted at rest.** The Room database is opened through SQLCipher with a random
   256-bit DEK. No plaintext database, WAL, or SHM file is ever written. DataStore
   contains only UI preferences and AES-GCM-wrapped key material.
3. **Zero-knowledge vault.** The passphrase is never persisted. The DEK is stored only
   wrapped under a PBKDF2-derived KEK or an Android Keystore key.
4. **Keys are ephemeral.** On lock, the DEK is zero-filled, the database is closed,
   and the UI returns to the vault screen. No screen state survives.
5. **No cloud backup.** `allowBackup=false`, backup rules disabled, no
   `INTERNET` permission.
6. **Screenshot protection on by default.** `FLAG_SECURE` blocks screenshots and
   recents previews; configurable in Settings. The lock screen is always secure.
7. **No third-party telemetry.** No analytics, crash reporting, ads, or remote config.

## Cryptographic choices

| Purpose | Algorithm / parameters |
| --- | --- |
| Passphrase KDF | PBKDF2-HMAC-SHA256, 600,000 iterations, 32-byte random salt |
| Key wrapping | AES-256-GCM, 96-bit random IV, AAD `cairn:vault-key:v1` |
| Database | SQLCipher 4.x, 256-bit raw key, HMAC-SHA512 page authentication |
| Backups | AES-256-GCM, fresh 32-byte salt + 96-bit IV per export, AAD `cairn:backup:v1` |
| Biometric wrapper | Android Keystore AES-256-GCM, auth-per-use, `BIOMETRIC_STRONG` |
| Randomness | `java.security.SecureRandom` (Android's `/dev/urandom`-backed CSPRNG) |

PBKDF2 was chosen over Argon2id to avoid bundling a native crypto library; 600,000
iterations meets the OWASP 2023 recommendation for PBKDF2-HMAC-SHA256. The KDF is
parameterized and versioned in the vault metadata, so an Argon2id migration can be
added later without changing the stored format (new `kdf.algorithm` value, re-wrap on
next unlock).

### Why PBKDF2 at 600k is acceptable here

The attacker who steals the device gets the wrapped DEK, not a password hash database.
Each guess costs a full 600k-iteration derivation plus an AES-GCM unwrap attempt. The
salt is unique per vault and per backup, so precomputation is impossible. A strong
passphrase remains the user's responsibility; the UI enforces a minimum length and
shows guidance but does not impose composition rules.

## Threat model

**Mitigated**

- Lost/stolen device with app storage extracted offline.
- ADB backup / cloud backup exfiltration (disabled).
- Screenshot and recents-preview leakage (FLAG_SECURE).
- Shoulder surfing on the lock screen (secure window, masked input).
- Malicious app reading app-private storage (Android sandbox; SQLCipher defense in
  depth).
- Plaintext export left behind by the user: encrypted export is the primary path, and
  plaintext export is explicitly labeled and confirmed.
- Tampered backup files: GCM authentication fails closed.

**Not mitigated**

- Rooted or otherwise compromised OS, kernel, or hardware.
- A malicious keyboard, clipboard manager, or accessibility service observing input.
- Screen recording performed below the app layer (OEM/OS), though FLAG_SECURE blocks
  the standard path.
- Coercion to reveal the passphrase (no duress mode in this version).
- Memory dumps from a live, unlocked process by a privileged attacker.
- Weak user passphrases. The app enforces a minimum length (8) and warns, but cannot
  measure entropy.

## Known limitations

- **Compose text state.** `TextField` holds the passphrase as a `String`, which cannot
  be zeroized in place. The app immediately copies it to a `CharArray`, zeroes the
  copy after derivation, and clears the field state, but a transient immutable
  `String` may remain until GC. A future version can use a custom
  `BasicTextField` + `TextFieldValue`/`CharArray` buffer.
- **SQLCipher key representation.** SQLCipher receives the DEK as raw bytes (via
  `PRAGMA key = "x'…'"` through `SupportOpenHelperFactory`). The passphrase byte array
  is retained by the open helper for the life of the database connection; it is
  cleared when the connection is closed on lock.
- **No secure element binding.** The DEK is not hardware-bound for passphrase unlock;
  biometric unlock is Keystore-bound. Hardware-backed passphrase unlock would require
  a Keystore-wrapped key with user authentication on every unlock, trading
  passphrase-only portability for hardware binding.
- **Markdown preview** is rendered as styled plain text, not HTML. This avoids an HTML
  engine and any script surface. Markdown export preserves the raw text.
- **No screenshot detection.** The app cannot know if a user disabled FLAG_SECURE and
  took a screenshot; that is their explicit choice.
- **System-picker grace window.** While a SAF picker or biometric enrollment prompt is
  open, background auto-lock is paused so a backup flow is not destroyed. A hard
  two-minute timeout bounds this window, and screen-off still locks immediately. This
  is a deliberate usability/security trade-off; a user who hands the unlocked device
  to someone during that window is outside the threat model.

## Secure development checklist

- [x] No `INTERNET` permission in any manifest.
- [x] No logging of note content, keys, passphrases, or decrypted bytes.
- [x] Keys and passphrase copies zero-filled in `finally` blocks.
- [x] GCM IVs are random per operation and never reused.
- [x] AAD binds wrapped keys and backups to their context.
- [x] KDF parameters and format version are authenticated as part of the envelope/AAD
      design (version byte in blob; envelope fields validated before decrypt).
- [x] Database opened only after successful unlock.
- [x] Wipe closes the DB before deleting files.
- [x] Release build has no debuggable flag; `FLAG_SECURE` applied before first frame.
- [x] Dependencies limited to AndroidX, SQLCipher, Hilt, Kotlin.
