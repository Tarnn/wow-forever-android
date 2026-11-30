package com.winlator.inputcontrols

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.winlator.widget.InputControlsView
import com.winlator.widget.InputControlsView.GAMEPAD_MIN_PRESS_MS
import com.winlator.widget.InputControlsView.GAMEPAD_MODIFIER_LEAD_MS
import java.util.concurrent.TimeUnit.MILLISECONDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** On-screen gamepad buttons stay down long enough for a game that reads the pad once a frame to see a quick tap. */
@RunWith(RobolectricTestRunner::class)
class GamepadMinimumHoldTest {
    private lateinit var view: InputControlsView
    private lateinit var state: GamepadState

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        view = InputControlsView(context)
        val profile = ControlsProfile(context, 1)
        view.setProfile(profile)
        state = profile.gamepadState
    }

    private val aPressed get() = state.isPressed(0)

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, MILLISECONDS)

    @Test
    fun `a quick tap stays down for the minimum press time`() {
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true)
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, false)
        assertTrue(aPressed)

        advance(GAMEPAD_MIN_PRESS_MS - 1L)
        assertTrue(aPressed)

        advance(1)
        assertFalse(aPressed)
    }

    @Test
    fun `a press held past the minimum releases at once`() {
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true)
        advance(GAMEPAD_MIN_PRESS_MS + 20L)

        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, false)
        assertFalse(aPressed)
    }

    @Test
    fun `pressing again before a held-back release keeps the button down`() {
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true)
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, false)
        advance(40)
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true)

        advance(GAMEPAD_MIN_PRESS_MS * 2L)
        assertTrue(aPressed)

        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, false)
        assertFalse(aPressed)
    }

    @Test
    fun `stick bindings aren't held back`() {
        view.handleInputEvent(Binding.GAMEPAD_LEFT_THUMB_RIGHT, true, 1f)
        assertEquals(1f, state.thumbLX, 0f)
        view.handleInputEvent(Binding.GAMEPAD_LEFT_THUMB_RIGHT, false, 0f)
        assertEquals(0f, state.thumbLX, 0f)
    }

    @Test
    fun `cancelling touch input sends held-back releases at once`() {
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true)
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, false)
        assertTrue(aPressed)

        view.setEditMode(true)
        assertFalse(aPressed)
    }

    @Test
    fun `a trigger chord presses the trigger first and releases it last`() {
        val chord = BindingCombo.fromBindings(listOf(Binding.GAMEPAD_BUTTON_L2, Binding.GAMEPAD_BUTTON_A))
        val l2Pressed = { state.isPressed(ExternalController.IDX_BUTTON_L2.toInt()) }

        view.handleInputEvent(chord, true)
        assertTrue(l2Pressed())
        assertFalse(aPressed)

        advance(GAMEPAD_MODIFIER_LEAD_MS.toLong())
        assertTrue(aPressed)

        // A tap: released as soon as A went down. A still lasts the minimum, and LT outlasts it.
        view.handleInputEvent(chord, false)
        assertTrue(aPressed)
        assertTrue(l2Pressed())

        advance(GAMEPAD_MIN_PRESS_MS.toLong())
        assertFalse(aPressed)
        assertTrue(l2Pressed())

        advance(GAMEPAD_MODIFIER_LEAD_MS.toLong())
        assertFalse(l2Pressed())
    }

    @Test
    fun `a chord released before its button went down still sends the whole chord`() {
        val chord = BindingCombo.fromBindings(listOf(Binding.GAMEPAD_BUTTON_R1, Binding.GAMEPAD_BUTTON_Y))
        val r1Pressed = { state.isPressed(Binding.GAMEPAD_BUTTON_R1.ordinal - Binding.GAMEPAD_BUTTON_A.ordinal) }
        val yPressed = { state.isPressed(Binding.GAMEPAD_BUTTON_Y.ordinal - Binding.GAMEPAD_BUTTON_A.ordinal) }

        view.handleInputEvent(chord, true)
        view.handleInputEvent(chord, false)
        assertTrue(r1Pressed())
        assertFalse(yPressed())

        advance(GAMEPAD_MODIFIER_LEAD_MS.toLong())
        assertTrue(yPressed())

        advance((GAMEPAD_MIN_PRESS_MS + GAMEPAD_MODIFIER_LEAD_MS).toLong())
        assertFalse(yPressed())
        assertFalse(r1Pressed())
    }
}
