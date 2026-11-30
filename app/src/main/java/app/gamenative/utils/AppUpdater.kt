package app.gamenative.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.gamenative.BuildConfig
import app.gamenative.ui.util.SnackbarManager
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber

/**
 * Offers the latest GitHub release of [BuildConfig.UPDATE_REPO]. A downloaded APK is installed only if it's this app,
 * signed with the same key as the installed copy, and matches the SHA-256 GitHub lists for it, so a release from
 * another fork or a swapped file is refused before Android's installer is even shown.
 */
object AppUpdater {
    private val RELEASES_URL = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"

    data class Release(
        val version: String,
        val name: String,
        val notes: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        /** The asset's SHA-256 (lowercase hex) from GitHub's "digest" field. Required: a release without one isn't offered. */
        val sha256: String,
    )

    fun isNewer(latest: String, current: String = BuildConfig.VERSION_NAME): Boolean {
        val parse = { v: String ->
            v.trimStart('v', 'V')
                .split('-', '_', '+')[0]
                .split('.')
                .mapNotNull { it.toIntOrNull() }
        }
        val l = parse(latest)
        val c = parse(current)
        for (i in 0 until maxOf(l.size, c.size)) {
            val lv = l.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (lv > cv) return true
            if (lv < cv) return false
        }
        // Same numbers: a final release is newer than its own pre-release (2.5.0 after 2.5.0-rc1).
        return isPrerelease(current) && !isPrerelease(latest)
    }

    private fun isPrerelease(version: String) = version.trimStart('v', 'V').any { it == '-' || it == '_' || it == '+' }

    fun parseRelease(jsonString: String, currentVersion: String = BuildConfig.VERSION_NAME): Release? = runCatching {
        val json = JSONObject(jsonString)
        val tag = json.optString("tag_name")
        if (!isNewer(tag, currentVersion)) return null

        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                // GitHub publishes a SHA-256 digest for every release asset; without one the download can't be checked.
                val sha256 = asset.optString("digest").takeIf { it.startsWith("sha256:", ignoreCase = true) }
                    ?.substringAfter(':')?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: continue
                return Release(
                    version = tag.trimStart('v', 'V'),
                    name = json.optString("name", tag),
                    notes = json.optString("body"),
                    downloadUrl = url,
                    sizeBytes = asset.optLong("size", 0L),
                    sha256 = sha256,
                )
            }
        }
        null
    }.getOrNull()

    suspend fun check(currentVersion: String = BuildConfig.VERSION_NAME): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(RELEASES_URL)
                .header("User-Agent", "WoW-Forever-Android")
                .header("Accept", "application/vnd.github+json")
                .build()
            // The launcher waits for this before auto-launching, so a dead or captive network mustn't hold the boot.
            Net.quickHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                parseRelease(body, currentVersion)
            }
        }.getOrElse {
            Timber.w(it, "AppUpdater check failed")
            null
        }
    }

    suspend fun download(
        context: Context,
        release: Release,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val dest = File(dir, "WoW-Forever-${release.version}.apk")
        if (dest.exists() && dest.length() == release.sizeBytes && release.sizeBytes > 0 && isTrusted(context, release, dest)) {
            onProgress(1f)
            return@withContext dest
        }
        Net.fetchFile(release.downloadUrl, dest, onProgress, release.sha256)
        if (!isTrusted(context, release, dest)) {
            dest.delete()
            throw IOException("The downloaded update failed verification (its checksum or signing key doesn't match), so it wasn't installed")
        }
        dest
    }

    /** SHA-256 of each APK [download] verified in this process, by path. [install] installs only these. */
    private val verifiedApks = ConcurrentHashMap<String, String>()

    private fun isTrusted(context: Context, release: Release, apk: File): Boolean {
        verifiedApks.remove(apk.absolutePath)
        if (Net.sha256(apk) != release.sha256) {
            Timber.w("Update ${release.version} doesn't match its published SHA-256")
            return false
        }
        if (!isSignedLikeInstalled(context, apk)) return false
        verifiedApks[apk.absolutePath] = release.sha256
        return true
    }

    /**
     * Whether [apk] is this app signed with the installed copy's key (or a later key the installed one rotated to).
     * Android would refuse anything else as an update anyway, but only after showing its installer.
     */
    fun isSignedLikeInstalled(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        // Android 10 only collects an archive's certificates when GET_SIGNATURES is also asked for.
        @Suppress("DEPRECATION")
        val archiveFlags = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNING_CERTIFICATES
        }
        val archive = pm.getPackageArchiveInfo(apk.path, archiveFlags) ?: return false
        if (archive.packageName != context.packageName) return false
        val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val installedSigners = currentSigners(installed) ?: return false
        val archiveInfo = archive.signingInfo ?: return false
        if (archiveInfo.hasMultipleSigners()) {
            return currentSigners(archive) == installedSigners
        }
        // One signer, possibly rotated: the installed signer must be in the update's signing history.
        val history = archiveInfo.signingCertificateHistory?.map { digest(it.toByteArray()) }?.toSet() ?: return false
        installedSigners.all { it in history }
    }.getOrElse {
        Timber.w(it, "Couldn't check the update's signature")
        false
    }

    private fun currentSigners(info: PackageInfo): Set<String>? =
        info.signingInfo?.apkContentsSigners?.map { digest(it.toByteArray()) }?.toSet()?.takeIf { it.isNotEmpty() }

    private fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun canInstall(context: Context): Boolean = runCatching {
        context.packageManager.canRequestPackageInstalls()
    }.getOrElse {
        Timber.w(it, "canRequestPackageInstalls check failed")
        false
    }

    fun openInstallPermissionSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }
    }

    /**
     * Installs an APK that [download] returned, which has already been verified; any other file is refused.
     *
     * It goes through a PackageInstaller session ([SelfInstaller]), which makes this app its own installer of record so
     * it can mark itself a game for Samsung's Game Booster ([app.gamenative.GameCategory]). The session is committed only
     * if the bytes copied into it still hash to the verified SHA-256. If the session can't be used, the same file goes to
     * Android's package installer, as it did before.
     */
    fun install(context: Context, apkFile: File) {
        if (!canInstall(context)) {
            openInstallPermissionSettings(context)
            return
        }
        val sha256 = verifiedApks[apkFile.absolutePath]
        if (sha256 == null) {
            Timber.w("Not installing %s: it isn't an update this app downloaded and verified", apkFile)
            return
        }
        val appContext = context.applicationContext
        SelfInstaller.installAsync(appContext, apkFile, sha256) { result ->
            when (result) {
                SelfInstaller.Result.FAILED -> installWithSystemInstaller(appContext, apkFile)
                SelfInstaller.Result.REFUSED ->
                    SnackbarManager.show("The update file changed after it was checked, so it wasn't installed. Download it again.")
                SelfInstaller.Result.COMMITTED, SelfInstaller.Result.BUSY -> Unit
            }
        }
    }

    /** Opens a verified APK in Android's package installer: the install path before session installs, now their fallback. */
    internal fun installWithSystemInstaller(context: Context, apkFile: File) {
        if (verifiedApks[apkFile.absolutePath] == null) {
            Timber.w("Not installing %s: it isn't an update this app downloaded and verified", apkFile)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure { Timber.w(it, "Couldn't open the system installer") }
    }
}
