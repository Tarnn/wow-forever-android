package app.gamenative

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import timber.log.Timber

/**
 * Samsung's game manager decides whether Game Booster's in-game panel appears, and it ignores the manifest's
 * android:appCategory. It reads the package manager's category override instead, which the Play Store sets for the games
 * it installs; adding the app to Gaming Hub's library doesn't set it. Android lets only an app's installer of record set
 * the override, and a sideloaded app's installer is Android's package installer, so the app can mark itself a game
 * only once it has installed itself: through its own updater's session install ([app.gamenative.utils.SelfInstaller]).
 *
 * From bryfur's jaredgei/wow-forever-android#114.
 */
object GameCategory {
    /** Sets the category override to game. Does nothing unless this app is its own installer of record. */
    fun claim(context: Context) {
        if (!isOwnInstaller(context)) return
        runCatching {
            context.packageManager.setApplicationCategoryHint(context.packageName, ApplicationInfo.CATEGORY_GAME)
        }.onFailure { Timber.w(it, "Couldn't mark the app as a game") }
    }

    /** True once this app installed itself, so Android lets it set the category override. */
    internal fun isOwnInstaller(context: Context): Boolean = runCatching {
        val pm = context.packageManager
        val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(context.packageName)
        }
        installer == context.packageName
    }.getOrDefault(false)
}
