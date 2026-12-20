package com.daymark.app.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.daymark.app.domain.update.ApkInstallLaunchResult
import com.daymark.app.domain.update.ApkInstaller
import com.daymark.app.domain.update.ApkVerificationResult
import com.daymark.app.domain.update.UpdateFailureReason
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidApkInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
) : ApkInstaller {

    override fun canRequestPackageInstalls(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    override fun openUnknownAppSourcesSettings(): Boolean {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    override fun validateApkForUpdate(apkFile: File, expectedVersionCode: Int): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return ApkVerificationResult.Failed(
                reason = UpdateFailureReason.INVALID_APK_IDENTITY,
                message = "Downloaded APK file is missing or empty.",
            )
        }

        val pm = context.packageManager
        val archiveInfo = readPackageArchiveInfo(pm, apkFile.absolutePath)
            ?: return ApkVerificationResult.Failed(
                reason = UpdateFailureReason.INVALID_APK_IDENTITY,
                message = "Downloaded file is not a valid Android APK.",
            )

        if (archiveInfo.packageName != context.packageName) {
            return ApkVerificationResult.Failed(
                reason = UpdateFailureReason.INVALID_APK_IDENTITY,
                message = "Downloaded APK package ID does not match Daymark.",
            )
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode.toInt()
        } else {
            archiveInfo.versionCode
        }
        if (archiveVersionCode != expectedVersionCode) {
            return ApkVerificationResult.Failed(
                reason = UpdateFailureReason.INVALID_APK_IDENTITY,
                message = "Downloaded APK version code ($archiveVersionCode) does not match release metadata ($expectedVersionCode).",
            )
        }

        val installedCerts = extractSignerDigests(readInstalledPackageInfo(pm))
        val archiveCerts = extractSignerDigests(archiveInfo)
        if (installedCerts.isNotEmpty() && archiveCerts.isNotEmpty()) {
            val sharesSigner = installedCerts.any { it in archiveCerts }
            if (!sharesSigner) {
                return ApkVerificationResult.Failed(
                    reason = UpdateFailureReason.SIGNATURE_MISMATCH,
                    message = "This update is signed with a different certificate than your installed Daymark app. Back up your data before switching builds.",
                )
            }
        }

        return ApkVerificationResult.Valid(apkFile = apkFile, sha256Hex = "")
    }

    override fun launchInstaller(apkFile: File): ApkInstallLaunchResult {
        if (!canRequestPackageInstalls()) {
            return ApkInstallLaunchResult.PermissionRequired
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ApkInstallLaunchResult.Launched
        }.getOrElse { error ->
            ApkInstallLaunchResult.Failed(
                reason = UpdateFailureReason.INSTALLER_ERROR,
                message = error.message ?: "Could not open Android Package Installer.",
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun readPackageArchiveInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return pm.getPackageArchiveInfo(path, flags)
    }

    @Suppress("DEPRECATION")
    private fun readInstalledPackageInfo(pm: PackageManager): PackageInfo? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        pm.getPackageInfo(context.packageName, flags)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun extractSignerDigests(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures
        } ?: return emptySet()

        return signatures.mapTo(mutableSetOf()) { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
