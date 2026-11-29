package app.gamenative.ui.screen.xserver

import android.os.Build
import android.view.InputDevice
import android.view.View

/**
 * Asks Android to deliver controller stick and trigger events to the game as they arrive, instead of batching them
 * until the next frame (up to a frame of extra latency at 60 Hz).
 *
 * Android batches motion events per window and dispatches them unbuffered when the focused view has asked for their
 * source class, so this is set on each view that holds focus while the game runs; it applies while one of them is
 * focused. It takes a source class: [InputDevice.SOURCE_CLASS_JOYSTICK] covers SOURCE_JOYSTICK (sticks, triggers,
 * a d-pad hat). Gamepad buttons arrive as key events, which Android never batches. Needs Android 11; does nothing
 * on Android 10.
 */
internal fun requestUnbufferedControllerInput(vararg views: View?) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    for (view in views) view?.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_JOYSTICK)
}
