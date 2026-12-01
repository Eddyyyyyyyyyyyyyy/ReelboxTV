package com.reelix.app.data.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsWebServerPolicyTest {

    @Test
    fun `打开设置页时应开启局域网设置服务`() {
        assertTrue(
            shouldRunSettingsWebServer(
                showSettings = true,
                isHomeSetupVisible = false,
            ),
        )
    }

    @Test
    fun `首页处于首次无源引导扫码态时应开启局域网设置服务`() {
        assertTrue(
            shouldRunSettingsWebServer(
                showSettings = false,
                isHomeSetupVisible = true,
            ),
        )
    }

    @Test
    fun `不在设置页且首页不在引导态时应关闭局域网设置服务`() {
        assertFalse(
            shouldRunSettingsWebServer(
                showSettings = false,
                isHomeSetupVisible = false,
            ),
        )
    }
}
