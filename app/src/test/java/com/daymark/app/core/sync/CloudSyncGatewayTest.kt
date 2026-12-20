package com.daymark.app.core.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudSyncGatewayTest {

    @Test
    fun `NoOpCloudSyncGateway remains disabled in offline V1`() = runTest {
        val gateway = NoOpCloudSyncGateway()
        assertEquals(SyncResult.Disabled, gateway.syncIfEnabled())
    }
}
