package com.daymark.app.data.update

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class HttpResponseData(
    val code: Int,
    val body: String,
    val headers: Map<String?, List<String>> = emptyMap(),
)

interface UpdateHttpClient {
    suspend fun getString(url: String): HttpResponseData
    suspend fun downloadToFile(
        url: String,
        destination: File,
        expectedTotalBytes: Long?,
        onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
    ): String // Returns lowercase SHA-256 hex digest of downloaded bytes
}

@Singleton
class GitHubUpdateApiClient @Inject constructor() : UpdateHttpClient {

    override suspend fun getString(url: String): HttpResponseData {
        val connection = openValidatedConnection(url)
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return HttpResponseData(
                code = code,
                body = body,
                headers = connection.headerFields.orEmpty(),
            )
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun downloadToFile(
        url: String,
        destination: File,
        expectedTotalBytes: Long?,
        onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
    ): String {
        val connection = openValidatedConnection(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Unexpected HTTP status $code while downloading update")
            }
            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: expectedTotalBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var totalRead = 0L
            val buffer = ByteArray(16 * 1024)
            destination.parentFile?.mkdirs()

            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        totalRead += read
                        onProgress(totalRead, totalBytes)
                    }
                    output.flush()
                }
            }
            return digest.digest().joinToString(separator = "") { "%02x".format(it) }
        } catch (e: CancellationException) {
            destination.delete()
            throw e
        } catch (e: Exception) {
            destination.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    private fun openValidatedConnection(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            val parsed = URL(currentUrl)
            validateUrl(parsed)
            val conn = (parsed.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect response missing Location header")
                }
                val resolved = URL(parsed, location)
                validateUrl(resolved)
                currentUrl = resolved.toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects while contacting GitHub")
    }

    internal fun validateUrl(url: URL) {
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw SecurityException("Only HTTPS URLs are permitted for updates")
        }
        val host = url.host.lowercase()
        if (host !in ALLOWED_HOSTS) {
            throw SecurityException("Disallowed update host: $host")
        }
    }

    companion object {
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/Abhishekh-coder/Daymark-/releases/latest"
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_REDIRECTS = 5
        private const val USER_AGENT = "Daymark-Android-Updater"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val ALLOWED_HOSTS = setOf(
            "api.github.com",
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )
    }
}
