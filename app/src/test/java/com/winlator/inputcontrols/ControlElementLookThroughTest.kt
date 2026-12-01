package com.winlator.inputcontrols

import org.junit.Assert.assertEquals
import org.junit.Test

class ControlElementLookThroughTest {
    @Test
    fun `new buttons explicitly disable look-through by default`() {
        val element = ControlElement(null)

        assertEquals(false, element.lookThroughSetting)
    }

    @Test
    fun `reset restores the explicit look-through default`() {
        val element = ControlElement(null)
        element.lookThroughSetting = true

        element.setType(ControlElement.Type.BUTTON)

        assertEquals(false, element.lookThroughSetting)
    }
}
