package app.gamenative.utils

import android.os.PowerManager.THERMAL_STATUS_CRITICAL
import android.os.PowerManager.THERMAL_STATUS_LIGHT
import android.os.PowerManager.THERMAL_STATUS_MODERATE
import android.os.PowerManager.THERMAL_STATUS_NONE
import android.os.PowerManager.THERMAL_STATUS_SEVERE
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameCapTest {

    @Test
    fun noCapsWhenVisibleAndCool() {
        assertEquals(0, effectiveFrameCap(userCap = 0, heatCap = 0, visible = true))
        assertEquals(45, effectiveFrameCap(userCap = 45, heatCap = 0, visible = true))
    }

    @Test
    fun heatCapNeverRaisesALowerPlayerCap() {
        assertEquals(HOT_FPS_CAP, effectiveFrameCap(userCap = 60, heatCap = HOT_FPS_CAP, visible = true))
        assertEquals(WARM_FPS_CAP, effectiveFrameCap(userCap = 0, heatCap = WARM_FPS_CAP, visible = true))
        assertEquals(24, effectiveFrameCap(userCap = 24, heatCap = HOT_FPS_CAP, visible = true))
    }

    @Test
    fun batteryGameModeCapsAt30() {
        assertEquals(BATTERY_MODE_FPS_CAP, effectiveFrameCap(userCap = 60, heatCap = 0, visible = true, batteryMode = true))
        assertEquals(20, effectiveFrameCap(userCap = 20, heatCap = 0, visible = true, batteryMode = true))
    }

    @Test
    fun backgroundWinsOverEverythingHigher() {
        assertEquals(BACKGROUND_FPS_CAP, effectiveFrameCap(userCap = 0, heatCap = 0, visible = false))
        assertEquals(BACKGROUND_FPS_CAP, effectiveFrameCap(userCap = 60, heatCap = HOT_FPS_CAP, visible = false, batteryMode = true))
        assertEquals(5, effectiveFrameCap(userCap = 5, heatCap = 0, visible = false))
    }

    @Test
    fun negativeUserCapMeansNone() {
        assertEquals(0, effectiveFrameCap(userCap = -1, heatCap = 0, visible = true))
    }

    @Test
    fun heatCapFollowsThermalStatus() {
        assertEquals(0, nextHeatCap(0, THERMAL_STATUS_NONE, Float.NaN))
        assertEquals(0, nextHeatCap(0, THERMAL_STATUS_LIGHT, Float.NaN))
        assertEquals(WARM_FPS_CAP, nextHeatCap(0, THERMAL_STATUS_MODERATE, Float.NaN))
        assertEquals(HOT_FPS_CAP, nextHeatCap(0, THERMAL_STATUS_SEVERE, Float.NaN))
        assertEquals(HOT_FPS_CAP, nextHeatCap(WARM_FPS_CAP, THERMAL_STATUS_CRITICAL, Float.NaN))
    }

    @Test
    fun heatCapStepsBackOneStatusLevelLate() {
        // Hot stays hot through MODERATE, steps to 45 at LIGHT, and lifts at NONE.
        assertEquals(HOT_FPS_CAP, nextHeatCap(HOT_FPS_CAP, THERMAL_STATUS_MODERATE, Float.NaN))
        assertEquals(WARM_FPS_CAP, nextHeatCap(HOT_FPS_CAP, THERMAL_STATUS_LIGHT, Float.NaN))
        assertEquals(WARM_FPS_CAP, nextHeatCap(WARM_FPS_CAP, THERMAL_STATUS_LIGHT, Float.NaN))
        assertEquals(0, nextHeatCap(WARM_FPS_CAP, THERMAL_STATUS_NONE, Float.NaN))
    }

    @Test
    fun headroomForecastCapsBeforeThrottling() {
        assertEquals(0, nextHeatCap(0, THERMAL_STATUS_NONE, 0.80f))
        assertEquals(WARM_FPS_CAP, nextHeatCap(0, THERMAL_STATUS_NONE, 0.87f))
        assertEquals(HOT_FPS_CAP, nextHeatCap(0, THERMAL_STATUS_NONE, 0.97f))
    }

    @Test
    fun headroomHysteresisAvoidsFlapping() {
        // Capped at 45 from 0.85; kept down to 0.75, lifted below it.
        assertEquals(WARM_FPS_CAP, nextHeatCap(WARM_FPS_CAP, THERMAL_STATUS_NONE, 0.80f))
        assertEquals(0, nextHeatCap(WARM_FPS_CAP, THERMAL_STATUS_NONE, 0.70f))
        // Capped at 30 from 0.95; kept down to 0.85, then 45 down to 0.75.
        assertEquals(HOT_FPS_CAP, nextHeatCap(HOT_FPS_CAP, THERMAL_STATUS_NONE, 0.90f))
        assertEquals(WARM_FPS_CAP, nextHeatCap(HOT_FPS_CAP, THERMAL_STATUS_NONE, 0.80f))
    }

    @Test
    fun heatNoticeTellsWarmingFromCooling() {
        assertEquals(true, heatCapNotice(0, WARM_FPS_CAP).contains("warming up"))
        assertEquals(true, heatCapNotice(HOT_FPS_CAP, WARM_FPS_CAP).contains("cooling down"))
        assertEquals(true, heatCapNotice(WARM_FPS_CAP, HOT_FPS_CAP).contains("is hot"))
        assertEquals(true, heatCapNotice(0, HOT_FPS_CAP).contains("is hot"))
        assertEquals(true, heatCapNotice(WARM_FPS_CAP, 0).contains("cap lifted"))
        assertEquals(true, heatCapNotice(HOT_FPS_CAP, 0).contains("cap lifted"))
    }

    @Test
    fun displayRateOnlyForLowCaps() {
        assertEquals(0f, displayRateForCap(0))
        assertEquals(0f, displayRateForCap(60))
        assertEquals(45f, displayRateForCap(WARM_FPS_CAP))
        assertEquals(30f, displayRateForCap(HOT_FPS_CAP))
        assertEquals(10f, displayRateForCap(BACKGROUND_FPS_CAP))
    }

    @Test
    fun heatCapOnlyMattersAboveThePlayersOwnCap() {
        // No cap of their own, or a higher one: every step of the guard's changes the frame rate.
        assertEquals(true, heatCapChangesFrameRate(0, 0, WARM_FPS_CAP))
        assertEquals(true, heatCapChangesFrameRate(0, WARM_FPS_CAP, HOT_FPS_CAP))
        assertEquals(true, heatCapChangesFrameRate(60, HOT_FPS_CAP, 0))
        // Capped at 30 by the player: the guard's 45 and 30 change nothing.
        assertEquals(false, heatCapChangesFrameRate(30, 0, WARM_FPS_CAP))
        assertEquals(false, heatCapChangesFrameRate(30, WARM_FPS_CAP, HOT_FPS_CAP))
        assertEquals(false, heatCapChangesFrameRate(30, HOT_FPS_CAP, 0))
        // Capped at 40: only the step to 30 and back does.
        assertEquals(false, heatCapChangesFrameRate(40, 0, WARM_FPS_CAP))
        assertEquals(true, heatCapChangesFrameRate(40, WARM_FPS_CAP, HOT_FPS_CAP))
    }
}
