package com.reelix.app.ui.component

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterGridFocusTest {

    @Test
    fun `pending restore wins even when auto focus is off`() {
        // 搜索页/片库重建后列表还没提交就请求恢复焦点：autoFocus 默认 false，
        // 但这是用户欠的恢复请求，列表一到就必须消费。
        assertTrue(
            shouldFocusOnCommit(
                pendingFocus = true,
                autoFocusEnabled = false,
                hadFocus = false,
                gridHasFocus = false,
            )
        )
    }

    @Test
    fun `cold start does not steal focus from navigation`() {
        assertFalse(
            shouldFocusOnCommit(
                pendingFocus = false,
                autoFocusEnabled = false,
                hadFocus = true,
                gridHasFocus = true,
            )
        )
    }

    @Test
    fun `data refresh keeps focus only when grid still owns it`() {
        assertTrue(
            shouldFocusOnCommit(
                pendingFocus = false,
                autoFocusEnabled = true,
                hadFocus = true,
                gridHasFocus = true,
            )
        )
        assertFalse(
            shouldFocusOnCommit(
                pendingFocus = false,
                autoFocusEnabled = true,
                hadFocus = false,
                gridHasFocus = false,
            )
        )
    }
}
