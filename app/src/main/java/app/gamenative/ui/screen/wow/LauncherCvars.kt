package app.gamenative.ui.screen.wow

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Config.wtf settings (CVars) that the launcher's own options manage, on top of the ones [ensureGameConfig] forces on
 * every launch. The launcher keeps a record of what it wrote, so turning an option off undoes only its own values: one
 * the player has since changed in-game is theirs and stays.
 */
internal data class LauncherCvars(
    /** Values of the options that are on, written on every launch. */
    val forced: Map<String, String> = emptyMap(),
    /**
     * Keys of the options that are off, each with the value it goes back to, or null to remove the line so WoW uses
     * its own default. Only done where Config.wtf still holds what the launcher wrote.
     */
    val released: Map<String, String?> = emptyMap(),
    /**
     * The UI scale for the game's screen shape, written unless the player has picked their own. Null leaves the scale
     * to WoW, undoing one the launcher wrote for an earlier shape if the player hasn't changed it since.
     */
    val uiScale: String? = null,
    /** What the launcher wrote on earlier launches: the record [ensureGameConfig] returned last time. */
    val written: Map<String, String> = emptyMap(),
    /**
     * Settings written once: on the first launch that has no record of them, whatever Config.wtf holds, so a config the
     * launcher didn't write gets them too. After that they're the player's to change in-game. A number is only ever
     * lowered, and one already at or below the launcher's is kept. No key here may also be in [forced] or [released].
     */
    val once: Map<String, String> = emptyMap(),
)

/** Edits to Config.wtf (a value to write, or null to remove the line) and the new record of what the launcher wrote. */
internal data class CvarPlan(val edits: Map<String, String?>, val written: Map<String, String>)

/** Works out the launcher's edits to a Config.wtf whose settings are [current], with values unquoted. */
internal fun planLauncherCvars(current: Map<String, String>, cvars: LauncherCvars): CvarPlan {
    val config = caseInsensitive(current)
    val written = caseInsensitive(cvars.written)
    val edits = linkedMapOf<String, String?>()
    cvars.released.forEach { (key, restore) ->
        val mine = written.remove(key) ?: return@forEach
        if (sameCvarValue(config[key], mine)) edits[key] = restore
    }
    cvars.forced.forEach { (key, value) ->
        edits[key] = value
        written[key] = value
    }
    cvars.once.forEach { (key, value) ->
        // The record stays for good, which is what makes it once.
        if (written.containsKey(key)) return@forEach
        written[key] = value
        val now = config[key]?.toDoubleOrNull()
        val limit = value.toDoubleOrNull()
        if (now == null || limit == null || now > limit) edits[key] = value
    }
    cvars.uiScale?.let { scale ->
        val now = config[UI_SCALE]
        val mine = written[UI_SCALE]
        if (now == null || (mine != null && sameCvarValue(now, mine))) {
            // uiScale only applies while useUiScale is on; the two are set together, like WoW's own slider does.
            edits[USE_UI_SCALE] = "1"
            edits[UI_SCALE] = scale
            written[UI_SCALE] = scale
        } else {
            // The player picked a scale in-game, so it's theirs from now on.
            written.remove(UI_SCALE)
        }
    } ?: written.remove(UI_SCALE)?.let { mine ->
        // This shape needs no scale of the launcher's: hand the one it wrote for another shape back to WoW.
        if (sameCvarValue(config[UI_SCALE], mine)) {
            edits[USE_UI_SCALE] = "0"
            edits[UI_SCALE] = null
        }
    }
    return CvarPlan(edits, LinkedHashMap(written))
}

/** Config.wtf's settings by name (any case), without the quotes around their values. A later line wins, as in WoW. */
internal fun readCvars(lines: List<String>): Map<String, String> {
    val cvars = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
    lines.forEach { line ->
        val parts = line.trim().split(WHITESPACE, limit = 3)
        if (parts.size == 3 && parts[0].equals("SET", ignoreCase = true)) cvars[parts[1]] = parts[2].trim().removeSurrounding("\"")
    }
    return cvars
}

/** The setting a Config.wtf line sets, or null for any other line. */
internal fun cvarName(line: String): String? {
    val parts = line.trim().split(WHITESPACE, limit = 3)
    return parts.takeIf { it.size >= 2 && it[0].equals("SET", ignoreCase = true) }?.get(1)
}

/** Whether two values are the same setting. WoW may write a number back with float noise, e.g. "0.80000001192093". */
internal fun sameCvarValue(a: String?, b: String?): Boolean {
    if (a == null || b == null) return a == b
    val x = a.toDoubleOrNull()
    val y = b.toDoubleOrNull()
    return if (x != null && y != null) abs(x - y) < 0.001 else a.equals(b, ignoreCase = true)
}

/** [value] the way it goes into Config.wtf: at most three decimals and no trailing zeros, e.g. "0.8", "0.833", "1". */
internal fun cvarNumber(value: Double): String =
    BigDecimal(value).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/**
 * The UI scale for a game screen of [screenSize] ("WxH"), or null to leave it to WoW. WoW lays its UI out on a screen
 * 768 units tall at scale 1, so on a near-square screen like a Fold's inner one it's only about 850 units wide, and the
 * action bars, micro menu, bags and chat of a layout made on a monitor sit on top of each other. At 0.64, the smallest
 * WoW's own slider goes, the inner screen is about 1330 units wide, close to the 1365 a 16:9 monitor gets at scale 1.
 * It was tried on a Fold 7 in Sharp UI's larger window (1264x1140); in the 720p one (1012x912) the game wouldn't take
 * 0.64 from its console. 16:9 and wider screens have the room WoW's layout expects, so their scale isn't touched.
 */
internal fun defaultUiScale(screenSize: String): String? {
    val (width, height) = screenSize.split("x").mapNotNull { it.trim().toIntOrNull() }.takeIf { it.size == 2 } ?: return null
    if (width <= 0 || height <= 0) return null
    val aspect = max(width, height).toDouble() / min(width, height)
    if (aspect >= NEAR_SQUARE_ASPECT) return null
    return cvarNumber(max(NEAR_SQUARE_UI_SCALE, MIN_UI_SCALE))
}

private const val NEAR_SQUARE_ASPECT = 1.3
private const val NEAR_SQUARE_UI_SCALE = 0.64

/** Sharp UI's window budget, and the RenderScale that keeps the 3D world at the budget the player chose. */
internal data class SharpUiBudget(val window: RenderResolution, val renderScale: String)

/**
 * Sharp UI, which is always on: the game window is sized from a larger budget than [chosen], so text and the UI are
 * drawn with more pixels and the interface has more room. That's the next budget up, and 900p at the least (540p and
 * 720p to 900p, 900p to 1080p): in a smaller window WoW wouldn't take the UI scale a Fold's inner screen needs (see
 * [defaultUiScale]). RenderScale keeps the 3D world at [chosen]'s height, and FSR 1 upscales it to the window. Null
 * when there's no such budget up to [limit]: the window is then [chosen]'s own size.
 */
internal fun sharpUiBudget(chosen: RenderResolution, limit: RenderResolution): SharpUiBudget? {
    val next = RenderResolution.entries.getOrNull(chosen.ordinal + 1) ?: return null
    val window = maxOf(next, SHARP_UI_SMALLEST_WINDOW).takeIf { it <= limit } ?: return null
    return SharpUiBudget(window, cvarNumber(budgetHeight(chosen).toDouble() / budgetHeight(window)))
}

private val SHARP_UI_SMALLEST_WINDOW = RenderResolution.HD_PLUS

/**
 * The launcher's CVars for one launch: Sharp UI's [sharpUiRenderScale] (null when there's no larger window for it), the
 * Battery saver preset, the [screenshotQuality] picked in the Storage panel (null to leave it) and the UI scale for
 * [screenSize]. [written] is the record from the last launch.
 */
internal fun launcherCvars(
    screenSize: String,
    sharpUiRenderScale: String?,
    batterySaver: Boolean,
    screenshotQuality: Int?,
    written: Map<String, String>,
): LauncherCvars {
    val forced = linkedMapOf<String, String>()
    val released = linkedMapOf<String, String?>()
    if (sharpUiRenderScale != null) {
        forced["RenderScale"] = sharpUiRenderScale
        forced["ResampleQuality"] = FSR_1
    } else {
        released += SHARP_UI_OFF
    }
    if (batterySaver) forced += BATTERY_SAVER else released += BATTERY_SAVER_OFF
    screenshotQuality?.let { forced[SCREENSHOT_QUALITY] = it.coerceIn(1, 10).toString() }
    return LauncherCvars(forced, released, defaultUiScale(screenSize), written, once = HANDHELD_LIMITS)
}

/**
 * The handheld defaults that set how much of the world is drawn: how far, and whether with shadows. [ensureGameConfig]
 * writes its defaults only when there's no Config.wtf, so a config that came with the game files from a PC keeps the
 * PC's values for these. They are written once into any config ([LauncherCvars.once]).
 */
internal val HANDHELD_LIMITS = linkedMapOf(
    "farclip" to "1200",
    "horizonClip" to "1200",
    "RAIDfarclip" to "1200",
    "RAIDhorizonClip" to "1200",
    "shadowMode" to "0",
    "graphicsShadowQuality" to "0",
    "raidGraphicsShadowQuality" to "0",
)

internal const val UI_SCALE = "uiScale"
internal const val USE_UI_SCALE = "useUiScale"
internal const val SCREENSHOT_QUALITY = "screenshotQuality"

// WoW's UI scale slider stops here.
private const val MIN_UI_SCALE = 0.64

// ResampleQuality "3" is AMD FidelityFX Super Resolution 1.0, which upscales the 3D world without blurring it much.
private const val FSR_1 = "3"

// No larger window for Sharp UI at this resolution: back to the defaults the launcher writes on first boot
// (CONFIG_DEFAULTS), where they're still the values Sharp UI wrote for another resolution.
private val SHARP_UI_OFF = mapOf("RenderScale" to "1", "ResampleQuality" to "0")

// 30 FPS roughly halves the GPU's work, and 32 sound channels mixed at the phone's own 48 kHz save the CPU mixing and
// resampling audio. The frame cap is what useMaxFPS turns on; maxFPS alone does nothing.
private val BATTERY_SAVER = linkedMapOf(
    "useMaxFPS" to "1",
    "maxFPS" to "30",
    "Sound_NumChannels" to "32",
    "Sound_OutputSampleRate" to "48000",
)

// Battery saver turned off: the frame cap goes off, and the rest are removed so WoW goes back to its own defaults.
private val BATTERY_SAVER_OFF = mapOf(
    "useMaxFPS" to "0",
    "maxFPS" to null,
    "Sound_NumChannels" to null,
    "Sound_OutputSampleRate" to null,
)

private val WHITESPACE = Regex("\\s+")

private fun budgetHeight(resolution: RenderResolution) = resolution.size.substringAfter('x').toInt()

private fun caseInsensitive(map: Map<String, String>) = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER).apply { putAll(map) }
