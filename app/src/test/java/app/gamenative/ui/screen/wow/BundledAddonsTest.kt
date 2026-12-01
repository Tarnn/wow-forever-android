package app.gamenative.ui.screen.wow

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledAddonsTest {

    @Test
    fun anAddonThatIsntThereIsInstalled() {
        assertTrue(BundledAddons.isDue(installed = false, marker = null, bundle = "2"))
        // A marker without its folder can't happen, but a missing add-on is installed whatever else is true.
        assertTrue(BundledAddons.isDue(installed = false, marker = "2", bundle = "2"))
    }

    @Test
    fun theCopyAnEarlierVersionOfTheAppInstalledIsReplaced() {
        assertTrue(BundledAddons.isDue(installed = true, marker = "1", bundle = "2"))
    }

    @Test
    fun theCopyThisVersionInstalledIsLeftAlone() {
        assertFalse(BundledAddons.isDue(installed = true, marker = "2", bundle = "2"))
    }

    @Test
    fun aCopyThePlayerPutThereIsTheirs() {
        // Updating an add-on from the launcher replaces its folder, marker and all.
        assertFalse(BundledAddons.isDue(installed = true, marker = null, bundle = "2"))
    }
}
