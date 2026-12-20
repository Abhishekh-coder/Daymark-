package com.daymark.app.domain.profile

sealed interface ProfilePhotoResult {
    data class Success(val uriString: String) : ProfilePhotoResult
    data class Error(val message: String) : ProfilePhotoResult
}

interface ProfilePhotoStorage {
    suspend fun stagePickedPhoto(sourceUriString: String): ProfilePhotoResult
    suspend fun promoteStagedToPermanent(stagedUriString: String): ProfilePhotoResult
    suspend fun deleteFileIfOwned(uriString: String?)
    suspend fun clearStagingDirectory()
    suspend fun decodeAvatarBitmap(uriString: String?): Any?
}
