package id.kharui.musemulti.data.ops

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

/** Verifikasi APK hasil unduhan dan pembuka installer Android. */
object UpdateInstaller {

    fun updateFile(context: Context): File =
        File(File(context.cacheDir, "updates"), "KharuiMuse.apk")

    fun canRequestInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    /** Null bila APK aman dibuka di installer; selain itu pesan error. */
    fun verifyArchive(context: Context, apk: File, metadata: UpdateMetadata): String? {
        if (!apk.isFile || apk.length() != metadata.apkSize) {
            return "File APK update tidak lengkap."
        }
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: return "File APK update tidak dapat dibaca Android."
        val installed = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull()
            ?: return "Info aplikasi terpasang tidak dapat dibaca."
        val installedVersion = if (Build.VERSION.SDK_INT >= 28) {
            installed.longVersionCode
        } else {
            @Suppress("DEPRECATION") installed.versionCode.toLong()
        }
        val archiveVersion = if (Build.VERSION.SDK_INT >= 28) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION") archive.versionCode.toLong()
        }
        if (archiveVersion != metadata.versionCode.toLong()) {
            return "VersionCode APK tidak cocok dengan metadata update."
        }
        return UpdatePolicy.archiveDecision(
            expectedPackage = context.packageName,
            installedVersionCode = installedVersion.toInt(),
            archivePackage = archive.packageName,
            archiveVersionCode = archiveVersion,
            installedSigners = signerDigests(installed),
            archiveSigners = signerDigests(archive),
        )
    }

    fun installerIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = info.signingInfo?.apkContentsSigners ?: return emptySet()
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256")
                .digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
