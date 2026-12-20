package com.daymark.app.data.backup

import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupOperationResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.CharBuffer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class Api26CryptoCompatibilityDeviceTest {

    private val cryptoManager = BackupCryptoManager()
    private val json = Json { encodeDefaults = true }

    @Test
    fun macHmacSha256_resolvesAndDerivesBitIdenticalKeys_forAsciiAndUnicodeVectors() {
        val mac = Mac.getInstance("HmacSHA256")
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        assertNotNull(mac.provider)
        assertNotNull(skf.provider)
        Log.i(
            TAG,
            "sdk=${Build.VERSION.SDK_INT} macProvider=${mac.provider.name}:${mac.provider.version} " +
                "skfProvider=${skf.provider.name}:${skf.provider.version}",
        )

        val fixedSalt = "daymark-salt-v1!".toByteArray(Charsets.UTF_8) // 16 bytes
        val fixedIv = "daymark-iv12".toByteArray(Charsets.UTF_8) // 12 bytes
        val iterations = BackupCryptoManager.DEFAULT_ITERATIONS
        val cases = listOf(
            "ASCII" to "Daymark-ASCII-Passphrase-2026".toCharArray(),
            "Unicode" to "pässwörd-✓-€-日本語-2026".toCharArray(),
        )

        cases.forEach { (label, passphrase) ->
            // 1. Direct RFC 2898 Mac("HmacSHA256") vs SecretKeyFactory("PBKDF2WithHmacSHA256") 256-bit key check
            val macKey = deriveRfc2898WithMac(passphrase, fixedSalt, iterations, BackupCryptoManager.KEY_BITS)
            val pbeSpec = PBEKeySpec(passphrase, fixedSalt, iterations, BackupCryptoManager.KEY_BITS)
            val skfKey = skf.generateSecret(pbeSpec).encoded
            pbeSpec.clearPassword()
            try {
                assertArrayEquals("Key mismatch for $label passphrase on API ${Build.VERSION.SDK_INT}", skfKey, macKey)
            } finally {
                macKey.fill(0)
            }

            // 2. Fixed vector SecretKeyFactory encrypt -> BackupCryptoManager.decrypt
            val plaintext = """{"api":${Build.VERSION.SDK_INT},"kind":"$label","unicode":"✓ € 日本語"}"""
            val skfEnvelope = encryptWithExplicitKey(
                plaintext = plaintext,
                keyBytes = skfKey,
                salt = fixedSalt,
                iv = fixedIv,
                iterations = iterations,
            )
            skfKey.fill(0)
            val decryptedByManager = cryptoManager.decrypt(skfEnvelope, passphrase.copyOf())
            assertTrue("BackupCryptoManager decrypt failed for $label", decryptedByManager is BackupOperationResult.Success)
            assertEquals(plaintext, (decryptedByManager as BackupOperationResult.Success).value)

            // 3. BackupCryptoManager.encrypt (random salt/IV) -> SecretKeyFactory decrypt
            val encryptedByManager = cryptoManager.encrypt(plaintext, passphrase.copyOf())
            assertTrue("BackupCryptoManager encrypt failed for $label", encryptedByManager is BackupOperationResult.Success)
            val envelope = json.decodeFromString(
                DaymarkEncryptedEnvelope.serializer(),
                (encryptedByManager as BackupOperationResult.Success).value,
            )
            val recovered = decryptWithSecretKeyFactory(envelope, passphrase.copyOf(), skf)
            assertEquals(plaintext, recovered)
        }
    }

    @Test
    fun aesGcm_rejectsWrongPassphraseAndModifiedAuthenticatedHeaderFields() {
        val passphrase = "pässwörd-✓-auth-header-test".toCharArray()
        val plaintext = """{"protected":true,"sdk":${Build.VERSION.SDK_INT}}"""
        val encrypted = cryptoManager.encrypt(plaintext, passphrase.copyOf()) as BackupOperationResult.Success
        val validEnvelope = json.decodeFromString(DaymarkEncryptedEnvelope.serializer(), encrypted.value)

        // Wrong ASCII and Unicode passphrases must fail authentication
        val wrongAscii = cryptoManager.decrypt(encrypted.value, "wrong-ascii-passphrase".toCharArray())
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (wrongAscii as BackupOperationResult.Failure).error,
        )
        val wrongUnicode = cryptoManager.decrypt(encrypted.value, "pässwörd-✗-auth-header-test".toCharArray())
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (wrongUnicode as BackupOperationResult.Failure).error,
        )

        // Unsupported metadata alterations
        val headerRejects = listOf(
            validEnvelope.copy(format = "UNTRUSTED"),
            validEnvelope.copy(schemaVersion = 2),
            validEnvelope.copy(kdf = "PBKDF2WithHmacSHA1"),
            validEnvelope.copy(iterations = 100_000),
            validEnvelope.copy(keyBits = 128),
            validEnvelope.copy(cipher = "AES/CBC/PKCS5Padding"),
            validEnvelope.copy(tagBits = 96),
        )
        headerRejects.forEach { tampered ->
            val result = cryptoManager.decrypt(json.encodeToString(tampered), passphrase.copyOf())
            assertTrue(result is BackupOperationResult.Failure)
            assertTrue((result as BackupOperationResult.Failure).error is BackupError.UnsupportedFormatOrAlgorithm)
        }

        // Valid-range AAD alterations (iterations+1, flipped salt byte, flipped IV byte) must fail GCM AAD check
        val aadIterationTamper = validEnvelope.copy(iterations = validEnvelope.iterations + 1)
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(aadIterationTamper), passphrase.copyOf()) as BackupOperationResult.Failure).error,
        )

        val decoder = Base64.getDecoder()
        val encoder = Base64.getEncoder()

        val saltBytes = decoder.decode(validEnvelope.saltBase64)
        saltBytes[0] = (saltBytes[0].toInt() xor 0x01).toByte()
        val saltTampered = validEnvelope.copy(saltBase64 = encoder.encodeToString(saltBytes))
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(saltTampered), passphrase.copyOf()) as BackupOperationResult.Failure).error,
        )

        val ivBytes = decoder.decode(validEnvelope.ivBase64)
        ivBytes[0] = (ivBytes[0].toInt() xor 0x01).toByte()
        val ivTampered = validEnvelope.copy(ivBase64 = encoder.encodeToString(ivBytes))
        assertEquals(
            BackupError.WrongPassphraseOrTampered,
            (cryptoManager.decrypt(json.encodeToString(ivTampered), passphrase.copyOf()) as BackupOperationResult.Failure).error,
        )
    }

    private fun deriveRfc2898WithMac(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyBits: Int,
    ): ByteArray {
        val passBuffer = Charsets.UTF_8.encode(CharBuffer.wrap(passphrase))
        val passBytes = ByteArray(passBuffer.remaining()).also { passBuffer.get(it) }
        val mac = Mac.getInstance("HmacSHA256")
        val macLen = mac.macLength
        val keyLen = keyBits / 8
        val derived = ByteArray(keyLen)
        val saltBlock = ByteArray(salt.size + 4)
        val u = ByteArray(macLen)
        val blockXor = ByteArray(macLen)
        System.arraycopy(salt, 0, saltBlock, 0, salt.size)
        return try {
            mac.init(SecretKeySpec(passBytes, "HmacSHA256"))
            val blockCount = (keyLen + macLen - 1) / macLen
            var offset = 0
            for (blockIndex in 1..blockCount) {
                saltBlock[salt.size] = (blockIndex ushr 24).toByte()
                saltBlock[salt.size + 1] = (blockIndex ushr 16).toByte()
                saltBlock[salt.size + 2] = (blockIndex ushr 8).toByte()
                saltBlock[salt.size + 3] = blockIndex.toByte()
                mac.update(saltBlock, 0, saltBlock.size)
                mac.doFinal(u, 0)
                System.arraycopy(u, 0, blockXor, 0, macLen)
                for (i in 2..iterations) {
                    mac.update(u, 0, macLen)
                    mac.doFinal(u, 0)
                    for (j in 0 until macLen) {
                        blockXor[j] = (blockXor[j].toInt() xor u[j].toInt()).toByte()
                    }
                }
                val toCopy = minOf(macLen, keyLen - offset)
                System.arraycopy(blockXor, 0, derived, offset, toCopy)
                offset += toCopy
            }
            derived
        } finally {
            passBytes.fill(0)
            if (passBuffer.hasArray()) passBuffer.array().fill(0)
            saltBlock.fill(0)
            u.fill(0)
            blockXor.fill(0)
        }
    }

    private fun encryptWithExplicitKey(
        plaintext: String,
        keyBytes: ByteArray,
        salt: ByteArray,
        iv: ByteArray,
        iterations: Int,
    ): String {
        val encoder = Base64.getEncoder()
        val saltB64 = encoder.encodeToString(salt)
        val ivB64 = encoder.encodeToString(iv)
        val aad = BackupCryptoManager.canonicalAadBytes(
            format = BackupCryptoManager.FORMAT_ID,
            schemaVersion = BackupCryptoManager.CURRENT_ENVELOPE_VERSION,
            kdf = BackupCryptoManager.KDF_ALGORITHM,
            iterations = iterations,
            keyBits = BackupCryptoManager.KEY_BITS,
            cipher = BackupCryptoManager.CIPHER_ALGORITHM,
            tagBits = BackupCryptoManager.TAG_BITS,
            saltBase64 = saltB64,
            ivBase64 = ivB64,
        )
        val cipher = Cipher.getInstance(BackupCryptoManager.CIPHER_ALGORITHM)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(BackupCryptoManager.TAG_BITS, iv),
        )
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return json.encodeToString(
            DaymarkEncryptedEnvelope(
                format = BackupCryptoManager.FORMAT_ID,
                schemaVersion = BackupCryptoManager.CURRENT_ENVELOPE_VERSION,
                kdf = BackupCryptoManager.KDF_ALGORITHM,
                iterations = iterations,
                keyBits = BackupCryptoManager.KEY_BITS,
                cipher = BackupCryptoManager.CIPHER_ALGORITHM,
                tagBits = BackupCryptoManager.TAG_BITS,
                saltBase64 = saltB64,
                ivBase64 = ivB64,
                ciphertextBase64 = encoder.encodeToString(ct),
            ),
        )
    }

    private fun decryptWithSecretKeyFactory(
        envelope: DaymarkEncryptedEnvelope,
        passphrase: CharArray,
        skf: SecretKeyFactory,
    ): String {
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(envelope.saltBase64)
        val iv = decoder.decode(envelope.ivBase64)
        val ct = decoder.decode(envelope.ciphertextBase64)
        val spec = PBEKeySpec(passphrase, salt, envelope.iterations, envelope.keyBits)
        val keyBytes = skf.generateSecret(spec).encoded
        spec.clearPassword()
        return try {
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
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(envelope.tagBits, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(ct).toString(Charsets.UTF_8)
        } finally {
            keyBytes.fill(0)
        }
    }

    private companion object {
        const val TAG = "DaymarkApi26Crypto"
    }
}
