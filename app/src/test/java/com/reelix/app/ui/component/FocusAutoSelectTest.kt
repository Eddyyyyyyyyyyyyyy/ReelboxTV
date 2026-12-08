package com.reelix.app.ui.component

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusAutoSelectTest {

    @Test
    fun `仅当附着窗口、持有焦点且未选中时触发自动切换`() {
        assertTrue(
            shouldTriggerFocusAutoSelect(
                attached = true,
                hasFocus = true,
                alreadySelected = false,
            ),
        )
    }

    @Test
    fun `已选中、失去焦点或已脱离窗口时不触发`() {
        assertFalse(shouldTriggerFocusAutoSelect(attached = true, hasFocus = true, alreadySelected = true))
        assertFalse(shouldTriggerFocusAutoSelect(attached = true, hasFocus = false, alreadySelected = false))
        assertFalse(shouldTriggerFocusAutoSelect(attached = false, hasFocus = true, alreadySelected = false))
    }
}
