package com.daymark.app.data.backup

import android.content.Context
import android.net.Uri
import com.daymark.app.core.common.AppDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

interface SafDocumentStorage {
    suspend fun readUtf8Text(uri: Uri): Result<String>
    suspend fun writeUtf8Text(uri: Uri, content: String): Result<Unit>
}

@Singleton
class AndroidSafDocumentStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
) : SafDocumentStorage {

    override suspend fun readUtf8Text(uri: Uri): Result<String> = withContext(dispatchers.io) {
        runCatching {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open backup file for reading.")
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readText()
            }
        }
    }

    override suspend fun writeUtf8Text(uri: Uri, content: String): Result<Unit> = withContext(dispatchers.io) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri)
                ?: throw IOException("Unable to open destination file for writing.")
            stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(content)
                writer.flush()
            }
        }
    }
}
