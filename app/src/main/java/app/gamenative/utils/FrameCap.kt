package app.gamenative.utils

import android.os.PowerManager

/** The heat guard's first step, while the phone is warming up. */
const val WARM_FPS_CAP = 45

/** The heat guard's cap once the phone is hot. */
const val HOT_FPS_CAP = 30

/** The cap while Android's battery game mode is on (Game Dashboard / game mode settings). */
const val BATTERY_MODE_FPS_CAP = 30

/**
 * The frame cap while the game runs but can't be seen (the player switched apps or turned the screen off). WoW keeps
 * running then so it stays connected, and nothing it draws is shown.
 */
const val BACKGROUND_FPS_CAP = 10

/**
 * The frame cap to apply, 0 for none: the player's own [userCap] (0 for none), tightened by the heat guard's
 * [heatCap] (0 for none), Android's battery game mode, and while the game isn't [visible]. Never raises a cap the
 * player set lower.
 */
internal fun effectiveFrameCap(userCap: Int, heatCap: Int, visible: Boolean, batteryMode: Boolean = false): Int {
    var cap = userCap.coerceAtLeast(0)
    fun tighten(limit: Int) {
        cap = if (cap == 0) limit else minOf(cap, limit)
    }
    if (heatCap > 0) tighten(heatCap)
    if (batteryMode) tighten(BATTERY_MODE_FPS_CAP)
    if (!visible) tighten(BACKGROUND_FPS_CAP)
    return cap
}

/**
 * The heat guard's next cap (0, [WARM_FPS_CAP] or [HOT_FPS_CAP]) from its [current] cap, Android's thermal [status], and
 * the thermal [headroom] forecast (PowerManager.getThermalHeadroom: 1.0 is where the phone throttles hard; NaN when
 * unknown). It steps down to 45 and then 30 as the phone heats up, before hard throttling turns a steady frame rate
 * into stutter, and steps back up only once the phone is a step cooler than where it capped, so it doesn't flap.
 */
internal fun nextHeatCap(current: Int, status: Int, headroom: Float): Int {
    val currentLevel = when {
        current == 0 -> 0
        current <= HOT_FPS_CAP -> 2
        else -> 1
    }
    val enter = maxOf(statusEnterLevel(status), headroomLevel(headroom, warm = 0.85f, hot = 0.95f))
    val hold = maxOf(statusHoldLevel(status), headroomLevel(headroom, warm = 0.75f, hot = 0.85f))
    return when (maxOf(enter, minOf(currentLevel, hold))) {
        2 -> HOT_FPS_CAP
        1 -> WARM_FPS_CAP
        else -> 0
    }
}

private fun statusEnterLevel(status: Int) = when {
    status >= PowerManager.THERMAL_STATUS_SEVERE -> 2
    status >= PowerManager.THERMAL_STATUS_MODERATE -> 1
    else -> 0
}

// Once capped, a cap is kept one status level below where it began.
private fun statusHoldLevel(status: Int) = when {
    status >= PowerManager.THERMAL_STATUS_MODERATE -> 2
    status >= PowerManager.THERMAL_STATUS_LIGHT -> 1
    else -> 0
}

private fun headroomLevel(headroom: Float, warm: Float, hot: Float) = when {
    headroom.isNaN() -> 0
    headroom >= hot -> 2
    headroom >= warm -> 1
    else -> 0
}

/**
 * The refresh rate to ask the display for at frame [cap], or 0 to leave it to the system. Only for the low caps (heat,
 * battery, background), where letting a 120 Hz panel drop saves the most. A player's own 60 cap is left alone: the cap
 * is paced by the CPU clock, which on a 60 Hz panel could drift against vsync and judder.
 */
internal fun displayRateForCap(cap: Int): Float = if (cap in 1..WARM_FPS_CAP) cap.toFloat() else 0f

/**
 * Whether the heat guard's cap going from [previous] to [cap] changes the frame rate of a game the player has capped at
 * [userCap] (0 for none). It doesn't while their own cap is the lower one.
 */
internal fun heatCapChangesFrameRate(userCap: Int, previous: Int, cap: Int): Boolean =
    effectiveFrameCap(userCap, previous, visible = true) != effectiveFrameCap(userCap, cap, visible = true)

/** What to tell the player when the heat guard's cap goes from [previous] to [cap] (0 for none). */
internal fun heatCapNotice(previous: Int, cap: Int): String = when {
    cap == 0 -> "Your phone has cooled down: frame cap lifted."
    cap == HOT_FPS_CAP -> "Your phone is hot, so WoW is capped at $HOT_FPS_CAP FPS until it cools down."
    // Stepping back up from the 30 FPS cap is the phone cooling, not warming.
    previous == HOT_FPS_CAP -> "Your phone is cooling down: the frame cap is now $WARM_FPS_CAP FPS."
    else -> "Your phone is warming up, so WoW is capped at $WARM_FPS_CAP FPS."
}
