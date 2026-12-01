package app.gamenative.ui.screen.wow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GameConfigTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun configWtf(root: File) = File(root, "${WowClientDownloader.FLAVOR_DIR}/WTF/Config.wtf")

    private fun portals(root: File) = configWtf(root).readLines().filter { it.startsWith("SET portal ") }

    private fun install(branch: String, config: String? = null): File {
        val root = tempFolder.newFolder()
        File(root, WowClientDownloader.BUILD_INFO).writeText(
            "Branch!STRING:0|Product!STRING:0\n$branch|${WowClientDownloader.TARGET_PRODUCT}\n",
        )
        config?.let { configWtf(root).apply { parentFile?.mkdirs() }.writeText(it) }
        return root
    }

    @Test
    fun noRegionPicked_newConfig_usesInstallRegion() {
        val root = install("eu")
        ensureGameConfig(root, "1920x1080", null)
        assertEquals(listOf("SET portal \"EU\""), portals(root))
    }

    @Test
    fun noRegionPicked_keepsExistingPortal() {
        val root = install("us", "SET portal \"EU\"\n")
        ensureGameConfig(root, "1920x1080", null)
        assertEquals(listOf("SET portal \"EU\""), portals(root))
    }

    @Test
    fun pickedRegion_replacesExistingPortal() {
        val root = install("us", "SET portal \"US\"\nSET gxApi \"D3D11\"\n")
        ensureGameConfig(root, "1920x1080", GameRegion.EU)
        assertEquals(listOf("SET portal \"EU\""), portals(root))
    }

    @Test
    fun launcherCvars_areWrittenAndRecorded() {
        val root = install("us")
        val written = ensureGameConfig(root, "1012x912", null, LauncherCvars(forced = mapOf("maxFPS" to "30"), uiScale = "0.8"))
        val lines = configWtf(root).readLines()
        assertTrue("SET maxFPS \"30\"" in lines)
        assertTrue("SET useUiScale \"1\"" in lines)
        assertTrue("SET uiScale \"0.8\"" in lines)
        // The handheld defaults are still written on first boot.
        assertTrue("SET gxApi \"D3D11\"" in lines)
        assertEquals(mapOf("maxFPS" to "30", "uiScale" to "0.8"), written)
    }

    @Test
    fun launcherCvars_releasedToDefaultAreRemoved() {
        val root = install("us", "SET Sound_NumChannels \"32\"\nSET maxFPS \"30\"\n")
        val written = ensureGameConfig(
            root,
            "1920x1080",
            null,
            LauncherCvars(
                released = mapOf("Sound_NumChannels" to null, "maxFPS" to null),
                written = mapOf("Sound_NumChannels" to "32", "maxFPS" to "60"),
            ),
        )
        val lines = configWtf(root).readLines()
        assertFalse(lines.any { it.startsWith("SET Sound_NumChannels ") })
        // The player changed this one since the launcher wrote it.
        assertTrue("SET maxFPS \"30\"" in lines)
        assertTrue(written.isEmpty())
    }

    @Test
    fun upToDateConfig_isLeftAsItIs() {
        val config = "SET gxWindowedResolution \"1920x1080\"\nSET gxApi \"D3D11\"\nSET portal \"US\"\n" +
            "SET InputDeviceInterfaceStyle \"0\"\nSET GamePadEnable \"1\"\n" +
            "SET gxFullscreenResolution \"1920x1080\"\nSET uiScale \"0.9\"\nSET useUiScale \"1\"\nSET farclip \"800\"\n"
        val root = install("us", config)
        ensureGameConfig(root, "1920x1080", null, LauncherCvars(uiScale = "0.9", written = mapOf("uiScale" to "0.9")))
        assertEquals(config, configWtf(root).readText())
    }

    @Test
    fun afterResetUi_freshDefaultsAreWritten() {
        val root = install("us", "SET farclip \"800\"\nSET gxApi \"D3D11\"\n")
        // An upgraded beta install still has the beta's settings, which mustn't come back after a reset.
        File(root, "${WowClientDownloader.LEGACY_FLAVOR_DIR}/WTF/Config.wtf").apply { parentFile?.mkdirs() }.writeText("SET farclip \"400\"\n")
        SettingsBackup.resetUi(File(root, WowClientDownloader.FLAVOR_DIR))

        ensureGameConfig(root, "1920x1080", null)

        val lines = configWtf(root).readLines()
        assertTrue("SET farclip \"1200\"" in lines)
        assertTrue("SET showScreenNarrationDialog \"0\"" in lines)
        assertEquals(1, lines.count { it.startsWith("SET farclip ") })
    }

    @Test
    fun theControllerInterfaceAnEarlierVersionWroteIsReplaced() {
        val root = install("us", "SET InputDeviceInterfaceStyle \"1\"\nSET gxApi \"D3D11\"\n")
        ensureGameConfig(root, "1920x1080", null)
        assertEquals(
            listOf("SET InputDeviceInterfaceStyle \"0\""),
            configWtf(root).readLines().filter { it.contains("InputDeviceInterfaceStyle") },
        )
    }

    @Test
    fun theInterfaceIsWrittenEvenAfterWowDroppedItAsItsDefault() {
        // WoW leaves a setting out of Config.wtf while it's at WoW's own default. Written all the same, so the
        // interface doesn't follow a patch that changes that default.
        val root = install("us", "SET gxApi \"D3D11\"\n")
        ensureGameConfig(root, "1920x1080", null)
        assertTrue("SET InputDeviceInterfaceStyle \"0\"" in configWtf(root).readLines())
    }

    @Test
    fun gamepadInputForTheSticksIsTurnedBackOn() {
        // As in a Config.wtf restored from a PC, where nobody plays with a gamepad.
        val root = install("us", "SET GamePadEnable \"0\"\nSET gxApi \"D3D11\"\n")
        ensureGameConfig(root, "1920x1080", null)
        assertEquals(listOf("SET GamePadEnable \"1\""), configWtf(root).readLines().filter { it.contains("GamePadEnable") })
    }

    @Test
    fun aNewConfigKeepsGamepadInputForTheSticks() {
        val root = install("us")
        ensureGameConfig(root, "1920x1080", null)
        val lines = configWtf(root).readLines()
        assertTrue("SET GamePadEnable \"1\"" in lines)
        assertTrue("SET InputDeviceInterfaceStyle \"0\"" in lines)
    }

    @Test
    fun resolution_alwaysMatchesContainer() {
        val root = install("us", "SET gxFullscreenResolution \"1280x720\"\nSET gxWindowedResolution \"953x720\"\n")
        ensureGameConfig(root, "1920x1080", null)
        assertEquals(
            listOf("SET gxFullscreenResolution \"1920x1080\"", "SET gxWindowedResolution \"1920x1080\""),
            configWtf(root).readLines().filter { it.contains("Resolution ") },
        )
    }

    @Test
    fun aConfigFromAPcGetsTheHandheldLimitsOnce() {
        val root = install("us", "SET farclip \"3000\"\nSET shadowMode \"2\"\nSET graphicsQuality \"7\"\n")
        val written = ensureGameConfig(root, "1920x1080", null, LauncherCvars(once = HANDHELD_LIMITS))
        val lines = configWtf(root).readLines()
        assertTrue(lines.contains("SET farclip \"1200\""))
        assertTrue(lines.contains("SET shadowMode \"0\""))
        // Nothing else of the player's is touched.
        assertTrue(lines.contains("SET graphicsQuality \"7\""))

        // Raised again in-game: from now on it's theirs.
        configWtf(root).writeText(lines.joinToString("\n") { if (it.startsWith("SET farclip ")) "SET farclip \"2500\"" else it } + "\n")
        ensureGameConfig(root, "1920x1080", null, LauncherCvars(once = HANDHELD_LIMITS, written = written))
        assertTrue(configWtf(root).readLines().contains("SET farclip \"2500\""))
    }

    @Test
    fun theTouchStickDeadzonesAreWrittenWhileMissing() {
        val root = install("us")
        ensureGameConfig(root, "1920x1080", null)
        val sticks = File(configWtf(root).parentFile, TOUCH_STICKS_CONFIG)
        val config = org.json.JSONObject(sticks.readText()).getJSONArray("configs").getJSONObject(0)
        assertEquals(4, config.getJSONArray("stickConfigs").length())
        assertEquals(0.08, config.getJSONArray("stickConfigs").getJSONObject(0).getDouble("deadzone"), 0.0001)

        // A player's own numbers stay.
        sticks.writeText("{}")
        ensureGameConfig(root, "1920x1080", null)
        assertEquals("{}", sticks.readText())
    }
}
