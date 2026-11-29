package app.gamenative.utils

import android.os.PowerManager

/** The frame cap while the phone reports it's hot (Android thermal status SEVERE or worse). */
const val HOT_FPS_CAP = 30

/**
 * The frame cap while the game runs but can't be seen (the player switched apps or turned the screen off). WoW keeps
 * running then so it stays connected, and nothing it draws is shown.
 */
const val BACKGROUND_FPS_CAP = 10

/**
 * The frame cap to apply, 0 for none: the player's own [userCap] (0 for none), tightened while the phone is [hot] or
 * the game isn't [visible]. Never raises a cap the player set lower.
 */
internal fun effectiveFrameCap(userCap: Int, hot: Boolean, visible: Boolean): Int {
    var cap = userCap.coerceAtLeast(0)
    fun tighten(limit: Int) {
        cap = if (cap == 0) limit else minOf(cap, limit)
    }
    if (hot) tighten(HOT_FPS_CAP)
    if (!visible) tighten(BACKGROUND_FPS_CAP)
    return cap
}

/**
 * Whether the heat guard should be capping frames at thermal [status], given whether it already is ([hot]). It starts
 * at SEVERE, where the phone throttles hard enough to stutter, and stops once the status is back to LIGHT or none, so
 * it doesn't flap at the threshold.
 */
internal fun nextHotState(hot: Boolean, status: Int): Boolean =
    if (hot) status > PowerManager.THERMAL_STATUS_LIGHT else status >= PowerManager.THERMAL_STATUS_SEVERE
