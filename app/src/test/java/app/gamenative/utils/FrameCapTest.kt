package app.gamenative.utils

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameCapTest {

    @Test
    fun noCapsWhenVisibleAndCool() {
        assertEquals(0, effectiveFrameCap(userCap = 0, hot = false, visible = true))
        assertEquals(45, effectiveFrameCap(userCap = 45, hot = false, visible = true))
    }

    @Test
    fun hotCapsAt30UnlessThePlayerCappedLower() {
        assertEquals(HOT_FPS_CAP, effectiveFrameCap(userCap = 0, hot = true, visible = true))
        assertEquals(HOT_FPS_CAP, effectiveFrameCap(userCap = 60, hot = true, visible = true))
        assertEquals(24, effectiveFrameCap(userCap = 24, hot = true, visible = true))
    }

    @Test
    fun backgroundWinsOverEverythingHigher() {
        assertEquals(BACKGROUND_FPS_CAP, effectiveFrameCap(userCap = 0, hot = false, visible = false))
        assertEquals(BACKGROUND_FPS_CAP, effectiveFrameCap(userCap = 60, hot = true, visible = false))
        assertEquals(5, effectiveFrameCap(userCap = 5, hot = false, visible = false))
    }

    @Test
    fun negativeUserCapMeansNone() {
        assertEquals(0, effectiveFrameCap(userCap = -1, hot = false, visible = true))
    }

    @Test
    fun heatGuardStartsAtSevere() {
        assertFalse(nextHotState(false, PowerManager.THERMAL_STATUS_NONE))
        assertFalse(nextHotState(false, PowerManager.THERMAL_STATUS_MODERATE))
        assertTrue(nextHotState(false, PowerManager.THERMAL_STATUS_SEVERE))
        assertTrue(nextHotState(false, PowerManager.THERMAL_STATUS_CRITICAL))
    }

    @Test
    fun heatGuardStaysOnUntilLight() {
        assertTrue(nextHotState(true, PowerManager.THERMAL_STATUS_SEVERE))
        assertTrue(nextHotState(true, PowerManager.THERMAL_STATUS_MODERATE))
        assertFalse(nextHotState(true, PowerManager.THERMAL_STATUS_LIGHT))
        assertFalse(nextHotState(true, PowerManager.THERMAL_STATUS_NONE))
    }
}
