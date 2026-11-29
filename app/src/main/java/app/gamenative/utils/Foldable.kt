package app.gamenative.utils

import android.app.Activity
import android.content.Context
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import androidx.window.layout.WindowMetricsCalculator
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A foldable's fold where it crosses the app's window, in window pixels. */
data class Hinge(val halfOpened: Boolean, val horizontal: Boolean, val top: Int, val bottom: Int)

/**
 * Foldable phones such as the Galaxy Z Fold 7, through Jetpack WindowManager.
 *
 * MainActivity feeds every window layout change in. From that this keeps the fold that crosses the window (none on the
 * cover screen) and remembers the size of the unfolded and folded screens. With those, the launcher can size the
 * game for the screen it'll be played on, even when it's launched from the other one.
 */
object Foldable {
    private const val PREFS = "foldable"
    private const val KEY_SEEN_FOLD = "seen_fold"
    private const val KEY_UNFOLDED_SIZE = "unfolded_size"
    private const val KEY_FOLDED_SIZE = "folded_size"

    private val _hinge = MutableStateFlow<Hinge?>(null)

    /** The fold crossing the app's window, or null when there's none (folded, or not a foldable). */
    val hinge: StateFlow<Hinge?> = _hinge.asStateFlow()

    /**
     * True once WindowManager has reported a fold on this device. That shows both that it's a foldable and that its
     * fold reporting works, so screens can be told apart by whether a fold crosses them.
     */
    fun isFoldable(context: Context): Boolean = prefs(context).getBoolean(KEY_SEEN_FOLD, false)

    fun onWindowLayout(activity: Activity, info: WindowLayoutInfo) {
        val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        val prefs = prefs(activity)
        if (fold != null && !prefs.getBoolean(KEY_SEEN_FOLD, false)) {
            prefs.edit().putBoolean(KEY_SEEN_FOLD, true).apply()
        }
        // Remember this screen's size, unless it's a split-screen or pop-up window, which isn't the size of either.
        if (prefs.getBoolean(KEY_SEEN_FOLD, false) && !activity.isInMultiWindowMode) {
            val bounds = WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(activity).bounds
            landscapeSize(bounds.width(), bounds.height())?.let { size ->
                prefs.edit().putString(if (fold != null) KEY_UNFOLDED_SIZE else KEY_FOLDED_SIZE, size).apply()
            }
        }
        // Last, so whoever reacts to the new fold already sees the device as a foldable.
        _hinge.value = fold?.let {
            Hinge(
                halfOpened = it.state == FoldingFeature.State.HALF_OPENED,
                horizontal = it.orientation == FoldingFeature.Orientation.HORIZONTAL,
                top = it.bounds.top,
                bottom = it.bounds.bottom,
            )
        }
    }

    /** The unfolded (inner) screen's size as "WxH" with W >= H, once the app has been open on it. */
    fun unfoldedSize(context: Context): String? = prefs(context).getString(KEY_UNFOLDED_SIZE, null)

    /** The folded (cover) screen's size as "WxH" with W >= H, once the app has been open on it. */
    fun foldedSize(context: Context): String? = prefs(context).getString(KEY_FOLDED_SIZE, null)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** [width] x [height] with the longer side first, so a screen held either way has one size. */
internal fun landscapeSize(width: Int, height: Int): String? {
    if (width <= 0 || height <= 0) return null
    return "${max(width, height)}x${min(width, height)}"
}

/**
 * The shape of the area above the fold of an unfolded screen of [unfoldedSize] that's turned so the fold runs across
 * it and half-folded like a laptop. On a Fold 7 (2184x1968) that's 1968x1092, close to 16:9.
 */
internal fun tabletopSize(unfoldedSize: String): String? {
    val (long, short) = unfoldedSize.split("x").mapNotNull { it.trim().toIntOrNull() }.takeIf { it.size == 2 } ?: return null
    if (long <= 0 || short <= 0) return null
    return landscapeSize(short, long / 2)
}

/** The share of the window the game must keep above the fold before it moves there in tabletop posture. */
private const val MIN_TABLETOP_FRACTION = 0.3f

/**
 * How tall the game should be in a host [hostHeight] tall whose top is [hostTopInWindow] in the window, given the
 * window's [hinge]. When the phone is half-folded with the fold across the screen (tabletop, like a laptop), that's
 * the area above the fold, so the picture isn't bent over it. Null to fill the host.
 */
internal fun tabletopGameHeight(hinge: Hinge?, hostTopInWindow: Int, hostHeight: Int): Int? {
    if (hinge == null || !hinge.halfOpened || !hinge.horizontal || hostHeight <= 0) return null
    val height = hinge.top - hostTopInWindow
    return height.takeIf { it >= hostHeight * MIN_TABLETOP_FRACTION && it < hostHeight }
}

/**
 * Whether a game rendering at [gameWidth] x [gameHeight] would leave large black bars in a [windowWidth] x
 * [windowHeight] window, as when a game started on a Fold's inner screen is moved to its cover screen.
 */
internal fun isScreenShapeMismatch(gameWidth: Int, gameHeight: Int, windowWidth: Int, windowHeight: Int): Boolean {
    if (gameWidth <= 0 || gameHeight <= 0 || windowWidth <= 0 || windowHeight <= 0) return false
    val game = max(gameWidth, gameHeight).toFloat() / min(gameWidth, gameHeight)
    val window = max(windowWidth, windowHeight).toFloat() / min(windowWidth, windowHeight)
    return max(game, window) / min(game, window) > SHAPE_MISMATCH_RATIO
}

// 16:9 on a 21:9 screen is just under this; a Fold's inner-screen shape on its cover screen is about 2.
private const val SHAPE_MISMATCH_RATIO = 1.35f
