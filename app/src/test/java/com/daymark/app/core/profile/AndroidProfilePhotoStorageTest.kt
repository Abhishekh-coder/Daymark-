package com.daymark.app.core.profile

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.domain.profile.ProfilePhotoResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidProfilePhotoStorageTest {

    private lateinit var context: Context
    private lateinit var storage: AndroidProfilePhotoStorage

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, AndroidProfilePhotoStorage.STAGING_SUBDIR).deleteRecursively()
        File(context.filesDir, AndroidProfilePhotoStorage.PERMANENT_SUBDIR).deleteRecursively()
        storage = AndroidProfilePhotoStorage(
            context = context,
            dispatchers = AppDispatchers(
                io = Dispatchers.Unconfined,
                default = Dispatchers.Unconfined,
                main = Dispatchers.Unconfined,
            ),
        )
    }

    @Test
    fun `stagePickedPhoto writes to profile-staging and promote moves to files profile`() = runTest {
        val sourceFile = File(context.cacheDir, "picked_source.jpg")
        val bitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        sourceFile.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bitmap.recycle()

        val stagedResult = storage.stagePickedPhoto(Uri.fromFile(sourceFile).toString())
        assertTrue("Expected Success, got $stagedResult", stagedResult is ProfilePhotoResult.Success)
        val stagedUri = (stagedResult as ProfilePhotoResult.Success).uriString
        val stagedFile = File(Uri.parse(stagedUri).path!!)
        assertTrue(stagedFile.absolutePath.contains(AndroidProfilePhotoStorage.STAGING_SUBDIR))
        assertTrue(stagedFile.exists())

        val decodedStaged = storage.decodeAvatarBitmap(stagedUri)
        assertNotNull(decodedStaged)
        assertTrue(decodedStaged!!.width <= AndroidProfilePhotoStorage.MAX_AVATAR_DIMENSION_PX)
        assertTrue(decodedStaged.height <= AndroidProfilePhotoStorage.MAX_AVATAR_DIMENSION_PX)
        assertEquals(decodedStaged.width, decodedStaged.height)

        val promotedResult = storage.promoteStagedToPermanent(stagedUri)
        assertTrue(promotedResult is ProfilePhotoResult.Success)
        val permanentUri = (promotedResult as ProfilePhotoResult.Success).uriString
        val permanentFile = File(Uri.parse(permanentUri).path!!)
        assertTrue(permanentFile.absolutePath.contains(AndroidProfilePhotoStorage.PERMANENT_SUBDIR))
        assertTrue(permanentFile.exists())
        assertFalse("Staged file should be removed after promotion", stagedFile.exists())

        storage.deleteFileIfOwned(permanentUri)
        assertFalse(permanentFile.exists())
    }

    @Test
    fun `corrupted and empty files return Error and clearStagingDirectory removes abandoned files`() = runTest {
        val corruptFile = File(context.cacheDir, "corrupt.jpg").apply {
            writeText("not-an-image-at-all")
        }
        val corruptResult = storage.stagePickedPhoto(Uri.fromFile(corruptFile).toString())
        assertTrue(corruptResult is ProfilePhotoResult.Error)

        val emptyFile = File(context.cacheDir, "empty.jpg").apply {
            writeBytes(ByteArray(0))
        }
        val emptyResult = storage.stagePickedPhoto(Uri.fromFile(emptyFile).toString())
        assertTrue(emptyResult is ProfilePhotoResult.Error)

        val stagingDir = File(context.cacheDir, AndroidProfilePhotoStorage.STAGING_SUBDIR).apply { mkdirs() }
        val abandoned = File(stagingDir, "abandoned.jpg").apply { writeText("old") }
        assertTrue(abandoned.exists())

        storage.clearStagingDirectory()
        assertFalse(abandoned.exists())
        assertNull(storage.decodeAvatarBitmap(Uri.fromFile(abandoned).toString()))
    }
}
