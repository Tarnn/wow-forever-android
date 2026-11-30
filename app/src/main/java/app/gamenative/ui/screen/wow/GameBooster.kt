package app.gamenative.ui.screen.wow

import android.content.Context
import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.gamenative.GameCategory
import app.gamenative.ui.theme.WowGold
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.AppUpdater
import app.gamenative.utils.SelfInstaller
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Lets a sideloaded copy of the app become its own installer of record without waiting for an update, so it can
 * mark itself a game for Samsung's Game Booster ([GameCategory]). It reinstalls the APK that is already installed,
 * through the same session install as updates: same version and signature, so the app's data and saved login stay.
 */
internal object GameBoosterSetup {
    /**
     * True on a Samsung phone while the app isn't its own installer yet. A split install (from a store or an app
     * bundle) can't be reinstalled from its base APK alone, so it isn't offered there.
     */
    fun isOffered(context: Context): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) &&
            context.applicationInfo.splitSourceDirs.isNullOrEmpty() &&
            !GameCategory.isOwnInstaller(context)

    /** Hands the installed APK to a session install. [onResult] runs on a background thread. */
    suspend fun reinstall(context: Context, onResult: (SelfInstaller.Result) -> Unit) {
        val apk = File(context.applicationInfo.sourceDir)
        val sha256 = withContext(Dispatchers.IO) { sha256(apk) }
        SelfInstaller.installAsync(context, apk, sha256, fallBackToSystemInstaller = false, onResult = onResult)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** The launcher's "Enable Game Booster" button and its confirmation. Shows nothing where [GameBoosterSetup] doesn't apply. */
@Composable
internal fun GameBoosterButton(enabled: Boolean) {
    val context = LocalContext.current
    val offered = remember { GameBoosterSetup.isOffered(context) }
    if (!offered) return
    val scope = rememberCoroutineScope()
    var confirming by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }

    LinkButton("Enable Game Booster", Icons.Default.SportsEsports, enabled = enabled && !working) { confirming = true }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Enable Game Booster", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = WowGold) },
            text = {
                Text(
                    "One UI shows its Game Booster panel only for apps it knows are games, and only the app that " +
                        "installed WoW Forever can tell it so. A sideloaded copy was installed by Android's package " +
                        "installer, so the app reinstalls itself once to take that role.\n\n" +
                        "It's the same version, signed with the same key: your game files, settings and saved login " +
                        "stay. Android asks you to confirm, then closes the app; open it again afterwards.",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        if (!AppUpdater.canInstall(context)) {
                            SnackbarManager.show("Allow WoW Forever to install apps, then tap Enable Game Booster again.")
                            AppUpdater.openInstallPermissionSettings(context)
                            return@TextButton
                        }
                        working = true
                        scope.launch {
                            try {
                                GameBoosterSetup.reinstall(context) { result ->
                                    working = false
                                    when (result) {
                                        SelfInstaller.Result.COMMITTED -> Unit
                                        SelfInstaller.Result.FAILED ->
                                            SnackbarManager.show("Android didn't start the reinstall. Updating the app in-app also enables Game Booster.")
                                        SelfInstaller.Result.REFUSED ->
                                            SnackbarManager.show("The installed app couldn't be read reliably, so it wasn't reinstalled.")
                                        SelfInstaller.Result.BUSY ->
                                            SnackbarManager.show("An app update is still being installed. Try again when it has finished.")
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.w(e, "Couldn't prepare the Game Booster reinstall")
                                working = false
                                SnackbarManager.show("Couldn't read the installed app: ${e.message}")
                            }
                        }
                    },
                ) { Text("Reinstall") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}
