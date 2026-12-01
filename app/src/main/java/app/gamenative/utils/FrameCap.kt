package app.gamenative.utils

import android.os.PowerManager

/**
 * The heat guard's caps, from its first step to its slowest. 30 and below divide a 120 Hz screen's refresh rate evenly;
 * 45 is the first step for a game the player has left at 60 or uncapped.
 */
internal val HEAT_CAPS = listOf(45, 30, 24, 20, 15)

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

/** Which way the heat guard should move its cap. */
internal enum class HeatTrend { HOTTER, STEADY, COOLER }

// PowerManager.getThermalHeadroom is 1.0 at the temperature of THERMAL_STATUS_SEVERE and falls by 1/30 per degree
// Celsius below it. A Fold 7 turns severe at a skin temperature of 45 C, and from then on holds its GPU to about a
// sixth of its speed for as long as the game runs: 720p on low settings was 10 FPS there. So the guard has to act below
// that line, not on it. 0.95 is 1.5 C short of it, in Android's 10-second forecast.
private const val HOT_HEADROOM = 0.95f

// Faster again only once the phone is clearly cooler than where the guard stepped in, so it doesn't flap: below
// THERMAL_STATUS_MODERATE (42 C on a Fold 7), with the forecast 3.5 C short of severe.
private const val COOL_HEADROOM = 0.88f

/**
 * The trend from Android's thermal [status] and its [headroom] forecast (NaN when the phone doesn't give one). Between
 * hot and cool the cap stays where it is: that band is where the phone can keep going.
 */
internal fun heatTrend(status: Int, headroom: Float): HeatTrend = when {
    // A NaN headroom fails both comparisons, which leaves the decision to the status.
    status >= PowerManager.THERMAL_STATUS_SEVERE || headroom >= HOT_HEADROOM -> HeatTrend.HOTTER
    status <= PowerManager.THERMAL_STATUS_LIGHT && !(headroom >= COOL_HEADROOM) -> HeatTrend.COOLER
    else -> HeatTrend.STEADY
}

/** The heat guard's next slower cap for a game running at the player's [userCap] (0 for none) under [heatCap] (0 for none). */
internal fun slowerHeatCap(userCap: Int, heatCap: Int): Int {
    val running = effectiveFrameCap(userCap, heatCap, visible = true)
    // The first cap that really slows the game: under a player's own 30, that's 24, not 45.
    return HEAT_CAPS.firstOrNull { running == 0 || it < running } ?: HEAT_CAPS.last()
}

/** The next faster cap than [heatCap], or 0 once the guard no longer holds the game below the player's [userCap]. */
internal fun fasterHeatCap(userCap: Int, heatCap: Int): Int {
    if (heatCap == 0) return 0
    val next = HEAT_CAPS.lastOrNull { it > heatCap } ?: return 0
    return if (userCap in 1..next) 0 else next
}

// A step slower shows in the temperature only after a while, so the guard waits before taking the next one, and waits
// longer before going faster again: heating up is quicker than cooling down.
private const val SLOWER_STEP_MS = 20_000L
private const val FASTER_STEP_MS = 60_000L

/**
 * The heat guard's next cap (0 for none) from its [current] one, the player's [userCap], Android's thermal [status] and
 * [headroom] forecast, and the time [sinceStepMs] since it last changed the cap. While the phone is heading for hard
 * throttling it steps the frame rate down one cap at a time, and back up one at a time as the phone cools, so the game
 * settles at the frame rate the phone can hold instead of running into the throttling.
 */
internal fun nextHeatCap(current: Int, userCap: Int, status: Int, headroom: Float, sinceStepMs: Long): Int =
    when (heatTrend(status, headroom)) {
        HeatTrend.HOTTER -> if (sinceStepMs >= SLOWER_STEP_MS) slowerHeatCap(userCap, current) else current
        HeatTrend.COOLER -> if (sinceStepMs >= FASTER_STEP_MS) fasterHeatCap(userCap, current) else current
        HeatTrend.STEADY -> current
    }

// The highest cap a 120 Hz panel is asked to follow.
private const val LOW_CAP_MAX = 45

/**
 * The refresh rate to ask the display for at frame [cap], or 0 to leave it to the system. Only for the low caps (heat,
 * battery, background), where letting a 120 Hz panel drop saves the most. A player's own 60 cap is left alone: the cap
 * is paced by the CPU clock, which on a 60 Hz panel could drift against vsync and judder.
 */
internal fun displayRateForCap(cap: Int): Float = if (cap in 1..LOW_CAP_MAX) cap.toFloat() else 0f

/**
 * Whether the heat guard's cap going from [previous] to [cap] changes the frame rate of a game the player has capped at
 * [userCap] (0 for none). It doesn't while their own cap is the lower one.
 */
internal fun heatCapChangesFrameRate(userCap: Int, previous: Int, cap: Int): Boolean =
    effectiveFrameCap(userCap, previous, visible = true) != effectiveFrameCap(userCap, cap, visible = true)

/** What to tell the player when the heat guard's cap goes from [previous] to [cap] (0 for none). */
internal fun heatCapNotice(previous: Int, cap: Int): String = when {
    cap == 0 -> "Your phone has cooled down: frame cap lifted."
    previous != 0 && cap > previous -> "Your phone is cooling down: the frame cap is now $cap FPS."
    else -> "Your phone is heating up, so WoW is capped at $cap FPS until it cools down."
}
