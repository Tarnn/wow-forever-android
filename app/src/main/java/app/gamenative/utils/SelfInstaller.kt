package app.gamenative.utils

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.gamenative.GameCategory
import app.gamenative.ui.util.SnackbarManager
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import timber.log.Timber

/**
 * Installs an update of this app through a PackageInstaller session instead of handing the file to Android's package
 * installer with ACTION_VIEW. A session makes this app its own installer of record, and only the installer of record
 * may mark the app as a game for Samsung's Game Booster ([GameCategory]). Android still asks the player to confirm.
 *
 * Ported from bryfur's jaredgei/wow-forever-android#114, with the ACTION_VIEW fallback the maintainer asked for there:
 * if the session can't be created, written or committed, or Android reports a generic failure, [AppUpdater] hands
 * the same file to the system installer as before.
 */
internal object SelfInstaller {
    enum class Result {
        /** The session was committed; [InstallResultReceiver] gets its outcome. */
        COMMITTED,

        /** The session couldn't be used. Installing the file another way is safe. */
        FAILED,

        /** The file's bytes no longer match the SHA-256 it was verified with. It mustn't be installed at all. */
        REFUSED,

        /** Another install is still being handed to Android; this one wasn't started. */
        BUSY,
    }

    private const val EXTRA_APK_PATH = "app.wowforever.extra.UPDATE_APK_PATH"
    private val writing = AtomicBoolean(false)

    /**
     * Copies [apk] into a session on a background thread, since an update is ~150 MB and the caller is the UI, and
     * commits it only if the bytes written hash to [expectedSha256]. [onResult] runs on that thread, or on the
     * caller's for [Result.BUSY].
     *
     * With [fallBackToSystemInstaller] false, a session that fails after commit isn't handed to Android's package
     * installer: reinstalling the installed APK only helps Game Booster if this app is the installer.
     */
    fun installAsync(
        context: Context,
        apk: File,
        expectedSha256: String,
        fallBackToSystemInstaller: Boolean = true,
        onResult: (Result) -> Unit,
    ) {
        if (!writing.compareAndSet(false, true)) {
            Timber.i("An update is already being handed to the installer")
            onResult(Result.BUSY)
            return
        }
        val appContext = context.applicationContext
        thread(name = "SelfInstaller") {
            val result = try {
                install(appContext, apk, expectedSha256, fallBackToSystemInstaller)
            } finally {
                writing.set(false)
            }
            onResult(result)
        }
    }

    private fun install(context: Context, apk: File, expectedSha256: String, fallBack: Boolean): Result {
        val installer = context.packageManager.packageInstaller
        val sessionId = try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
            }
            installer.createSession(params)
        } catch (e: Exception) {
            Timber.w(e, "Couldn't create an install session")
            return Result.FAILED
        }
        try {
            installer.openSession(sessionId).use { session ->
                val written = writeHashing(session, apk)
                if (written != expectedSha256) {
                    Timber.e("The update changed after it was verified (%s, expected %s); not installing it", written, expectedSha256)
                    session.abandon()
                    return Result.REFUSED
                }
                session.commit(statusReceiver(context, sessionId, apk.takeIf { fallBack }).intentSender)
            }
            return Result.COMMITTED
        } catch (e: Exception) {
            Timber.w(e, "Couldn't commit the install session")
            runCatching { installer.abandonSession(sessionId) }
            return Result.FAILED
        }
    }

    /** Writes [apk] into the session and returns the SHA-256 (lowercase hex) of exactly the bytes written. */
    private fun writeHashing(session: PackageInstaller.Session, apk: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        session.openWrite("base.apk", 0, apk.length()).use { out ->
            apk.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
            }
            session.fsync(out)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** [fallBackApk] is the file to hand to the system installer if the session fails, or null for none. */
    private fun statusReceiver(context: Context, sessionId: Int, fallBackApk: File?): PendingIntent {
        val intent = Intent(context, InstallResultReceiver::class.java)
            .setPackage(context.packageName)
        if (fallBackApk != null) intent.putExtra(EXTRA_APK_PATH, fallBackApk.path)
        // Mutable, since the installer adds the status and the confirmation intent to it; explicit, as Android 14+
        // requires of a mutable PendingIntent.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, sessionId, intent, flags)
    }

    internal fun apkPath(intent: Intent): String? = intent.getStringExtra(EXTRA_APK_PATH)
}

/**
 * Receives a [SelfInstaller] session's status: shows Android's confirmation when the install needs the player, and
 * falls back to the system installer when the session failed in a way that one might not.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                val shown = confirm != null && runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Timber.w(it, "Couldn't show the install confirmation") }.isSuccess
                if (!shown) fallBack(context, intent)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // Usually unseen: Android stops this process to replace the app. PackageReplacedReceiver covers that.
                Timber.i("Update installed")
                GameCategory.claim(context)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> Timber.i("Update install cancelled")
            // Some ROMs block or fail session installs from apps that aren't a store; the system installer may not.
            PackageInstaller.STATUS_FAILURE, PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                Timber.w("Update install failed (%d): %s; trying the system installer", status, message)
                fallBack(context, intent)
            }
            // Incompatible, conflicting, invalid or out of storage: the system installer would fail the same way.
            else -> Timber.w("Update install failed (%d): %s", status, message)
        }
    }

    private fun fallBack(context: Context, intent: Intent) {
        val path = SelfInstaller.apkPath(intent)
        if (path == null) {
            // A Game Booster reinstall: the system installer wouldn't make this app the installer, so it's no help.
            SnackbarManager.show("Android didn't reinstall the app, so Game Booster still can't see it.")
            return
        }
        AppUpdater.installWithSystemInstaller(context, File(path))
    }
}

/**
 * Runs after this app is updated or reinstalled. Marking the app a game in Application.onCreate already covers the
 * next launch; this marks it as soon as the update lands, so Game Booster knows before the player opens it again.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) GameCategory.claim(context)
    }
}
