package com.cairn.notes.data.backup

import com.cairn.notes.core.crypto.AesGcmCipher
import com.cairn.notes.core.crypto.CryptoAad
import com.cairn.notes.core.crypto.DefaultSecureRandomSource
import com.cairn.notes.core.crypto.KeyDerivation
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

class BackupCodecTest {

    private val json = Json { prettyPrint = true; encodeDefaults = true }
    private val passphrase = "backup passphrase 123".toCharArray()
    private val document = BackupDocument(
        notes = listOf(
            BackupNote(
                id = "note-1",
                title = "Trip list",
                body = "Pack light",
                type = "CHECKLIST",
                tint = 2,
                pinned = true,
                archived = false,
                trashed = false,
                createdAt = 100,
                updatedAt = 200,
                checklist = listOf(
                    BackupChecklistItem("passport", checked = true, order = 0),
                    BackupChecklistItem("charger", checked = false, order = 1),
                ),
                labels = listOf("travel", "personal"),
            ),
        ),
        labels = listOf("travel", "personal"),
    )

    @Test
    fun `encrypted backup round trips`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        val decrypted = BackupCodec.decrypt(envelope, passphrase.copyOf())
        assertEquals(document.notes.size, decrypted.notes.size)
        assertEquals("Trip list", decrypted.notes.first().title)
        assertEquals(2, decrypted.notes.first().checklist.size)
        assertEquals(listOf("travel", "personal"), decrypted.notes.first().labels)
    }

    @Test
    fun `envelope is self describing`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        assertTrue(envelope.contains("\"format\": \"cairn-backup\""))
        assertTrue(envelope.contains("\"algorithm\": \"PBKDF2WithHmacSHA256\""))
        assertTrue(envelope.contains("\"iterations\": 600000"))
        assertTrue(envelope.contains("\"algorithm\": \"AES-256-GCM\""))
        assertTrue(BackupCodec.looksEncrypted(envelope))
    }

    @Test
    fun `wrong passphrase fails closed`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        assertThrows(BackupDecryptionException::class.java) {
            BackupCodec.decrypt(envelope, "wrong passphrase".toCharArray())
        }
    }

    @Test
    fun `tampered ciphertext fails closed`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        val parsed = json.decodeFromString(EncryptedBackupEnvelope.serializer(), envelope)
        val blob = Base64.getDecoder().decode(parsed.ciphertext)
        blob[blob.lastIndex - 1] = (blob[blob.lastIndex - 1].toInt() xor 0x01).toByte()
        val tampered = parsed.copy(
            ciphertext = Base64.getEncoder().encodeToString(blob),
        )
        assertThrows(BackupDecryptionException::class.java) {
            BackupCodec.decrypt(
                json.encodeToString(EncryptedBackupEnvelope.serializer(), tampered),
                passphrase.copyOf(),
            )
        }
    }

    @Test
    fun `envelope IV must match ciphertext IV`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        val parsed = json.decodeFromString(EncryptedBackupEnvelope.serializer(), envelope)
        val tampered = parsed.copy(
            cipher = parsed.cipher.copy(iv = Base64.getEncoder().encodeToString(ByteArray(12))),
        )
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decrypt(
                json.encodeToString(EncryptedBackupEnvelope.serializer(), tampered),
                passphrase.copyOf(),
            )
        }
    }

    @Test
    fun `kdf downgrade is rejected`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        val parsed = json.decodeFromString(EncryptedBackupEnvelope.serializer(), envelope)
        val tampered = parsed.copy(
            kdf = parsed.kdf.copy(iterations = 1_000),
        )
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decrypt(
                json.encodeToString(EncryptedBackupEnvelope.serializer(), tampered),
                passphrase.copyOf(),
            )
        }
    }

    @Test
    fun `kdf iteration explosion is rejected`() {
        val envelope = BackupCodec.encrypt(document, passphrase.copyOf())
        val parsed = json.decodeFromString(EncryptedBackupEnvelope.serializer(), envelope)
        val tampered = parsed.copy(
            kdf = parsed.kdf.copy(iterations = BackupCodec.MAX_ITERATIONS + 1),
        )
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decrypt(
                json.encodeToString(EncryptedBackupEnvelope.serializer(), tampered),
                passphrase.copyOf(),
            )
        }
    }

    @Test
    fun `version 1 envelopes still decrypt`() {
        val random = DefaultSecureRandomSource(SecureRandom())
        val salt = KeyDerivation.randomSalt(random)
        val key = KeyDerivation.deriveKey(
            passphrase.copyOf(),
            salt,
            KeyDerivation.DEFAULT_ITERATIONS,
        )
        val plaintext = BackupCodec.encodePlaintext(document).toByteArray(StandardCharsets.UTF_8)
        val blob = try {
            AesGcmCipher.encrypt(key, plaintext, CryptoAad.BACKUP, random)
        } finally {
            plaintext.fill(0)
            key.fill(0)
        }
        val iv = blob.copyOfRange(1, 1 + AesGcmCipher.IV_BYTES)
        val envelope = EncryptedBackupEnvelope(
            version = 1,
            kdf = BackupKdf(
                algorithm = KeyDerivation.ALGORITHM,
                iterations = KeyDerivation.DEFAULT_ITERATIONS,
                salt = Base64.getEncoder().encodeToString(salt),
            ),
            cipher = BackupCipher(
                algorithm = "AES-256-GCM",
                iv = Base64.getEncoder().encodeToString(iv),
            ),
            ciphertext = Base64.getEncoder().encodeToString(blob),
        )
        val decoded = BackupCodec.decrypt(
            json.encodeToString(EncryptedBackupEnvelope.serializer(), envelope),
            passphrase.copyOf(),
        )
        assertEquals(document.notes.first().title, decoded.notes.first().title)
    }

    @Test
    fun `plaintext json round trips`() {
        val text = BackupCodec.encodePlaintext(document)
        val decoded = BackupCodec.decodePlaintext(text)
        assertEquals(document.notes.first().title, decoded.notes.first().title)
        assertEquals(document.labels, decoded.labels)
    }

    @Test
    fun `short backup passphrases are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.encrypt(document, "short".toCharArray())
        }
    }

    @Test
    fun `oversized encoded files and field lengths are rejected without truncation`() {
        val oversizedTitle = document.copy(
            notes = listOf(
                document.notes.first().copy(
                    title = "t".repeat(BackupLimits.STANDARD.maxTitleChars + 1),
                ),
            ),
        )
        assertThrows(BackupSizeLimitException::class.java) {
            BackupCodec.encodePlaintext(oversizedTitle)
        }
        assertThrows(BackupSizeLimitException::class.java) {
            BackupCodec.encrypt(oversizedTitle, passphrase.copyOf())
        }

        val customLimits = BackupLimits.STANDARD.copy(maxEncodedFileBytes = 64)
        val encoded = BackupCodec.encrypt(document, passphrase.copyOf())
        assertThrows(BackupSizeLimitException::class.java) {
            BackupCodec.decrypt(encoded, passphrase.copyOf(), customLimits)
        }
    }

    @Test
    fun `empty objects unrelated json and missing required fields are rejected`() {
        listOf(
            "{}",
            "[]",
            """{"unrelated": true}""",
            """{"format": "cairn"}""",
            """{"format": "cairn", "version": 1}""",
            """{"format": "cairn", "version": "1", "notes": []}""",
            """{"format": "cairn", "version": 1, "notes": "bad"}""",
            """{"format": "cairn", "version": 1, "notes": [], "labels": [123]}""",
        ).forEach { payload ->
            assertThrows(BackupFormatException::class.java) {
                BackupCodec.decodePlaintext(payload)
            }
        }
        assertThrows(BackupVersionException::class.java) {
            BackupCodec.decodePlaintext("""{"format": "cairn", "version": 2, "notes": []}""")
        }
        assertThrows(BackupVersionException::class.java) {
            BackupCodec.decodePlaintext("""{"format": "cairn", "version": 0, "notes": []}""")
        }
    }

    @Test
    fun `encrypted decode rejects plaintext format empty passphrase and unsupported versions`() {
        val plain = BackupCodec.encodePlaintext(document)
        assertThrows(BackupFormatMismatchException::class.java) {
            BackupCodec.decrypt(plain, passphrase.copyOf())
        }
        val encrypted = BackupCodec.encrypt(document, passphrase.copyOf())
        assertThrows(BackupDecryptionException::class.java) {
            BackupCodec.decrypt(encrypted, CharArray(0))
        }
        val parsed = json.decodeFromString(EncryptedBackupEnvelope.serializer(), encrypted)
        val v99 = json.encodeToString(EncryptedBackupEnvelope.serializer(), parsed.copy(version = 99))
        assertThrows(BackupVersionException::class.java) {
            BackupCodec.decrypt(v99, passphrase.copyOf())
        }
    }
}
