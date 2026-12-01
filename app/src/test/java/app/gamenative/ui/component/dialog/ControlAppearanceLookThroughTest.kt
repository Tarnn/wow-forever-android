package app.gamenative.ui.component.dialog

import com.winlator.inputcontrols.ControlElement
import org.junit.Assert.assertNull
import org.junit.Test

class ControlAppearanceLookThroughTest {
    @Test
    fun `copying a legacy appearance preserves its unset look-through`() {
        val source = ControlElement(null).apply {
            lookThroughSetting = null
        }
        val target = ControlElement(null).apply {
            lookThroughSetting = true
        }

        ControlAppearance.capture(source).applyTo(target)

        assertNull(target.lookThroughSetting)
    }
}
