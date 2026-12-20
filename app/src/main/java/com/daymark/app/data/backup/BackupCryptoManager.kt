package com.daymark.app.data.backup

import com.daymark.app.core.common.PerfTrace
import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupOperationResult
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.CharBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles passphrase-derived AES-256-GCM authenticated encryption and decryption
 * for `.daymark` portable backups using PBKDF2WithHmacSHA256 (>= 600,000 iterations)
 * and canonical header AAD binding across all 9 envelope metadata fields.
 */
@Singleton
class BackupCryptoManager @Inject constructor() {

    private val secureRandom = SecureRandom()
    private val envelopeJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    data class TimedCryptoOutput(
        val value: String,
        val envelopeMs: Double,
        val pbkdf2Ms: Double,
        val hmacInitMs: Double,
        val pbkdf2LoopMs: Double,
        val aesGcmMs: Double,
        val threadName: String,
    )

    private data class DerivedKeyMetrics(
        val keyBytes: ByteArray,
        val hmacInitMs: Double,
        val pbkdf2LoopMs: Double,
        val totalMs: Double,
    )

    fun encrypt(
        plaintextUtf8: String,
        passphrase: CharArray,
    ): BackupOperationResult<String> = when (val res = encryptTimed(plaintextUtf8, passphrase)) {
        is BackupOperationResult.Success -> BackupOperationResult.Success(res.value.value)
        is BackupOperationResult.PartialSuccess -> BackupOperationResult.Failure(BackupError.IoFailure("Unexpected partial encryption"))
        is BackupOperationResult.Failure -> res
    }

    fun encryptTimed(
        plaintextUtf8: String,
        passphrase: CharArray,
    ): BackupOperationResult<TimedCryptoOutput> {
        if (passphrase.size < MIN_CREATION_PASSPHRASE_LENGTH) {
            return BackupOperationResult.Failure(BackupError.PassphraseTooShort(MIN_CREATION_PASSPHRASE_LENGTH))
        }

        val prepStartNs = System.nanoTime()
        val salt = ByteArray(SALT_BYTES)
        val iv = ByteArray(IV_BYTES)
        secureRandom.nextBytes(salt)
        secureRandom.nextBytes(iv)

        val encoder = Base64.getEncoder()
        val saltBase64 = encoder.encodeToString(salt)
        val ivBase64 = encoder.encodeToString(iv)
        val prepElapsedNs = System.nanoTime() - prepStartNs

        val kdf = deriveAesKeyBytesWithTimings(passphrase, salt, DEFAULT_ITERATIONS, KEY_BITS)
        val keyBytes = kdf.keyBytes

        val gcmStartNs = System.nanoTime()
        return try {
            val aadBytes = canonicalAadBytes(
                format = FORMAT_ID,
                schemaVersion = CURRENT_ENVELOPE_VERSION,
                kdf = KDF_ALGORITHM,
                iterations = DEFAULT_ITERATIONS,
                keyBits = KEY_BITS,
                cipher = CIPHER_ALGORITHM,
                tagBits = TAG_BITS,
                saltBase64 = saltBase64,
                ivBase64 = ivBase64,
            )
            val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
            val keySpec = SecretKeySpec(keyBytes, "AES")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aadBytes)
            val ciphertext = cipher.doFinal(plaintextUtf8.toByteArray(Charsets.UTF_8))

            val envelope = DaymarkEncryptedEnvelope(
                format = FORMAT_ID,
                schemaVersion = CURRENT_ENVELOPE_VERSION,
                kdf = KDF_ALGORITHM,
                iterations = DEFAULT_ITERATIONS,
                keyBits = KEY_BITS,
                cipher = CIPHER_ALGORITHM,
                tagBits = TAG_BITS,
                saltBase64 = saltBase64,
                ivBase64 = ivBase64,
                ciphertextBase64 = encoder.encodeToString(ciphertext),
            )
            val encoded = envelopeJson.encodeToString(envelope)
            val gcmElapsedNs = System.nanoTime() - gcmStartNs
            BackupOperationResult.Success(
                TimedCryptoOutput(
                    value = encoded,
                    envelopeMs = PerfTrace.toMs(prepElapsedNs),
                    pbkdf2Ms = kdf.totalMs,
                    hmacInitMs = kdf.hmacInitMs,
                    pbkdf2LoopMs = kdf.pbkdf2LoopMs,
                    aesGcmMs = PerfTrace.toMs(gcmElapsedNs),
                    threadName = Thread.currentThread().name,
                ),
            )
        } catch (ex: GeneralSecurityException) {
            BackupOperationResult.Failure(BackupError.IoFailure(ex.message ?: "Encryption failure"))
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(
        envelopeRaw: String,
        passphrase: CharArray,
    ): BackupOperationResult<String> = when (val res = decryptTimed(envelopeRaw, passphrase)) {
        is BackupOperationResult.Success -> BackupOperationResult.Success(res.value.value)
        is BackupOperationResult.PartialSuccess -> BackupOperationResult.Failure(BackupError.WrongPassphraseOrTampered)
        is BackupOperationResult.Failure -> res
    }

    fun decryptTimed(
        envelopeRaw: String,
        passphrase: CharArray,
    ): BackupOperationResult<TimedCryptoOutput> {
        if (passphrase.isEmpty()) {
            return BackupOperationResult.Failure(BackupError.EmptyPassphrase)
        }

        val envStartNs = System.nanoTime()
        val envelope = try {
            envelopeJson.decodeFromString(DaymarkEncryptedEnvelope.serializer(), envelopeRaw)
        } catch (ex: SerializationException) {
            return BackupOperationResult.Failure(BackupError.CorruptOrMalformedBackup("Invalid envelope JSON"))
        } catch (ex: IllegalArgumentException) {
            return BackupOperationResult.Failure(BackupError.CorruptOrMalformedBackup("Malformed envelope payload"))
        }

        validateEnvelopeHeader(envelope)?.let { err ->
            return BackupOperationResult.Failure(err)
        }

        val decoder = Base64.getDecoder()
        val salt = try {
            decoder.decode(envelope.saltBase64)
        } catch (_: IllegalArgumentException) {
            return BackupOperationResult.Failure(BackupError.CorruptOrMalformedBackup("Invalid salt encoding"))
        }
        val iv = try {
            decoder.decode(envelope.ivBase64)
        } catch (_: IllegalArgumentException) {
            return BackupOperationResult.Failure(BackupError.CorruptOrMalformedBackup("Invalid IV encoding"))
        }
        val ciphertext = try {
            decoder.decode(envelope.ciphertextBase64)
        } catch (_: IllegalArgumentException) {
            return BackupOperationResult.Failure(BackupError.CorruptOrMalformedBackup("Invalid ciphertext encoding"))
        }

        if (salt.size != SALT_BYTES || iv.size != IV_BYTES || ciphertext.isEmpty()) {
            return BackupOperationResult.Failure(
                BackupError.UnsupportedFormatOrAlgorithm("Unexpected salt/IV/ciphertext length"),
            )
        }
        val envElapsedNs = System.nanoTime() - envStartNs

        val kdf = deriveAesKeyBytesWithTimings(passphrase, salt, envelope.iterations, envelope.keyBits)
        val keyBytes = kdf.keyBytes

        val gcmStartNs = System.nanoTime()
        return try {
            val aadBytes = canonicalAadBytes(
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
            val keySpec = SecretKeySpec(keyBytes, "AES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(envelope.tagBits, iv))
            cipher.updateAAD(aadBytes)
            val plaintextBytes = cipher.doFinal(ciphertext)
            val plaintext = plaintextBytes.toString(Charsets.UTF_8)
            plaintextBytes.fill(0)
            val gcmElapsedNs = System.nanoTime() - gcmStartNs
            BackupOperationResult.Success(
                TimedCryptoOutput(
                    value = plaintext,
                    envelopeMs = PerfTrace.toMs(envElapsedNs),
                    pbkdf2Ms = kdf.totalMs,
                    hmacInitMs = kdf.hmacInitMs,
                    pbkdf2LoopMs = kdf.pbkdf2LoopMs,
                    aesGcmMs = PerfTrace.toMs(gcmElapsedNs),
                    threadName = Thread.currentThread().name,
                ),
            )
        } catch (_: AEADBadTagException) {
            BackupOperationResult.Failure(BackupError.WrongPassphraseOrTampered)
        } catch (ex: GeneralSecurityException) {
            BackupOperationResult.Failure(BackupError.UnsupportedFormatOrAlgorithm(ex.javaClass.simpleName))
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun validateEnvelopeHeader(envelope: DaymarkEncryptedEnvelope): BackupError? {
        if (envelope.format != FORMAT_ID) {
            return BackupError.UnsupportedFormatOrAlgorithm("Unknown format '${envelope.format}'")
        }
        if (envelope.schemaVersion !in 1..CURRENT_ENVELOPE_VERSION) {
            return BackupError.UnsupportedFormatOrAlgorithm("Envelope schemaVersion=${envelope.schemaVersion}")
        }
        if (envelope.kdf != KDF_ALGORITHM) {
            return BackupError.UnsupportedFormatOrAlgorithm("KDF '${envelope.kdf}'")
        }
        if (envelope.iterations < MIN_ALLOWED_ITERATIONS || envelope.iterations > MAX_ALLOWED_ITERATIONS) {
            return BackupError.UnsupportedFormatOrAlgorithm("KDF iterations=${envelope.iterations}")
        }
        if (envelope.keyBits != KEY_BITS) {
            return BackupError.UnsupportedFormatOrAlgorithm("keyBits=${envelope.keyBits}")
        }
        if (envelope.cipher != CIPHER_ALGORITHM) {
            return BackupError.UnsupportedFormatOrAlgorithm("cipher '${envelope.cipher}'")
        }
        if (envelope.tagBits != TAG_BITS) {
            return BackupError.UnsupportedFormatOrAlgorithm("tagBits=${envelope.tagBits}")
        }
        return null
    }

    private fun deriveAesKeyBytesWithTimings(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyBits: Int,
    ): DerivedKeyMetrics {
        val totalStartNs = System.nanoTime()
        val initStartNs = totalStartNs
        val passBuffer = Charsets.UTF_8.encode(CharBuffer.wrap(passphrase))
        val passBytes = ByteArray(passBuffer.remaining())
        passBuffer.get(passBytes)

        // Mac("HmacSHA256") binds to Conscrypt/BoringSSL native code on Android, yielding bit-for-bit
        // identical RFC 2898 PBKDF2-HMAC-SHA256 keys without BouncyCastle's pure-Java overhead.
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        val macLength = mac.macLength
        val keyByteLength = keyBits / 8
        val derivedKey = ByteArray(keyByteLength)
        val saltBlock = ByteArray(salt.size + 4)
        val u = ByteArray(macLength)
        val blockXor = ByteArray(macLength)
        System.arraycopy(salt, 0, saltBlock, 0, salt.size)

        var loopNsTotal = 0L
        var u1Ns = 0L
        return try {
            mac.init(SecretKeySpec(passBytes, HMAC_ALGORITHM))
            val initDoneNs = System.nanoTime()
            val blockCount = (keyByteLength + macLength - 1) / macLength
            var offset = 0
            for (blockIndex in 1..blockCount) {
                val u1StartNs = System.nanoTime()
                saltBlock[salt.size] = (blockIndex ushr 24).toByte()
                saltBlock[salt.size + 1] = (blockIndex ushr 16).toByte()
                saltBlock[salt.size + 2] = (blockIndex ushr 8).toByte()
                saltBlock[salt.size + 3] = blockIndex.toByte()

                mac.update(saltBlock, 0, saltBlock.size)
                mac.doFinal(u, 0)
                System.arraycopy(u, 0, blockXor, 0, macLength)
                val loopStartNs = System.nanoTime()
                u1Ns += (loopStartNs - u1StartNs)

                for (i in 2..iterations) {
                    mac.update(u, 0, macLength)
                    mac.doFinal(u, 0)
                    for (j in 0 until macLength) {
                        blockXor[j] = (blockXor[j].toInt() xor u[j].toInt()).toByte()
                    }
                }
                loopNsTotal += (System.nanoTime() - loopStartNs)

                val toCopy = minOf(macLength, keyByteLength - offset)
                System.arraycopy(blockXor, 0, derivedKey, offset, toCopy)
                offset += toCopy
            }
            val totalNs = System.nanoTime() - totalStartNs
            DerivedKeyMetrics(
                keyBytes = derivedKey,
                hmacInitMs = PerfTrace.toMs((initDoneNs - initStartNs) + u1Ns),
                pbkdf2LoopMs = PerfTrace.toMs(loopNsTotal),
                totalMs = PerfTrace.toMs(totalNs),
            )
        } finally {
            passBytes.fill(0)
            if (passBuffer.hasArray()) {
                passBuffer.array().fill(0)
            }
            saltBlock.fill(0)
            u.fill(0)
            blockXor.fill(0)
        }
    }

    companion object {
        const val FORMAT_ID = "DAYMARK_ENCRYPTED_BACKUP"
        const val CURRENT_ENVELOPE_VERSION = 1
        const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        const val DEFAULT_ITERATIONS = 600_000
        const val MIN_ALLOWED_ITERATIONS = 600_000
        const val MAX_ALLOWED_ITERATIONS = 5_000_000
        const val KEY_BITS = 256
        const val CIPHER_ALGORITHM = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val SALT_BYTES = 16
        const val IV_BYTES = 12
        const val MIN_CREATION_PASSPHRASE_LENGTH = 12

        fun canonicalAadBytes(
            format: String,
            schemaVersion: Int,
            kdf: String,
            iterations: Int,
            keyBits: Int,
            cipher: String,
            tagBits: Int,
            saltBase64: String,
            ivBase64: String,
        ): ByteArray = (
            "format=$format|schemaVersion=$schemaVersion|kdf=$kdf|iterations=$iterations|" +
                "keyBits=$keyBits|cipher=$cipher|tagBits=$tagBits|salt=$saltBase64|iv=$ivBase64"
            ).toByteArray(Charsets.UTF_8)
    }
}
