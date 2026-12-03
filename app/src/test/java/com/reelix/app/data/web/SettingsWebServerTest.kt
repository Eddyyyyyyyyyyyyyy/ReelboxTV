package com.reelix.app.data.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsWebServerTest {

    @Test
    fun `表单提交脚本应使用 getAttribute 读取 action，避免被 name=action 隐藏字段遮蔽`() {
        val server = SettingsWebServer()
        val html = server.renderPage(
            ServerSnapshot(
                version = "0.3.74",
                deviceLabel = "Reelbox 设置",
                accessInfo = "http://192.168.1.10:8989",
                groups = listOf(
                    ServerGroup("library", "片库连接", fields = emptyList()),
                    ServerGroup("tvbox", "在线源 · 订阅", fields = emptyList()),
                ),
            ),
        )

        assertFalse(html.contains("fetch(subscriptionForm.action"))
        assertFalse(html.contains("fetch(form.action"))
        assertTrue(html.contains("subscriptionForm.getAttribute('action')"))
        assertTrue(html.contains("form.getAttribute('action')"))
    }
}
