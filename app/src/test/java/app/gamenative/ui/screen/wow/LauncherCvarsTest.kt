package app.gamenative.ui.screen.wow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherCvarsTest {

    @Test
    fun uiScale_followsTheScreenShape() {
        // A Fold 7's inner screen at 720p, a 16:9 handheld, tabletop, and a Fold's 21:9 cover screen.
        assertEquals("0.64", defaultUiScale("1012x912"))
        // The same screen in Sharp UI's larger window.
        assertEquals("0.64", defaultUiScale("1264x1140"))
        // 16:9 and wider are left to WoW.
        assertNull(defaultUiScale("1920x1080"))
        assertNull(defaultUiScale("1968x1092"))
        assertNull(defaultUiScale("2146x966"))
        assertNull(defaultUiScale("bogus"))
        assertNull(defaultUiScale("0x720"))
    }

    @Test
    fun uiScale_isWrittenWhenThePlayerHasNone() {
        val plan = planLauncherCvars(emptyMap(), LauncherCvars(uiScale = "0.8"))
        assertEquals(mapOf("useUiScale" to "1", "uiScale" to "0.8"), plan.edits)
        assertEquals(mapOf("uiScale" to "0.8"), plan.written)
    }

    @Test
    fun uiScale_followsANewShapeWhileTheLauncherOwnsIt() {
        // WoW can save the value back with float noise; it's still the launcher's.
        val plan = planLauncherCvars(
            mapOf("uiScale" to "0.80000001192093", "useUiScale" to "1"),
            LauncherCvars(uiScale = "1", written = mapOf("uiScale" to "0.8")),
        )
        assertEquals("1", plan.edits["uiScale"])
        assertEquals(mapOf("uiScale" to "1"), plan.written)
    }

    @Test
    fun uiScale_theInGameChoiceWins() {
        val chosen = planLauncherCvars(
            mapOf("uiScale" to "0.71", "useUiScale" to "1"),
            LauncherCvars(uiScale = "0.8", written = mapOf("uiScale" to "0.8")),
        )
        assertTrue(chosen.edits.isEmpty())
        assertFalse("uiScale" in chosen.written)

        val neverOurs = planLauncherCvars(mapOf("UISCALE" to "0.9"), LauncherCvars(uiScale = "0.8"))
        assertTrue(neverOurs.edits.isEmpty())
    }

    @Test
    fun sharpUi_stepsUpOneBudget() {
        assertEquals(SharpUiBudget(RenderResolution.HD_PLUS, "0.8"), sharpUiBudget(RenderResolution.HD, RenderResolution.FULL_HD))
        assertEquals(SharpUiBudget(RenderResolution.FULL_HD, "0.833"), sharpUiBudget(RenderResolution.HD_PLUS, RenderResolution.FULL_HD))
        assertNull(sharpUiBudget(RenderResolution.FULL_HD, RenderResolution.FULL_HD))
    }

    @Test
    fun sharpUi_keepsThe900pWindowUnderA540pWorld() {
        // The 3D world is drawn with far fewer pixels, and the UI keeps the window it needs.
        assertEquals(SharpUiBudget(RenderResolution.HD_PLUS, "0.6"), sharpUiBudget(RenderResolution.QUARTER_HD, RenderResolution.HD_PLUS))
        assertEquals(SharpUiBudget(RenderResolution.HD_PLUS, "0.6"), sharpUiBudget(RenderResolution.QUARTER_HD, RenderResolution.FULL_HD))
        // A GPU that can't take a 900p window gets none larger than the world.
        assertNull(sharpUiBudget(RenderResolution.QUARTER_HD, RenderResolution.HD))
    }

    @Test
    fun sharpUi_neverPassesTheGpuLimit() {
        // Adreno 8xx: 720p may go to 900p, but 900p stays, since its driver asserts at 1080p.
        assertEquals(RenderResolution.HD_PLUS, sharpUiBudget(RenderResolution.HD, RenderResolution.HD_PLUS)?.window)
        assertNull(sharpUiBudget(RenderResolution.HD_PLUS, RenderResolution.HD_PLUS))
        assertNull(sharpUiBudget(RenderResolution.FULL_HD, RenderResolution.HD_PLUS))
    }

    @Test
    fun sharpUi_onForcesRenderScaleAndFsr() {
        val cvars = launcherCvars("1104x834", "0.8", batterySaver = false, screenshotQuality = null, written = emptyMap())
        val plan = planLauncherCvars(mapOf("RenderScale" to "1", "ResampleQuality" to "0"), cvars)
        assertEquals("0.8", plan.edits["RenderScale"])
        assertEquals("3", plan.edits["ResampleQuality"])
        assertEquals("0.8", plan.written["RenderScale"])
    }

    @Test
    fun sharpUi_offRestoresOnlyTheLaunchersValues() {
        val cvars = launcherCvars(
            "1104x834",
            null,
            batterySaver = false,
            screenshotQuality = null,
            written = mapOf("RenderScale" to "0.8", "ResampleQuality" to "3"),
        )
        // The player moved Render Scale themselves; FSR is still the launcher's.
        val plan = planLauncherCvars(mapOf("RenderScale" to "0.9", "ResampleQuality" to "3"), cvars)
        assertFalse("RenderScale" in plan.edits)
        assertEquals("0", plan.edits["ResampleQuality"])
        assertFalse("RenderScale" in plan.written)
        assertFalse("ResampleQuality" in plan.written)
    }

    @Test
    fun sharpUi_offNeverTouchesAPlayersOwnValues() {
        val cvars = launcherCvars("1104x834", null, batterySaver = false, screenshotQuality = null, written = emptyMap())
        val plan = planLauncherCvars(mapOf("RenderScale" to "0.8", "ResampleQuality" to "3"), cvars)
        assertFalse("RenderScale" in plan.edits)
        assertFalse("ResampleQuality" in plan.edits)
    }

    @Test
    fun batterySaver_onWritesThePreset() {
        val plan = planLauncherCvars(emptyMap(), launcherCvars("1920x1080", null, batterySaver = true, screenshotQuality = null, written = emptyMap()))
        assertEquals("1", plan.edits["useMaxFPS"])
        assertEquals("30", plan.edits["maxFPS"])
        assertEquals("32", plan.edits["Sound_NumChannels"])
        assertEquals("48000", plan.edits["Sound_OutputSampleRate"])
        assertEquals("30", plan.written["maxFPS"])
    }

    @Test
    fun batterySaver_offUndoesOnlyWhatItStillOwns() {
        val written = mapOf("useMaxFPS" to "1", "maxFPS" to "30", "Sound_NumChannels" to "32", "Sound_OutputSampleRate" to "48000")
        // The player raised the cap to 45 in-game.
        val current = mapOf("useMaxFPS" to "1", "maxFPS" to "45", "Sound_NumChannels" to "32", "Sound_OutputSampleRate" to "48000")
        val plan = planLauncherCvars(current, launcherCvars("1920x1080", null, batterySaver = false, screenshotQuality = null, written = written))
        assertEquals("0", plan.edits["useMaxFPS"])
        assertFalse("maxFPS" in plan.edits)
        // Removed, so WoW uses its own default.
        assertTrue("Sound_NumChannels" in plan.edits && plan.edits["Sound_NumChannels"] == null)
        assertTrue("Sound_OutputSampleRate" in plan.edits && plan.edits["Sound_OutputSampleRate"] == null)
        assertTrue(BATTERY_KEYS.none { it in plan.written })
    }

    @Test
    fun batterySaver_offLeavesAPlayersOwnCap() {
        // Never turned on: a 30 FPS cap set in-game is the player's.
        val plan = planLauncherCvars(
            mapOf("useMaxFPS" to "1", "maxFPS" to "30"),
            launcherCvars("1920x1080", null, batterySaver = false, screenshotQuality = null, written = emptyMap()),
        )
        assertTrue(BATTERY_KEYS.none { it in plan.edits })
    }

    @Test
    fun screenshotQuality_isWrittenOnlyOncePicked() {
        val none = planLauncherCvars(emptyMap(), launcherCvars("1920x1080", null, false, screenshotQuality = null, written = emptyMap()))
        assertFalse("screenshotQuality" in none.edits)
        val max = planLauncherCvars(emptyMap(), launcherCvars("1920x1080", null, false, screenshotQuality = 10, written = emptyMap()))
        assertEquals("10", max.edits["screenshotQuality"])
    }

    @Test
    fun readsConfigLinesInAnyCase() {
        val cvars = readCvars(listOf("SET uiScale \"0.8\"", "set GXAPI \"D3D11\"", "# comment", "SET broken"))
        assertEquals("0.8", cvars["uiscale"])
        assertEquals("D3D11", cvars["gxApi"])
        assertEquals(2, cvars.size)
        assertEquals("uiScale", cvarName("SET uiScale \"0.8\""))
        assertNull(cvarName("not a setting"))
    }

    @Test
    fun numbersAreWrittenShort() {
        assertEquals("0.8", cvarNumber(720.0 / 900))
        assertEquals("0.833", cvarNumber(900.0 / 1080))
        assertEquals("1", cvarNumber(1.0))
        assertTrue(sameCvarValue("0.80000001192093", "0.8"))
        assertFalse(sameCvarValue("0.9", "0.8"))
        assertFalse(sameCvarValue(null, "0.8"))
    }

    private companion object {
        val BATTERY_KEYS = listOf("useMaxFPS", "maxFPS", "Sound_NumChannels", "Sound_OutputSampleRate")
    }

    @Test
    fun aScaleWrittenForTheInnerScreenIsHandedBackForAWideOne() {
        val plan = planLauncherCvars(
            current = mapOf("useUiScale" to "1", "uiScale" to "0.8"),
            cvars = LauncherCvars(uiScale = null, written = mapOf("uiScale" to "0.8")),
        )
        assertEquals("0", plan.edits["useUiScale"])
        assertTrue(plan.edits.containsKey("uiScale") && plan.edits["uiScale"] == null)
        assertFalse(plan.written.containsKey("uiScale"))
    }

    @Test
    fun aScaleThePlayerChangedIsKeptForAWideScreen() {
        val plan = planLauncherCvars(
            current = mapOf("useUiScale" to "1", "uiScale" to "0.7"),
            cvars = LauncherCvars(uiScale = null, written = mapOf("uiScale" to "0.8")),
        )
        assertTrue(plan.edits.isEmpty())
        assertFalse(plan.written.containsKey("uiScale"))
    }

    @Test
    fun onceSettings_lowerAConfigTheLauncherDidntWrite() {
        // A Config.wtf that came from a PC: drawn far, with shadows.
        val plan = planLauncherCvars(
            mapOf("farclip" to "3000", "shadowMode" to "2"),
            LauncherCvars(once = mapOf("farclip" to "1200", "shadowMode" to "0", "horizonClip" to "1200")),
        )
        // horizonClip wasn't in the file at all, where WoW uses a value of its own.
        assertEquals(mapOf("farclip" to "1200", "shadowMode" to "0", "horizonClip" to "1200"), plan.edits)
        assertEquals(mapOf("farclip" to "1200", "shadowMode" to "0", "horizonClip" to "1200"), plan.written)
    }

    @Test
    fun onceSettings_neverRaiseALowerValue() {
        val plan = planLauncherCvars(mapOf("farclip" to "800"), LauncherCvars(once = mapOf("farclip" to "1200")))
        assertTrue(plan.edits.isEmpty())
        // Recorded all the same, so it isn't looked at again.
        assertEquals(mapOf("farclip" to "1200"), plan.written)
    }

    @Test
    fun onceSettings_areThePlayersAfterTheFirstLaunch() {
        // Raised in-game since: the record says the launcher has had its turn.
        val plan = planLauncherCvars(
            mapOf("farclip" to "3000"),
            LauncherCvars(once = mapOf("farclip" to "1200"), written = mapOf("farclip" to "1200")),
        )
        assertTrue(plan.edits.isEmpty())
        assertEquals(mapOf("farclip" to "1200"), plan.written)
    }

    @Test
    fun theLauncherWritesItsHandheldLimitsOnce() {
        val cvars = launcherCvars("1264x1140", sharpUiRenderScale = "0.8", batterySaver = false, screenshotQuality = null, written = emptyMap())
        val first = planLauncherCvars(mapOf("farclip" to "3000", "horizonClip" to "3000", "shadowMode" to "2"), cvars)
        assertEquals("1200", first.edits["farclip"])
        assertEquals("1200", first.edits["horizonClip"])
        assertEquals("0", first.edits["shadowMode"])
        val second = planLauncherCvars(mapOf("farclip" to "3000"), cvars.copy(written = first.written))
        assertFalse(second.edits.containsKey("farclip"))
    }
}
