package app.gamenative.utils

import android.os.PowerManager.THERMAL_STATUS_CRITICAL
import android.os.PowerManager.THERMAL_STATUS_LIGHT
import android.os.PowerManager.THERMAL_STATUS_MODERATE
import android.os.PowerManager.THERMAL_STATUS_NONE
import android.os.PowerManager.THERMAL_STATUS_SEVERE
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameCapTest {

    // Long enough since the last step for either direction.
    private val settled = 10 * 60_000L

    @Test
    fun noCapsWhenVisibleAndCool() {
        assertEquals(0, effectiveFrameCap(userCap = 0, heatCap = 0, visible = true))
        assertEquals(45, effectiveFrameCap(userCap = 45, heatCap = 0, visible = true))
    }

    @Test
    fun heatCapNeverRaisesALowerPlayerCap() {
        assertEquals(30, effectiveFrameCap(userCap = 60, heatCap = 30, visible = true))
        assertEquals(45, effectiveFrameCap(userCap = 0, heatCap = 45, visible = true))
        assertEquals(24, effectiveFrameCap(userCap = 24, heatCap = 30, visible = true))
    }

    @Test
    fun batteryGameModeCapsAt30() {
        assertEquals(BATTERY_MODE_FPS_CAP, effectiveFrameCap(userCap = 60, heatCap = 0, visible = true, batteryMode = true))
        assertEquals(20, effectiveFrameCap(userCap = 20, heatCap = 0, visible = true, batteryMode = true))
    }

    @Test
    fun backgroundWinsOverEverythingHigher() {
        assertEquals(BACKGROUND_FPS_CAP, effectiveFrameCap(userCap = 0, heatCap = 0, visible = false))
        assertEquals(BACKGROUND_FPS_CAP, effectiveFrameCap(userCap = 60, heatCap = 30, visible = false, batteryMode = true))
        assertEquals(5, effectiveFrameCap(userCap = 5, heatCap = 0, visible = false))
    }

    @Test
    fun negativeUserCapMeansNone() {
        assertEquals(0, effectiveFrameCap(userCap = -1, heatCap = 0, visible = true))
    }

    @Test
    fun theTrendFollowsStatusWhenThereIsNoForecast() {
        assertEquals(HeatTrend.COOLER, heatTrend(THERMAL_STATUS_NONE, Float.NaN))
        assertEquals(HeatTrend.COOLER, heatTrend(THERMAL_STATUS_LIGHT, Float.NaN))
        assertEquals(HeatTrend.STEADY, heatTrend(THERMAL_STATUS_MODERATE, Float.NaN))
        assertEquals(HeatTrend.HOTTER, heatTrend(THERMAL_STATUS_SEVERE, Float.NaN))
        assertEquals(HeatTrend.HOTTER, heatTrend(THERMAL_STATUS_CRITICAL, Float.NaN))
    }

    @Test
    fun theForecastActsBeforeTheStatusDoes() {
        // Still only "moderate", but forecast within 1.5 C of severe: act now, not once it's there.
        assertEquals(HeatTrend.HOTTER, heatTrend(THERMAL_STATUS_MODERATE, 0.96f))
        assertEquals(HeatTrend.HOTTER, heatTrend(THERMAL_STATUS_NONE, 0.95f))
        // The band the phone can stay in.
        assertEquals(HeatTrend.STEADY, heatTrend(THERMAL_STATUS_MODERATE, 0.90f))
        assertEquals(HeatTrend.STEADY, heatTrend(THERMAL_STATUS_LIGHT, 0.90f))
        // Cooler takes both a low status and a low forecast.
        assertEquals(HeatTrend.COOLER, heatTrend(THERMAL_STATUS_LIGHT, 0.80f))
        assertEquals(HeatTrend.STEADY, heatTrend(THERMAL_STATUS_MODERATE, 0.80f))
    }

    @Test
    fun slowerStartsBelowWhatTheGameRunsAt() {
        // Under the default 30, the first step that does anything is 24.
        assertEquals(24, slowerHeatCap(userCap = 30, heatCap = 0))
        assertEquals(20, slowerHeatCap(userCap = 30, heatCap = 24))
        assertEquals(15, slowerHeatCap(userCap = 30, heatCap = 20))
        // The slowest step is where it stays.
        assertEquals(15, slowerHeatCap(userCap = 30, heatCap = 15))
        // Left at 60 or uncapped, it goes 45 and then 30 first.
        assertEquals(45, slowerHeatCap(userCap = 60, heatCap = 0))
        assertEquals(45, slowerHeatCap(userCap = 0, heatCap = 0))
        assertEquals(30, slowerHeatCap(userCap = 0, heatCap = 45))
        assertEquals(24, slowerHeatCap(userCap = 60, heatCap = 30))
    }

    @Test
    fun fasterStopsAtThePlayersOwnCap() {
        assertEquals(20, fasterHeatCap(userCap = 30, heatCap = 15))
        assertEquals(24, fasterHeatCap(userCap = 30, heatCap = 20))
        // 30 is the player's own cap: nothing left for the guard to hold.
        assertEquals(0, fasterHeatCap(userCap = 30, heatCap = 24))
        assertEquals(45, fasterHeatCap(userCap = 60, heatCap = 30))
        assertEquals(0, fasterHeatCap(userCap = 60, heatCap = 45))
        assertEquals(45, fasterHeatCap(userCap = 0, heatCap = 30))
        assertEquals(0, fasterHeatCap(userCap = 0, heatCap = 45))
        assertEquals(0, fasterHeatCap(userCap = 30, heatCap = 0))
    }

    @Test
    fun theGuardStepsDownWhileThePhoneHeadsForThrottling() {
        assertEquals(24, nextHeatCap(0, userCap = 30, THERMAL_STATUS_MODERATE, 0.96f, settled))
        assertEquals(20, nextHeatCap(24, userCap = 30, THERMAL_STATUS_MODERATE, 0.96f, settled))
        assertEquals(15, nextHeatCap(20, userCap = 30, THERMAL_STATUS_SEVERE, Float.NaN, settled))
    }

    @Test
    fun theGuardWaitsForAStepToShowBeforeTheNext() {
        // Ten seconds after a step the temperature hasn't answered yet.
        assertEquals(24, nextHeatCap(24, userCap = 30, THERMAL_STATUS_MODERATE, 0.96f, sinceStepMs = 10_000))
        assertEquals(20, nextHeatCap(24, userCap = 30, THERMAL_STATUS_MODERATE, 0.96f, sinceStepMs = 20_000))
        // Going faster again takes longer than going slower did.
        assertEquals(20, nextHeatCap(20, userCap = 30, THERMAL_STATUS_LIGHT, 0.80f, sinceStepMs = 30_000))
        assertEquals(24, nextHeatCap(20, userCap = 30, THERMAL_STATUS_LIGHT, 0.80f, sinceStepMs = 60_000))
    }

    @Test
    fun theGuardHoldsItsCapWhileThePhoneIsWarmButSteady() {
        assertEquals(24, nextHeatCap(24, userCap = 30, THERMAL_STATUS_MODERATE, 0.90f, settled))
        assertEquals(0, nextHeatCap(0, userCap = 30, THERMAL_STATUS_MODERATE, 0.90f, settled))
    }

    @Test
    fun theGuardLiftsItsCapOnceThePhoneHasCooled() {
        assertEquals(24, nextHeatCap(20, userCap = 30, THERMAL_STATUS_NONE, 0.70f, settled))
        assertEquals(0, nextHeatCap(24, userCap = 30, THERMAL_STATUS_NONE, 0.70f, settled))
        assertEquals(0, nextHeatCap(0, userCap = 30, THERMAL_STATUS_NONE, 0.70f, settled))
    }

    @Test
    fun heatNoticeTellsHeatingFromCooling() {
        assertEquals(true, heatCapNotice(0, 24).contains("heating up"))
        assertEquals(true, heatCapNotice(24, 20).contains("capped at 20 FPS"))
        assertEquals(true, heatCapNotice(20, 24).contains("cooling down"))
        assertEquals(true, heatCapNotice(20, 24).contains("24 FPS"))
        assertEquals(true, heatCapNotice(24, 0).contains("cap lifted"))
    }

    @Test
    fun displayRateOnlyForLowCaps() {
        assertEquals(0f, displayRateForCap(0))
        assertEquals(0f, displayRateForCap(60))
        assertEquals(45f, displayRateForCap(45))
        assertEquals(24f, displayRateForCap(24))
        assertEquals(10f, displayRateForCap(BACKGROUND_FPS_CAP))
    }

    @Test
    fun heatCapOnlyMattersBelowThePlayersOwnCap() {
        // No cap of their own, or a higher one: every step of the guard's changes the frame rate.
        assertEquals(true, heatCapChangesFrameRate(0, 0, 45))
        assertEquals(true, heatCapChangesFrameRate(0, 45, 30))
        assertEquals(true, heatCapChangesFrameRate(60, 30, 0))
        // Capped at 30 by the player: the guard's 45 and 30 change nothing, its 24 does.
        assertEquals(false, heatCapChangesFrameRate(30, 0, 45))
        assertEquals(false, heatCapChangesFrameRate(30, 45, 30))
        assertEquals(true, heatCapChangesFrameRate(30, 0, 24))
        assertEquals(true, heatCapChangesFrameRate(30, 24, 20))
    }
}
