package app.gamenative.ui.screen.xserver

import android.view.InputDevice
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class UnbufferedControllerInputTest {
    @Test
    fun `game views ask for unbuffered joystick events`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val views = listOf(View(context), View(context))

        requestUnbufferedControllerInput(views[0], null, views[1])

        for (view in views) {
            assertEquals(
                InputDevice.SOURCE_CLASS_JOYSTICK,
                ReflectionHelpers.getField<Int>(view, "mUnbufferedInputSource"),
            )
        }
    }
}
