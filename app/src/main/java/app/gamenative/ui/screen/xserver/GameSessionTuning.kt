package app.gamenative.ui.screen.xserver

import android.app.GameManager
import android.app.GameState
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.window.layout.WindowMetricsCalculator
import app.gamenative.PluviaApp
import app.gamenative.events.AndroidEvent
import app.gamenative.ui.screen.wow.HeatGuard
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.Foldable
import app.gamenative.utils.effectiveFrameCap
import app.gamenative.utils.heatCapChangesFrameRate
import app.gamenative.utils.heatCapNotice
import app.gamenative.utils.isScreenShapeMismatch
import app.gamenative.utils.landscapeSize
import app.gamenative.utils.nextHeatCap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import timber.log.Timber

/** The frame caps the app applies by itself, kept in one object so the game screen holds a single local for them. */
internal class AutomaticFrameCaps {
    @Volatile var visible = true
    @Volatile var heatCap = 0
    @Volatile var batteryMode = false

    /** The player's own cap as last applied (0 for none), for telling whether the heat guard's changes anything. */
    @Volatile var userCap = 0
        private set

    /** The cap to apply given the player's own [userCap] (0 for none). */
    fun apply(userCap: Int): Int {
        this.userCap = userCap
        return effectiveFrameCap(userCap, heatCap, visible, batteryMode)
    }
}

/**
 * The game session's automatic adjustments, none of which need the game screen's own state. They live here, outside
 * XServerScreen, because that composable's body sits at the dex verifier's register limit (see QuickMenu.kt).
 * - [caps]: the background cap (while the game can't be seen), the heat guard, and Android's battery game mode.
 *   [onCapsChanged] is called whenever one changes; it's called from lifecycle and thermal callbacks rather than
 *   through recomposition, since Compose doesn't recompose while the app is in the background.
 * - Tells Android's game mode service while the game is still loading.
 * - After a fold or unfold leaves the game the wrong shape for the screen, offers [onRestartToFit] once.
 */
@Composable
internal fun GameSessionTuning(
    caps: AutomaticFrameCaps,
    screenSize: String,
    onCapsChanged: () -> Unit,
    onRestartToFit: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val heat = remember { HeatReadings() }

    fun updateHeatCap() {
        val previous = caps.heatCap
        val now = SystemClock.elapsedRealtime()
        val sinceStep = if (heat.steppedAt == 0L) Long.MAX_VALUE else now - heat.steppedAt
        val cap = nextHeatCap(previous, caps.userCap, heat.status, heat.headroom, sinceStep)
        if (cap == previous) return
        heat.steppedAt = now
        caps.heatCap = cap
        onCapsChanged()
        // A cap above the player's own changes nothing, and saying "capped at 45" then would be wrong.
        if (heatCapChangesFrameRate(caps.userCap, previous, cap)) SnackbarManager.show(heatCapNotice(previous, cap))
    }

    // Visibility and the battery game mode, both re-read whenever the game comes into view.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    caps.visible = false
                    onCapsChanged()
                }
                Lifecycle.Event.ON_START -> {
                    caps.visible = true
                    caps.batteryMode = isBatteryGameMode(context)
                    onCapsChanged()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Heat guard: Android's thermal status as it changes, plus its headroom forecast.
    DisposableEffect(Unit) {
        val powerManager = context.getSystemService(PowerManager::class.java)
        if (powerManager == null || !HeatGuard.enabled(context)) return@DisposableEffect onDispose { }
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            heat.status = status
            updateHeatCap()
        }
        // Delivered on the main thread, like updateHeatCap's other caller.
        powerManager.addThermalStatusListener(ContextCompat.getMainExecutor(context), listener)
        onDispose { powerManager.removeThermalStatusListener(listener) }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !HeatGuard.enabled(context)) return@LaunchedEffect
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return@LaunchedEffect
        while (isActive) {
            // Android answers NaN to calls less than about 10 s apart, so this is the fastest useful rate.
            if (caps.visible) {
                val headroom = withContext(Dispatchers.Default) {
                    runCatching { powerManager.getThermalHeadroom(HEADROOM_FORECAST_SECONDS) }.getOrDefault(Float.NaN)
                }
                if (!headroom.isNaN()) heat.headroom = headroom
                updateHeatCap()
            }
            delay(HEADROOM_POLL_MS)
        }
    }

    // Android 13+'s game mode service tunes the device differently while a game is loading.
    DisposableEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@DisposableEffect onDispose { }
        setGameLoading(context, PluviaApp.isBootingSplashShowing)
        val loaded: (AndroidEvent.ClearBootingSplash) -> Unit = { setGameLoading(context, false) }
        PluviaApp.events.on<AndroidEvent.ClearBootingSplash, Unit>(loaded)
        onDispose { PluviaApp.events.off<AndroidEvent.ClearBootingSplash, Unit>(loaded) }
    }

    // A fold or unfold mid-game keeps the game's shape (its screen can't be resized while it runs), which can leave
    // wide black bars. Offer once to restart the game shaped for the new screen.
    val configuration = LocalConfiguration.current
    val fold = remember { FoldHintState() }
    // The notice outlives this screen in the app-wide snackbar host; its button must do nothing once the game is gone.
    DisposableEffect(Unit) { onDispose { fold.sessionEnded = true } }
    LaunchedEffect(configuration.screenWidthDp, configuration.screenHeightDp) {
        if (fold.shown || !Foldable.isFoldable(context)) return@LaunchedEffect
        val bounds = WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(context).bounds
        val window = landscapeSize(bounds.width(), bounds.height()) ?: return@LaunchedEffect
        val started = fold.startWindowSize
        if (started == null) {
            fold.startWindowSize = window
            return@LaunchedEffect
        }
        if (window == started) return@LaunchedEffect
        val (gameWidth, gameHeight) = parseScreenSize(screenSize) ?: return@LaunchedEffect
        if (isScreenShapeMismatch(gameWidth, gameHeight, bounds.width(), bounds.height())) {
            fold.shown = true
            SnackbarManager.show(
                "WoW keeps the screen shape it started with. Restart it to fill this screen (you'll log back in).",
                actionLabel = "Restart to fit",
                onAction = { if (!fold.sessionEnded) onRestartToFit() },
            )
        }
    }
}

private class HeatReadings {
    @Volatile var status = PowerManager.THERMAL_STATUS_NONE
    @Volatile var headroom = Float.NaN

    /** When the heat guard last changed its cap (SystemClock.elapsedRealtime), 0 for never. */
    @Volatile var steppedAt = 0L
}

private class FoldHintState {
    var startWindowSize: String? = null
    var shown = false

    @Volatile var sessionEnded = false
}

private const val HEADROOM_FORECAST_SECONDS = 10
private const val HEADROOM_POLL_MS = 10_000L

private fun isBatteryGameMode(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return runCatching {
        context.getSystemService(GameManager::class.java)?.gameMode == GameManager.GAME_MODE_BATTERY
    }.getOrDefault(false)
}

private fun setGameLoading(context: Context, loading: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    runCatching {
        context.getSystemService(GameManager::class.java)
            ?.setGameState(GameState(loading, GameState.MODE_GAMEPLAY_UNINTERRUPTIBLE))
    }.onFailure { Timber.w(it, "Couldn't report the game's loading state") }
}
