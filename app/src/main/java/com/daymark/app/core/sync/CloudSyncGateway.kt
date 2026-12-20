package com.daymark.app.core.sync

sealed interface SyncResult {
    data object Disabled : SyncResult
    data object NotImplemented : SyncResult
}

/**
 * Optional future boundary for cloud backup/sync.
 * Remains strictly disabled and NoOp in V1 so core functionality is 100% offline.
 */
interface CloudSyncGateway {
    suspend fun syncIfEnabled(): SyncResult
}

class NoOpCloudSyncGateway : CloudSyncGateway {
    override suspend fun syncIfEnabled(): SyncResult = SyncResult.Disabled
}
