package com.daymark.app.core.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.domain.profile.ProfilePhotoResult
import com.daymark.app.domain.profile.ProfilePhotoStorage
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.withContext

@Singleton
class AndroidProfilePhotoStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
) : ProfilePhotoStorage {

    override suspend fun stagePickedPhoto(sourceUriString: String): ProfilePhotoResult =
        withContext(dispatchers.io) {
            val parsedUri = runCatching { Uri.parse(sourceUriString) }.getOrNull()
                ?: return@withContext ProfilePhotoResult.Error("Selected image link is invalid.")

            val stagingDir = stagingDirectory()
            stagingDir.mkdirs()

            // Stage raw copy briefly so both bounds/EXIF reading and decode work reliably
            // across providers that only grant single-read streams.
            val rawTempFile = File(stagingDir, "raw_${UUID.randomUUID()}.tmp")
            val stagedJpegFile = File(stagingDir, "staged_${UUID.randomUUID()}.jpg")

            try {
                val inputStream = context.contentResolver.openInputStream(parsedUri)
                    ?: return@withContext ProfilePhotoResult.Error(
                        "Unable to open the selected photo. Please choose another image."
                    )

                inputStream.use { input ->
                    rawTempFile.outputStream().use { output ->
                        val copied = input.copyTo(output)
                        if (copied <= 0L) {
                            return@withContext ProfilePhotoResult.Error(
                                "The selected image file is empty."
                            )
                        }
                    }
                }

                if (!hasSupportedImageSignature(rawTempFile)) {
                    return@withContext ProfilePhotoResult.Error(
                        "This file is not a valid or supported image."
                    )
                }

                val orientation = readExifOrientation(rawTempFile)
                val decoded = decodeDownsampledBitmap(rawTempFile, MAX_AVATAR_DIMENSION_PX)
                    ?: return@withContext ProfilePhotoResult.Error(
                        "This file is not a valid or supported image."
                    )

                val oriented = applyExifOrientation(decoded, orientation)
                val finalBitmap = centerCropAndScale(oriented, MAX_AVATAR_DIMENSION_PX)

                try {
                    stagedJpegFile.outputStream().use { out ->
                        if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                            return@withContext ProfilePhotoResult.Error(
                                "Could not process the selected photo."
                            )
                        }
                        out.flush()
                    }
                } finally {
                    if (finalBitmap !== oriented && !finalBitmap.isRecycled) finalBitmap.recycle()
                    if (oriented !== decoded && !oriented.isRecycled) oriented.recycle()
                    if (!decoded.isRecycled) decoded.recycle()
                }

                ProfilePhotoResult.Success(Uri.fromFile(stagedJpegFile).toString())
            } catch (_: SecurityException) {
                stagedJpegFile.delete()
                ProfilePhotoResult.Error("Permission to read that photo was denied.")
            } catch (_: IOException) {
                stagedJpegFile.delete()
                ProfilePhotoResult.Error("Could not read the selected photo. Please try again.")
            } catch (_: OutOfMemoryError) {
                stagedJpegFile.delete()
                ProfilePhotoResult.Error("That image is too large to process.")
            } finally {
                rawTempFile.delete()
            }
        }

    override suspend fun promoteStagedToPermanent(stagedUriString: String): ProfilePhotoResult =
        withContext(dispatchers.io) {
            val stagedFile = resolveOwnedFile(stagedUriString, stagingDirectory())
                ?: return@withContext ProfilePhotoResult.Error(
                    "Staged profile photo is no longer available. Please select it again."
                )

            if (!stagedFile.exists() || !stagedFile.isFile || stagedFile.length() <= 0L) {
                return@withContext ProfilePhotoResult.Error(
                    "Staged profile photo is missing or empty."
                )
            }

            val profileDir = permanentDirectory()
            profileDir.mkdirs()
            val permanentFile = File(profileDir, "avatar_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")

            return@withContext try {
                stagedFile.copyTo(permanentFile, overwrite = true)
                stagedFile.delete()
                ProfilePhotoResult.Success(Uri.fromFile(permanentFile).toString())
            } catch (_: IOException) {
                permanentFile.delete()
                ProfilePhotoResult.Error("Could not save profile photo to app storage.")
            }
        }

    override suspend fun deleteFileIfOwned(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        withContext(dispatchers.io) {
            val ownedPermanent = resolveOwnedFile(uriString, permanentDirectory())
            val ownedStaged = resolveOwnedFile(uriString, stagingDirectory())
            runCatching { ownedPermanent?.delete() }
            runCatching { ownedStaged?.delete() }
        }
    }

    override suspend fun clearStagingDirectory() {
        withContext(dispatchers.io) {
            val dir = stagingDirectory()
            if (!dir.exists()) return@withContext
            dir.listFiles()?.forEach { child ->
                runCatching { child.deleteRecursively() }
            }
        }
    }

    override suspend fun decodeAvatarBitmap(uriString: String?): Bitmap? =
        withContext(dispatchers.io) {
            if (uriString.isNullOrBlank()) return@withContext null
            val ownedFile = resolveOwnedFile(uriString, permanentDirectory())
                ?: resolveOwnedFile(uriString, stagingDirectory())
            if (ownedFile != null) {
                if (!ownedFile.exists() || !ownedFile.isFile || ownedFile.length() <= 0L) {
                    return@withContext null
                }
                return@withContext runCatching {
                    decodeDownsampledBitmap(ownedFile, MAX_AVATAR_DIMENSION_PX)
                }.getOrNull()
            }

            // Graceful fallback for any legacy content:// URI if still readable
            val parsed = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            if (!parsed.scheme.equals("content", ignoreCase = true)) return@withContext null
            return@withContext runCatching {
                context.contentResolver.openInputStream(parsed)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        }

    private fun resolveOwnedFile(uriString: String, allowedParentDir: File): File? {
        val parsed = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("file", ignoreCase = true)) return null
        val path = parsed.path ?: return null
        val candidate = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        val parent = runCatching { allowedParentDir.canonicalFile }.getOrNull() ?: return null
        return candidate.takeIf { it.parentFile == parent }
    }

    private fun hasSupportedImageSignature(file: File): Boolean = runCatching {
        val header = ByteArray(12)
        val read = file.inputStream().use { it.read(header) }
        if (read < 4) return@runCatching false
        val isJpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        val isPng = read >= 8 &&
            header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte()
        val isGif = read >= 6 &&
            header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() && (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()
        val isWebp = read >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        val isBmp = header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()
        val isHeifOrAvif = read >= 12 &&
            header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
        isJpeg || isPng || isGif || isWebp || isBmp || isHeifOrAvif
    }.getOrDefault(false)

    private fun readExifOrientation(file: File): Int = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun decodeDownsampledBitmap(file: File, maxDimensionPx: Int): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, boundsOptions)
        val srcWidth = boundsOptions.outWidth
        val srcHeight = boundsOptions.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) return null

        val sampleSize = calculateInSampleSize(srcWidth, srcHeight, maxDimensionPx)
        val decodeOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDimensionPx: Int): Int {
        var inSampleSize = 1
        while ((width / inSampleSize) > maxDimensionPx * 2 ||
            (height / inSampleSize) > maxDimensionPx * 2
        ) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun centerCropAndScale(bitmap: Bitmap, targetSizePx: Int): Bitmap {
        val size = minOf(bitmap.width, bitmap.height)
        val xOffset = (bitmap.width - size) / 2
        val yOffset = (bitmap.height - size) / 2
        val cropped = if (bitmap.width != bitmap.height) {
            Bitmap.createBitmap(bitmap, xOffset, yOffset, size, size)
        } else {
            bitmap
        }
        if (cropped.width <= targetSizePx && cropped.height <= targetSizePx) {
            return cropped
        }
        val scaled = Bitmap.createScaledBitmap(cropped, targetSizePx, targetSizePx, true)
        if (cropped !== bitmap && cropped !== scaled && !cropped.isRecycled) {
            cropped.recycle()
        }
        return scaled
    }

    private fun stagingDirectory(): File = File(context.cacheDir, STAGING_SUBDIR)

    private fun permanentDirectory(): File = File(context.filesDir, PERMANENT_SUBDIR)

    companion object {
        const val STAGING_SUBDIR = "profile-staging"
        const val PERMANENT_SUBDIR = "profile"
        const val MAX_AVATAR_DIMENSION_PX = 512
        private const val JPEG_QUALITY = 88
    }
}
