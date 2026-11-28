package com.reelix.app.ui.screen.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeEmptyStateTest {

    @Test
    fun `无片库且无订阅源时返回首次扫码引导态`() {
        assertEquals(
            HomeEmptyMode.NEEDS_SETUP,
            resolveHomeEmptyMode(
                hasHistory = false,
                initialLoading = false,
                deleteMode = false,
                hasConfiguredSources = false,
            ),
        )
    }

    @Test
    fun `已配置源但无历史时返回空历史态`() {
        assertEquals(
            HomeEmptyMode.NO_HISTORY,
            resolveHomeEmptyMode(
                hasHistory = false,
                initialLoading = false,
                deleteMode = false,
                hasConfiguredSources = true,
            ),
        )
    }

    @Test
    fun `删除模式和首次加载优先级高于引导态`() {
        assertEquals(
            HomeEmptyMode.DELETE_EMPTY,
            resolveHomeEmptyMode(
                hasHistory = false,
                initialLoading = true,
                deleteMode = true,
                hasConfiguredSources = false,
            ),
        )
        assertEquals(
            HomeEmptyMode.LOADING,
            resolveHomeEmptyMode(
                hasHistory = false,
                initialLoading = true,
                deleteMode = false,
                hasConfiguredSources = false,
            ),
        )
    }

    @Test
    fun `片库和订阅源都为空或未启用时判定为未配置`() {
        assertFalse(
            hasAnyMediaSourceConfigured(
                tvboxConfigUrl = "   ",
                alistEnabled = true,
                alistUrl = "",
                webdavEnabled = false,
                webdavUrl = "http://nas:5244/dav",
                embyEnabled = false,
                embyUrl = "http://nas:8096",
                onlineSiteCount = 0,
                libraryItemCount = 0,
            ),
        )
    }

    @Test
    fun `任意在线订阅或已启用片库有地址即判定为已配置`() {
        assertTrue(
            hasAnyMediaSourceConfigured(
                tvboxConfigUrl = "https://example.com/tv.json",
                alistEnabled = false,
                alistUrl = "",
                webdavEnabled = false,
                webdavUrl = "",
                embyEnabled = false,
                embyUrl = "",
            ),
        )
        assertTrue(
            hasAnyMediaSourceConfigured(
                tvboxConfigUrl = "",
                alistEnabled = false,
                alistUrl = "",
                webdavEnabled = true,
                webdavUrl = "http://192.168.1.10:5244/dav",
                embyEnabled = false,
                embyUrl = "",
            ),
        )
        assertTrue(
            hasAnyMediaSourceConfigured(
                tvboxConfigUrl = "",
                alistEnabled = false,
                alistUrl = "",
                webdavEnabled = false,
                webdavUrl = "",
                embyEnabled = false,
                embyUrl = "",
                onlineSiteCount = 1,
                libraryItemCount = 0,
            ),
        )
    }
}
