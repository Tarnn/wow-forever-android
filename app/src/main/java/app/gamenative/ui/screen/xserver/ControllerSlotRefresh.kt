package app.gamenative.ui.screen.xserver

import com.winlator.inputcontrols.ControllerManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Calls [onSlotsChanged] through [post] whenever [controllerManager] changes a player slot, until the returned function
 * is called; a callback already posted then does nothing.
 *
 * When Android reconnects a controller under a new device id, ControllerManager assigns it to a slot only after its
 * settle delay. The game screen refreshes WinHandler right away from the input-device callback, before that assignment
 * exists, so without this Wine kept Player 1 disconnected until the next input-device event.
 *
 * From butilly's GameNative PR #2175 (https://github.com/utkarshdalal/GameNative/pull/2175), with the review's
 * suggestion to drop callbacks posted before disposal.
 */
internal fun refreshOnControllerSlotChanges(
    controllerManager: ControllerManager,
    post: (Runnable) -> Unit,
    onSlotsChanged: () -> Unit,
): () -> Unit {
    val active = AtomicBoolean(true)
    val listener = ControllerManager.OnSlotsChangedListener {
        post(Runnable { if (active.get()) onSlotsChanged() })
    }
    controllerManager.addOnSlotsChangedListener(listener)
    return {
        active.set(false)
        controllerManager.removeOnSlotsChangedListener(listener)
    }
}
