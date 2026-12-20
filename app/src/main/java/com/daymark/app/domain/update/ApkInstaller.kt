package com.daymark.app.domain.update

import java.io.File

interface ApkInstaller {
    fun canRequestPackageInstalls(): Boolean
    fun openUnknownAppSourcesSettings(): Boolean
    fun validateApkForUpdate(apkFile: File, expectedVersionCode: Int): ApkVerificationResult
    fun launchInstaller(apkFile: File): ApkInstallLaunchResult
}
