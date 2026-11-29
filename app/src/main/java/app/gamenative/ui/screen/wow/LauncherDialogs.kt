package app.gamenative.ui.screen.wow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.ui.theme.WowBronze
import app.gamenative.ui.theme.WowGold
import app.gamenative.ui.theme.WowSubtle

/** An on/off launcher option, with a line on what it does. */
internal data class ToggleOption(
    val title: String,
    val description: String,
    val checked: Boolean,
    val onChange: (Boolean) -> Unit,
)

/** The launcher's on/off options, which take effect at the next launch. */
@Composable
internal fun MoreOptionsDialog(options: List<ToggleOption>, enabled: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("More options", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = WowGold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Changes apply at the next launch.", fontSize = 12.sp, color = WowSubtle)
                options.forEach { option ->
                    HorizontalDivider(color = Color(0xFF1E2D44))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(option.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFFF0E6D2))
                            Text(option.description, fontSize = 12.sp, color = Color(0xFFCBD5E1), lineHeight = 16.sp)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = option.checked,
                            onCheckedChange = option.onChange,
                            enabled = enabled,
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WowBronze),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/** Asks before an action that changes or removes the player's files. */
@Composable
internal fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = WowGold) },
        text = {
            Text(
                text = text,
                fontSize = 13.sp,
                color = Color(0xFFE2E8F0),
                lineHeight = 18.sp,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = WowBronze, contentColor = Color.White),
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
