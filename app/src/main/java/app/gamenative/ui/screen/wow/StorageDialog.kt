package app.gamenative.ui.screen.wow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import app.gamenative.ui.screen.wow.WowClientDownloader.FLAVOR_DIR
import app.gamenative.ui.theme.WowError
import app.gamenative.ui.theme.WowGold
import app.gamenative.ui.theme.WowSubtle
import app.gamenative.ui.util.SnackbarManager
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * How much room the game takes and has left in [gameRoot], with buttons to clear the folders WoW refills by itself
 * and the screenshot quality. [enabled] is false while the game folder can't be written.
 */
@Composable
internal fun StorageDialog(
    gameRoot: File,
    enabled: Boolean,
    onStorageDenied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flavorDir = File(gameRoot, FLAVOR_DIR)
    // Null while still counting.
    var dataBytes by remember { mutableStateOf<Long?>(null) }
    var freeBytes by remember { mutableStateOf<Long?>(null) }
    val folderBytes = remember { mutableStateMapOf<String, Long>() }
    var screenshotBytes by remember { mutableStateOf<Long?>(null) }
    var quality by remember { mutableStateOf<ScreenshotQuality?>(null) }
    var confirmClear by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Bumped after clearing a folder, to count the sizes again.
    var sizesVersion by remember { mutableIntStateOf(0) }

    // Data/ grows to about 50 GB in thousands of files. It's counted off the main thread, and the count stops as soon as
    // the dialog closes, since leaving composition cancels this effect.
    LaunchedEffect(Unit) {
        dataBytes = try {
            withContext(Dispatchers.IO) { GameStorage.folderSize(File(gameRoot, "Data")) { ensureActive() } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Couldn't measure Data/")
            -1L
        }
    }

    LaunchedEffect(Unit) {
        quality = withContext(Dispatchers.IO) { ScreenshotQuality.current(context, gameRoot) }
    }

    LaunchedEffect(sizesVersion) {
        freeBytes = withContext(Dispatchers.IO) { GamePath.freeSpaceBytes(gameRoot.path) }
        GameStorage.CLEARABLE.forEach { name ->
            folderBytes[name] = withContext(Dispatchers.IO) { GameStorage.folderSize(File(flavorDir, name)) { ensureActive() } }
        }
        screenshotBytes = withContext(Dispatchers.IO) { GameStorage.folderSize(File(flavorDir, "Screenshots")) { ensureActive() } }
    }

    fun clear(name: String) {
        clearing = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { GameStorage.clearFolder(File(flavorDir, name)) }
                SnackbarManager.show("Cleared $name")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Clearing $name failed")
                if (e.isPermissionDenied()) onStorageDenied()
                error = "Couldn't clear $name: ${e.message}"
            } finally {
                clearing = false
                sizesVersion++
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!clearing) onDismiss() },
        properties = DialogProperties(dismissOnClickOutside = !clearing, dismissOnBackPress = !clearing),
        title = { Text("Storage", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = WowGold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SizeRow(
                    "Game data (Data/)",
                    when (val bytes = dataBytes) {
                        null -> "Calculating..."
                        -1L -> "Unknown"
                        else -> GameStorage.formatSize(bytes)
                    },
                )
                SizeRow("Free space", freeBytes?.let(GameStorage::formatSize) ?: "Calculating...")
                freeBytes?.takeIf { it < GameStorage.LOW_SPACE_BYTES }?.let {
                    Text(
                        text = "Less than 5 GB free. WoW streams game data in as you play and saves it here, so it can " +
                            "fail to load zones or crash when the space runs out.",
                        fontSize = 12.sp,
                        color = WowError,
                        lineHeight = 16.sp,
                    )
                }

                HorizontalDivider(color = Color(0xFF1E2D44))
                Text(
                    text = "WoW refills these by itself, so clearing them is safe. Cache can fix odd item or quest " +
                        "text; Errors holds crash reports, so keep it until you've reported a crash.",
                    fontSize = 12.sp,
                    color = WowSubtle,
                    lineHeight = 16.sp,
                )
                GameStorage.CLEARABLE.forEach { name ->
                    val bytes = folderBytes[name]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "$FLAVOR_DIR/$name: ${bytes?.let(GameStorage::formatSize) ?: "Calculating..."}",
                            fontSize = 13.sp,
                            color = Color(0xFFCBD5E1),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { confirmClear = name }, enabled = enabled && !clearing && (bytes ?: 0L) > 0L) {
                            Text("Clear")
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF1E2D44))
                Text("Screenshot quality", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFFF0E6D2))
                Text(
                    text = "Screenshots are saved in $FLAVOR_DIR/Screenshots " +
                        "(${screenshotBytes?.let(GameStorage::formatSize) ?: "..."}). Higher quality looks better and takes " +
                        "more space. Applies at the next launch.",
                    fontSize = 12.sp,
                    color = WowSubtle,
                    lineHeight = 16.sp,
                )
                ScreenshotQuality.entries.forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.selectable(
                            selected = option == quality,
                            role = Role.RadioButton,
                            onClick = {
                                ScreenshotQuality.save(context, option)
                                quality = option
                            },
                        ),
                    ) {
                        RadioButton(
                            selected = option == quality,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = WowGold),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(option.label, fontSize = 13.sp, color = Color(0xFFCBD5E1))
                    }
                }

                error?.let { Text(it, fontSize = 12.sp, color = WowError) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !clearing) { Text("Close") }
        },
    )

    confirmClear?.let { name ->
        ConfirmDialog(
            title = "Clear $name",
            text = "Delete everything in $FLAVOR_DIR/$name (${folderBytes[name]?.let(GameStorage::formatSize) ?: "unknown size"})? " +
                "WoW makes it again as you play.",
            confirmLabel = "CLEAR",
            onConfirm = {
                confirmClear = null
                clear(name)
            },
            onDismiss = { confirmClear = null },
        )
    }
}

@Composable
private fun SizeRow(label: String, value: String) {
    Row {
        Text(label, fontSize = 13.sp, color = Color(0xFFCBD5E1), modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF0E6D2))
    }
}
