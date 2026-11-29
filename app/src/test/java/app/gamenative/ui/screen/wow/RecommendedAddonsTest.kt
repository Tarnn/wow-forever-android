package app.gamenative.ui.screen.wow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendedAddonsTest {

    private fun release(vararg assets: String, prerelease: Boolean = false) = """
        { "tag_name": "bundle/v12.16.0+v1.1.7", "prerelease": $prerelease, "assets": [ ${assets.joinToString()} ] }
    """.trimIndent()

    private fun asset(name: String, digest: String? = "sha256:" + "AB".repeat(32), url: String = "https://github.com/Questie/Questie/releases/download/x/$name") =
        """{ "name": "$name", "browser_download_url": "$url", "size": 89000000${digest?.let { ", \"digest\": \"$it\"" } ?: ""} }"""

    @Test
    fun picksTheMatchingZipWithItsDigest() {
        val parsed = RecommendedAddons.parseLatestRelease(
            release(asset("release.json"), asset("Questie-v12.16.0+v1.1.7.zip")),
            RecommendedAddon.QUESTIE.asset,
        )
        assertEquals("bundle/v12.16.0+v1.1.7", parsed?.tag)
        assertEquals("ab".repeat(32), parsed?.sha256)
        assertEquals(89_000_000L, parsed?.sizeBytes)
    }

    @Test
    fun refusesAReleaseWithoutADigest() {
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("Questie-v1.zip", digest = null)), RecommendedAddon.QUESTIE.asset))
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("Questie-v1.zip", digest = "md5:abc")), RecommendedAddon.QUESTIE.asset))
    }

    @Test
    fun refusesPrereleasesAndNonHttpsDownloads() {
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("Questie-v1.zip"), prerelease = true), RecommendedAddon.QUESTIE.asset))
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("Questie-v1.zip", url = "http://example.invalid/q.zip")), RecommendedAddon.QUESTIE.asset))
    }

    @Test
    fun ignoresOtherAddonsAssets() {
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("Questie-v1.zip")), RecommendedAddon.RESTEDXP.asset))
        assertEquals(
            "bundle/v12.16.0+v1.1.7",
            RecommendedAddons.parseLatestRelease(release(asset("RXPGuides-v4.11.40.zip")), RecommendedAddon.RESTEDXP.asset)?.tag,
        )
    }

    @Test
    fun picksConsolePortsZipButNotItsReleaseJson() {
        val parsed = RecommendedAddons.parseLatestRelease(
            release(asset("release.json"), asset("ConsolePort-3.3.17.zip")),
            RecommendedAddon.CONSOLEPORT.asset,
        )
        assertTrue(parsed?.downloadUrl?.endsWith("/ConsolePort-3.3.17.zip") == true)
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("ConsolePort-3.3.17.zip")), RecommendedAddon.QUESTIE.asset))
        assertNull(RecommendedAddons.parseLatestRelease(release(asset("Questie-v1.zip")), RecommendedAddon.CONSOLEPORT.asset))
    }

    @Test
    fun consolePortNeedsItsCoreModules() {
        // Its release zip has one folder per module, so the main add-on alone isn't a full install.
        assertTrue(RecommendedAddon.CONSOLEPORT.folders.containsAll(listOf("ConsolePort", "ConsolePort_Config")))
        assertTrue(RecommendedAddon.entries.all { it.folders.isNotEmpty() })
    }

    @Test
    fun statusDescribesInstalledAndLatest() {
        val latest = AddonRelease("v2", "https://x", 1, "ab".repeat(32))
        assertEquals("Not installed · latest v2", addonStatus(null, latest, checking = false))
        assertEquals("Installed: v2 · up to date", addonStatus("v2", latest, checking = false))
        assertEquals("Installed: v1 · latest v2", addonStatus("v1", latest, checking = false))
        assertEquals("Installed (version unknown) · checking for the latest release...", addonStatus("installed", null, checking = true))
    }
}
