package app.gamenative.utils

import app.gamenative.ui.screen.wow.fitScreenSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldableTest {

    // Galaxy Z Fold 7: 2184x1968 inner screen, 2520x1080 cover screen.

    @Test
    fun landscapeSize_putsTheLongSideFirst() {
        assertEquals("2184x1968", landscapeSize(1968, 2184))
        assertEquals("2184x1968", landscapeSize(2184, 1968))
        assertEquals("2520x1080", landscapeSize(1080, 2520))
    }

    @Test
    fun landscapeSize_rejectsEmptyWindows() {
        assertNull(landscapeSize(0, 1080))
        assertNull(landscapeSize(2520, -1))
    }

    @Test
    fun tabletopSize_isTheHalfAboveTheFold() {
        assertEquals("1968x1092", tabletopSize("2184x1968"))
    }

    @Test
    fun tabletopSize_rejectsBadSizes() {
        assertNull(tabletopSize("2184"))
        assertNull(tabletopSize("axb"))
        assertNull(tabletopSize("0x1968"))
    }

    @Test
    fun fold7_unfoldedFitKeepsTheAdreno8xxPixelBudget() {
        assertEquals("1012x912", fitScreenSize("1280x720", 2184, 1968))
    }

    @Test
    fun fold7_tabletopFitIsCloseTo16By9() {
        assertEquals("1288x716", fitScreenSize("1280x720", 1968, 1092))
    }

    @Test
    fun tabletopGameHeight_halfFoldedAcrossTheScreen_isTheAreaAboveTheFold() {
        val hinge = Hinge(halfOpened = true, horizontal = true, top = 1092, bottom = 1092)
        assertEquals(1092, tabletopGameHeight(hinge, hostTopInWindow = 0, hostHeight = 2184))
    }

    @Test
    fun tabletopGameHeight_isMeasuredFromTheHostTop() {
        val hinge = Hinge(halfOpened = true, horizontal = true, top = 1092, bottom = 1100)
        assertEquals(1000, tabletopGameHeight(hinge, hostTopInWindow = 92, hostHeight = 2092))
    }

    @Test
    fun tabletopGameHeight_fillsTheHostWhenFlatOrNotAcross() {
        assertNull(tabletopGameHeight(null, 0, 2184))
        assertNull(tabletopGameHeight(Hinge(halfOpened = false, horizontal = true, top = 1092, bottom = 1092), 0, 2184))
        // Book posture: the fold runs top to bottom.
        assertNull(tabletopGameHeight(Hinge(halfOpened = true, horizontal = false, top = 0, bottom = 1968), 0, 1968))
    }

    @Test
    fun tabletopGameHeight_ignoresAFoldNearTheEdge() {
        assertNull(tabletopGameHeight(Hinge(halfOpened = true, horizontal = true, top = 300, bottom = 300), 0, 2184))
        assertNull(tabletopGameHeight(Hinge(halfOpened = true, horizontal = true, top = 2184, bottom = 2184), 0, 2184))
        assertNull(tabletopGameHeight(Hinge(halfOpened = true, horizontal = true, top = 1092, bottom = 1092), 0, 0))
    }

    @Test
    fun screenShapeMismatch_innerScreenGameOnTheCoverScreen() {
        assertTrue(isScreenShapeMismatch(1012, 912, 2520, 1080))
        assertTrue(isScreenShapeMismatch(1466, 628, 2184, 1968))
    }

    @Test
    fun screenShapeMismatch_similarShapesAreFine() {
        assertFalse(isScreenShapeMismatch(1012, 912, 1968, 2184))
        assertFalse(isScreenShapeMismatch(1920, 1080, 2520, 1080))
        assertFalse(isScreenShapeMismatch(0, 0, 2520, 1080))
    }
}
