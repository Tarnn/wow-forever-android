package app.gamenative.ui.screen.wow

import android.content.Context
import app.gamenative.utils.Net
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Add-ons that help with questing, leveling or playing with a controller, and officially support WoW Forever
 * (Interface 16001, "_Forever" .toc files or 16001 in the .toc's Interface list). The app never bundles them, since
 * not all of their licenses clearly allow redistributing them. On request it downloads each one's latest official
 * GitHub release, refuses one whose SHA-256 doesn't match the digest GitHub publishes for it, and installs it with
 * [AddonImporter] like a hand-picked .zip.
 */
enum class RecommendedAddon(
    val title: String,
    val description: String,
    /** The GitHub repository (owner/name) whose latest release is the add-on. */
    val repo: String,
    /** The release asset to install, e.g. "Questie-v12.16.0+v1.1.7.zip". */
    val asset: Regex,
    /** Folders that must all be in Interface/AddOns for it to count as installed. */
    val folders: List<String>,
) {
    QUESTIE(
        title = "Questie",
        description = "Shows available quests, objectives and turn-ins on the map, minimap and tooltips. It's large and " +
            "rebuilds its quest database at login on WoW Forever, so logins take longer.",
        repo = "Questie/Questie",
        asset = Regex("""Questie-.+\.zip""", RegexOption.IGNORE_CASE),
        folders = listOf("Questie", "QuestieDB"),
    ),
    RESTEDXP(
        title = "RestedXP Guides",
        description = "Step-by-step leveling routes with an arrow to the next objective. Its free guides cover about " +
            "levels 1-20; RestedXP sells further guides separately on its own site.",
        repo = "RestedXP/RXPGuides",
        asset = Regex("""RXPGuides-.+\.zip""", RegexOption.IGNORE_CASE),
        folders = listOf("RXPGuides"),
    ),
    CONSOLEPORT(
        title = "ConsolePort",
        description = "Plays the whole UI with a controller: a gamepad action bar, a cursor for moving through " +
            "windows and menus, radial menus and an on-screen keyboard. It changes the default UI a lot; turn it off " +
            "in the in-game add-on list to go back.",
        repo = "seblindfors/ConsolePort",
        asset = Regex("""ConsolePort-.+\.zip""", RegexOption.IGNORE_CASE),
        // The modules every release since 2.9 has shipped. Newer ones (Rings, Target) are installed too when the
        // release has them, but aren't required, so a release that drops one still installs.
        folders = listOf(
            "ConsolePort",
            "ConsolePort_Bar",
            "ConsolePort_Config",
            "ConsolePort_Cursor",
            "ConsolePort_Keyboard",
            "ConsolePort_Menu",
            "ConsolePort_World",
        ),
    ),
}

/** The latest release of a [RecommendedAddon]: its tag and the verified asset to download. */
data class AddonRelease(val tag: String, val downloadUrl: String, val sizeBytes: Long, val sha256: String)

object RecommendedAddons {
    private const val PREFS = "recommended_addons"

    /**
     * The release in GitHub's `releases/latest` JSON, or null if it has no asset matching [asset] with a SHA-256
     * digest: without one the download couldn't be checked, so it isn't offered.
     */
    internal fun parseLatestRelease(json: String, asset: Regex): AddonRelease? = runCatching {
        val release = JSONObject(json)
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val tag = release.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            if (!asset.matches(item.optString("name"))) continue
            val url = item.optString("browser_download_url").takeIf { it.startsWith("https://") } ?: continue
            val sha256 = item.optString("digest").takeIf { it.startsWith("sha256:", ignoreCase = true) }
                ?.substringAfter(':')?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: continue
            return AddonRelease(tag, url, item.optLong("size", 0L), sha256)
        }
        null
    }.getOrNull()

    /** The add-on's latest release, or null if GitHub can't be reached or the release can't be verified. */
    suspend fun latest(addon: RecommendedAddon): AddonRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/${addon.repo}/releases/latest")
            .header("User-Agent", "WoW-Forever-Android")
            .header("Accept", "application/vnd.github+json")
            .build()
        runCatching {
            Net.quickHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()?.let { parseLatestRelease(it, addon.asset) }
            }
        }.getOrNull()
    }

    /** The release tag installed through this screen, if the add-on's folders are still there. */
    fun installedTag(context: Context, addon: RecommendedAddon, addonsDir: File): String? {
        if (addon.folders.any { !File(addonsDir, it).isDirectory }) return null
        return prefs(context).getString(addon.name, null) ?: "installed"
    }

    /** Downloads [release], checks its SHA-256 before keeping it, and installs it into [addonsDir]. */
    suspend fun install(
        context: Context,
        addon: RecommendedAddon,
        release: AddonRelease,
        addonsDir: File,
        onProgress: (Float) -> Unit,
    ): List<String> = withContext(Dispatchers.IO) {
        val zip = File(context.cacheDir, "recommended-${addon.name.lowercase()}.zip")
        try {
            Net.fetchFile(release.downloadUrl, zip, onProgress, release.sha256)
            val installed = AddonImporter.install(zip, addonsDir, expectedFolders = addon.folders.toSet())
            prefs(context).edit().putString(addon.name, release.tag).apply()
            installed
        } finally {
            zip.delete()
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
