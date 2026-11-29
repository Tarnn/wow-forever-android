package app.gamenative.ui.screen.xserver

import androidx.test.core.app.ApplicationProvider
import com.winlator.inputcontrols.ControllerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ControllerSlotRefreshTest {
    private val controllerManager = ControllerManager.getInstance()
    private val posted = mutableListOf<Runnable>()
    private var refreshes = 0

    @Before
    fun setUp() {
        controllerManager.init(ApplicationProvider.getApplicationContext())
    }

    private fun runPosted() {
        val pending = posted.toList()
        posted.clear()
        pending.forEach { it.run() }
    }

    @Test
    fun `a delayed slot assignment refreshes Wine's controllers`() {
        val stop = refreshOnControllerSlotChanges(controllerManager, { posted += it }) { refreshes++ }
        try {
            controllerManager.setSlotEnabled(1, true)
            assertEquals(0, refreshes)

            runPosted()
            assertEquals(1, refreshes)
        } finally {
            stop()
        }
    }

    @Test
    fun `nothing runs once stopped, even a refresh already posted`() {
        val stop = refreshOnControllerSlotChanges(controllerManager, { posted += it }) { refreshes++ }
        controllerManager.setSlotEnabled(1, true)
        stop()

        runPosted()
        controllerManager.setSlotEnabled(1, false)
        assertTrue(posted.isEmpty())
        assertEquals(0, refreshes)
    }
}
