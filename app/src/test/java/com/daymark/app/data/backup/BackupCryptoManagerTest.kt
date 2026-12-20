package com.daymark.app.data.backup

import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupOperationResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoManagerTest {

    private val cryptoManager = BackupCryptoManager()
    private val json = Json { encodeDefaults = true }

    @Test
    fun encryptAndDecrypt_roundTripWithStrongPassphrase_succeeds() {
        val plaintext = """{"hello":"daymark","unicode":"✓"}"""
        val passphrase = "correct-horse-battery-staple".toCharArray()

        val encrypted = cryptoManager.encrypt(plaintext, passphrase) as BackupOperationResult.Success
        val decrypted = cryptoManager.decrypt(encrypted.value, passphrase) as BackupOperationResult.Success

        assertEquals(plaintext, decrypted.value)
        val envelope = json.decodeFromString(DaymarkEncryptedEnvelope.serializer(), encrypted.value)
        assertEquals(BackupCryptoManager.FORMAT_ID, envelope.format)
        assertEquals(1, envelope.schemaVersion)
        assertEquals("PBKDF2WithHmacSHA256", envelope.kdf)
        assertEquals(600_000, envelope.iterations)
        assertEquals(256, envelope.keyBits)
        assertEquals("AES/GCM/NoPadding", envelope.cipher)
        assertEquals(128, envelope.tagBits)
    }

    @Test
    fun repeatedEncryption_generatesDistinctSaltAndIv() {
        val plaintext = """{"sample":"payload"}"""
        val passphrase = "another-valid-passphrase".toCharArray()

        val firstRaw = (cryptoManager.encrypt(plaintext, passphrase) as BackupOperationResult.Success).value
        val secondRaw = (cryptoManager.encrypt(plaintext, passphrase) as BackupOperationResult.Success).value

        val first = json.decodeFromString(DaymarkEncryptedEnvelope.serializer(), firstRaw)
        val second = json.decodeFromString(DaymarkEncryptedEnvelope.serializer(), secondRaw)

        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.ivBase64, second.ivBase64)
        assertNotEquals(first.ciphertextBase64, second.ciphertextBase64)
    }

    @Test
    fun createBackup_rejectsPassphraseShorterThan12Chars_whileRestoreAcceptsShortLegacyPassphrase() {
        val shortPass = "legacy9".toCharArray()
        val createResult = cryptoManager.encrypt("{}", shortPass)
        assertTrue(createResult is BackupOperationResult.Failure)
        assertEquals(
            BackupError.PassphraseTooShort(12),
            (createResult as BackupOperationResult.Failure).error,
        )

        // Simulate an older valid encrypted envelope whose passphrase was shorter than 12 chars.
        val legacyEnvelope = encryptDirectForTest("{\"legacy\":true}", shortPass, iterations = 600_000)
        val decryptResult = cryptoManager.decrypt(legacyEnvelope, shortPass)
        assertTrue(decryptResult is BackupOperationResult.Success)
        assertEquals("{\"legacy\":true}", (decryptResult as BackupOperationResult.Success).value)
    }

    @Test
    fun decrypt_rejectsEmptyPassphrase() {
        val encrypted = (cryptoManager.encrypt("{}", "valid-passphrase-123".toCharArray())
            as BackupOperationResult.Success).value

        val result = cryptoManager.decrypt(encrypted, CharArray(0))
        assertTrue(result is BackupOperationResult.Failure)
        assertEquals(BackupError.EmptyPassphrase, (result as BackupOperationResult.Failure).error)
    }

    @Test
    fun decrypt_withWrongPassphrase_failsWithoutLeakingPlaintext() {
        val encrypted = (cryptoManager.encrypt("""{"secret":42}""", "right-passphrase-99".toCharArray())
            as BackupOperationResult.Success).value

        val result = cryptoManager.decrypt(encrypted, "wrong-passphrase-99".toCharArray())
        assertTrue(result is BackupOperationResult.Failure)
        assertEquals(BackupError.WrongPassphraseOrTampered, (result as BackupOperationResult.Failure).error)
    }

    @Test
    fun decrypt_rejectsUnsupportedOrTamperedHeaderFieldsIndividually() {
        val validPass = "authenticated-metadata-123".toCharArray()
        val validRaw = (cryptoManager.encrypt("""{"data":"protected"}""", validPass)
            as BackupOperationResult.Success).value
        val validEnvelope = json.decodeFromString(DaymarkEncryptedEnvelope.serializer(), validRaw)

        // 1-7: Format & algorithm metadata alterations
        val headerTamperCases = listOf(
            validEnvelope.copy(format = "OTHER_FORMAT"),
            validEnvelope.copy(schemaVersion = 99),
            validEnvelope.copy(kdf = "PBKDF2WithHmacSHA1"),
            validEnvelope.copy(iterations = 100_000),
            validEnvelope.copy(keyBits = 128),
            validEnvelope.copy(cipher = "AES/CBC/PKCS5Padding"),
            validEnvelope.copy(tagBits = 96),
        )
        headerTamperCases.forEach { tampered ->
            val raw = json.encodeToString(DaymarkEncryptedEnvelope.serializer(), tampered)
            val result = cryptoManager.decrypt(raw, validPass)
            assertTrue(result is BackupOperationResult.Failure)
            assertTrue((result as BackupOperationResult.Failure).error is BackupError.UnsupportedFormatOrAlgorithm)
        }

        // Valid header change within allowed bounds (iterations increased) MUST still fail GCM AAD check!
        val aadIterationTamper = validEnvelope.copy(iterations = validEnvelope.iterations + 1)
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(aadIterationTamper), validPass) as BackupOperationResult.Failure).error,
        )

        // 8: Salt flip fails GCM tag + AAD
        val saltBytes = Base64.getDecoder().decode(validEnvelope.saltBase64)
        saltBytes[0] = (saltBytes[0].toInt() xor 0x01).toByte()
        val tamperedSalt = validEnvelope.copy(saltBase64 = Base64.getEncoder().encodeToString(saltBytes))
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(tamperedSalt), validPass) as BackupOperationResult.Failure).error,
        )

        // 9: IV flip fails GCM tag + AAD
        val ivBytes = Base64.getDecoder().decode(validEnvelope.ivBase64)
        ivBytes[0] = (ivBytes[0].toInt() xor 0x01).toByte()
        val tamperedIv = validEnvelope.copy(ivBase64 = Base64.getEncoder().encodeToString(ivBytes))
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(tamperedIv), validPass) as BackupOperationResult.Failure).error,
        )

        // Ciphertext flip fails GCM tag
        val cipherBytes = Base64.getDecoder().decode(validEnvelope.ciphertextBase64)
        cipherBytes[cipherBytes.lastIndex] = (cipherBytes.last().toInt() xor 0xFF).toByte()
        val tamperedCipher = validEnvelope.copy(ciphertextBase64 = Base64.getEncoder().encodeToString(cipherBytes))
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(tamperedCipher), validPass) as BackupOperationResult.Failure).error,
        )
    }

    @Test
    fun macPbkdf2Implementation_isBitIdenticalAndInteroperableWithSecretKeyFactory() {
        val plaintext = """{"unicode":"✓ naïve € 12345","count":120}"""
        val unicodePassphrase = "pässwörd-✓-extra-long".toCharArray()

        // External SecretKeyFactory encrypt -> BackupCryptoManager (Conscrypt/Mac RFC2898) decrypt
        val skfEncrypted = encryptDirectForTest(
            plaintext = plaintext,
            passphrase = unicodePassphrase,
            iterations = BackupCryptoManager.DEFAULT_ITERATIONS,
        )
        val decrypted = cryptoManager.decrypt(skfEncrypted, unicodePassphrase) as BackupOperationResult.Success
        assertEquals(plaintext, decrypted.value)

        // BackupCryptoManager encrypt -> External SecretKeyFactory decrypt
        val macEncrypted = (cryptoManager.encrypt(plaintext, unicodePassphrase) as BackupOperationResult.Success).value
        val envelope = json.decodeFromString(DaymarkEncryptedEnvelope.serializer(), macEncrypted)
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(envelope.saltBase64)
        val iv = decoder.decode(envelope.ivBase64)
        val ciphertext = decoder.decode(envelope.ciphertextBase64)

        val spec = PBEKeySpec(unicodePassphrase, salt, envelope.iterations, envelope.keyBits)
        val skfKey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val aad = BackupCryptoManager.canonicalAadBytes(
            format = envelope.format,
            schemaVersion = envelope.schemaVersion,
            kdf = envelope.kdf,
            iterations = envelope.iterations,
            keyBits = envelope.keyBits,
            cipher = envelope.cipher,
            tagBits = envelope.tagBits,
            saltBase64 = envelope.saltBase64,
            ivBase64 = envelope.ivBase64,
        )
        val cipher = Cipher.getInstance(envelope.cipher)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(skfKey, "AES"), GCMParameterSpec(envelope.tagBits, iv))
        cipher.updateAAD(aad)
        val recoveredPlaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        skfKey.fill(0)

        assertEquals(plaintext, recoveredPlaintext)
    }

    private fun encryptDirectForTest(
        plaintext: String,
        passphrase: CharArray,
        iterations: Int,
    ): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val ivB64 = Base64.getEncoder().encodeToString(iv)

        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()

        val aad = BackupCryptoManager.canonicalAadBytes(
            format = BackupCryptoManager.FORMAT_ID,
            schemaVersion = 1,
            kdf = BackupCryptoManager.KDF_ALGORITHM,
            iterations = iterations,
            keyBits = 256,
            cipher = BackupCryptoManager.CIPHER_ALGORITHM,
            tagBits = 128,
            saltBase64 = saltB64,
            ivBase64 = ivB64,
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        keyBytes.fill(0)

        return json.encodeToString(
            DaymarkEncryptedEnvelope(
                format = BackupCryptoManager.FORMAT_ID,
                schemaVersion = 1,
                kdf = BackupCryptoManager.KDF_ALGORITHM,
                iterations = iterations,
                keyBits = 256,
                cipher = BackupCryptoManager.CIPHER_ALGORITHM,
                tagBits = 128,
                saltBase64 = saltB64,
                ivBase64 = ivB64,
                ciphertextBase64 = Base64.getEncoder().encodeToString(ciphertext),
            ),
        )
    }
}
