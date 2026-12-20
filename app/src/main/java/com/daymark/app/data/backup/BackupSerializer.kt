package com.daymark.app.data.backup

import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupOperationResult
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupSerializer @Inject constructor() {

    private val payloadJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun serializeWithChecksum(payloadWithoutChecksum: DaymarkBackupPayload): String {
        val canonicalBase = payloadWithoutChecksum.copy(checksumSha256 = "")
        val digest = computeSha256Hex(payloadJson.encodeToString(canonicalBase))
        val signedPayload = canonicalBase.copy(checksumSha256 = digest)
        return payloadJson.encodeToString(signedPayload)
    }

    fun deserializeAndVerifyChecksum(rawPayloadJson: String): BackupOperationResult<DaymarkBackupPayload> {
        val parsed = try {
            payloadJson.decodeFromString(DaymarkBackupPayload.serializer(), rawPayloadJson)
        } catch (ex: SerializationException) {
            return BackupOperationResult.Failure(
                BackupError.CorruptOrMalformedBackup("Invalid backup payload JSON: ${ex.message}"),
            )
        } catch (ex: IllegalArgumentException) {
            return BackupOperationResult.Failure(
                BackupError.CorruptOrMalformedBackup("Malformed backup data"),
            )
        }

        if (parsed.checksumSha256.isBlank()) {
            return BackupOperationResult.Failure(BackupError.ChecksumMismatch)
        }
        val expectedHash = computeSha256Hex(
            payloadJson.encodeToString(parsed.copy(checksumSha256 = "")),
        )
        if (!parsed.checksumSha256.equals(expectedHash, ignoreCase = true)) {
            return BackupOperationResult.Failure(BackupError.ChecksumMismatch)
        }
        return BackupOperationResult.Success(parsed)
    }

    private fun computeSha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(chars)
    }

    private companion object {
        private const val HEX_CHARS = "0123456789abcdef"
    }
}
