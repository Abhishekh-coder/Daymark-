package com.daymark.app.testutil

import com.daymark.app.domain.profile.ProfilePhotoResult
import com.daymark.app.domain.profile.ProfilePhotoStorage

class FakeProfilePhotoStorage : ProfilePhotoStorage {
    override suspend fun stagePickedPhoto(sourceUriString: String): ProfilePhotoResult =
        ProfilePhotoResult.Success(sourceUriString)

    override suspend fun promoteStagedToPermanent(stagedUriString: String): ProfilePhotoResult =
        ProfilePhotoResult.Success(stagedUriString)

    override suspend fun deleteFileIfOwned(uriString: String?) {}

    override suspend fun clearStagingDirectory() {}

    override suspend fun decodeAvatarBitmap(uriString: String?): Any? = null
}
