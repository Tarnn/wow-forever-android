package app.gamenative.ui.screen.wow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import app.gamenative.ui.screen.wow.WowClientDownloader.FLAVOR_DIR
import app.gamenative.ui.theme.WowBronze
import app.gamenative.ui.theme.WowError
import app.gamenative.ui.theme.WowGold
import app.gamenative.ui.theme.WowSubtle
import app.gamenative.ui.util.SnackbarManager
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Installs or updates the [RecommendedAddon]s into [addonsDir] in one tap each. [enabled] is false while the game
 * folder can't be written (no storage access, or a launch or update running).
 */
@Composable
internal fun RecommendedAddonsDialog(
    addonsDir: File,
    enabled: Boolean,
    onStorageDenied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest = remember { mutableStateMapOf<RecommendedAddon, AddonRelease?>() }
    var checking by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf<RecommendedAddon?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    // Bumped after an install, to re-read which add-ons are installed.
    var installedVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        RecommendedAddon.entries
            .map { addon -> async { addon to RecommendedAddons.latest(addon) } }
            .awaitAll()
            .forEach { (addon, release) -> latest[addon] = release }
        checking = false
    }

    fun install(addon: RecommendedAddon, release: AddonRelease) {
        installing = addon
        progress = 0f
        error = null
        scope.launch {
            try {
                val names = RecommendedAddons.install(context, addon, release, addonsDir) { progress = it }
                SnackbarManager.show("Installed ${names.joinToString()}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Installing ${addon.title} failed")
                if (e.isPermissionDenied()) onStorageDenied()
                error = "${addon.title} wasn't installed: ${e.message}"
            } finally {
                installing = null
                installedVersion++
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (installing == null) onDismiss() },
        properties = DialogProperties(dismissOnClickOutside = installing == null, dismissOnBackPress = installing == null),
        title = { Text("Recommended add-ons", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = WowGold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Each is downloaded from its official GitHub release, checked against the SHA-256 GitHub publishes " +
                        "for it, and installed into $FLAVOR_DIR/Interface/AddOns. They don't update by themselves: come back " +
                        "here for updates.",
                    fontSize = 12.sp,
                    color = WowSubtle,
                    lineHeight = 16.sp,
                )
                RecommendedAddon.entries.forEach { addon ->
                    HorizontalDivider(color = Color(0xFF1E2D44))
                    val installedTag = remember(installedVersion) { RecommendedAddons.installedTag(context, addon, addonsDir) }
                    val release = latest[addon]
                    Text(addon.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFFF0E6D2))
                    Text(addon.description, fontSize = 12.sp, color = Color(0xFFCBD5E1), lineHeight = 16.sp)
                    Text(
                        text = addonStatus(installedTag, release, checking),
                        fontSize = 12.sp,
                        color = WowSubtle,
                    )
                    if (installing == addon) {
                        if (progress < 1f) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = WowGold)
                        } else {
                            Text("Unpacking...", fontSize = 12.sp, color = WowSubtle)
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = WowGold)
                        }
                    } else if (release != null) {
                        Button(
                            onClick = { install(addon, release) },
                            enabled = enabled && installing == null,
                            colors = ButtonDefaults.buttonColors(containerColor = WowBronze, contentColor = Color.White),
                        ) {
                            Text(
                                when {
                                    installedTag == null -> "Install (${megabytes(release.sizeBytes)})"
                                    installedTag != release.tag -> "Update to ${release.tag}"
                                    else -> "Reinstall"
                                },
                            )
                        }
                    }
                }
                error?.let {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(it, fontSize = 12.sp, color = WowError)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = installing == null) { Text("Close") }
        },
    )
}

internal fun addonStatus(installedTag: String?, release: AddonRelease?, checking: Boolean): String {
    val installed = when (installedTag) {
        null -> "Not installed"
        "installed" -> "Installed (version unknown)"
        else -> "Installed: $installedTag"
    }
    val latest = when {
        release != null -> if (installedTag == release.tag) "up to date" else "latest ${release.tag}"
        checking -> "checking for the latest release..."
        else -> "couldn't reach GitHub or verify the latest release"
    }
    return "$installed · $latest"
}

private fun megabytes(bytes: Long): String = if (bytes > 0) "${(bytes + 999_999) / 1_000_000} MB" else "download"
