package com.reelix.app.ui.screen.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlePreferencesTest {

    @Test
    fun `关闭字幕 key 判定涵盖 null、空串与 off`() {
        assertTrue(isSubtitleDisabledKey(null))
        assertTrue(isSubtitleDisabledKey(""))
        assertTrue(isSubtitleDisabledKey("off"))
        assertFalse(isSubtitleDisabledKey("exo-text:0:0"))
        assertFalse(isSubtitleDisabledKey("vlc-spu:2"))
    }

    @Test
    fun `字幕字号按 2 步进并在 16 到 52 之间钳制`() {
        assertEquals(30, stepSubtitleSize(28, 1))
        assertEquals(26, stepSubtitleSize(28, -1))
        assertEquals(16, stepSubtitleSize(16, -1))
        assertEquals(52, stepSubtitleSize(52, 1))
    }

    @Test
    fun `Exo 与 VLC 字幕缩放换算符合默认基准`() {
        assertEquals(0.0533f, exoSubtitleFractionalSize(28), 0.0001f)
        assertTrue(exoSubtitleFractionalSize(52) > exoSubtitleFractionalSize(28))
        assertTrue(exoSubtitleFractionalSize(16) < exoSubtitleFractionalSize(28))

        assertEquals(100, vlcSubtitleTextScalePercent(28))
        assertEquals(57, vlcSubtitleTextScalePercent(16))
        assertEquals(186, vlcSubtitleTextScalePercent(52))
    }

    @Test
    fun `字幕时间偏移按 0_5 秒步进并在正负 30 秒之间钳制并格式化`() {
        assertEquals(500L, stepSubtitleDelayMs(0L, 1))
        assertEquals(-500L, stepSubtitleDelayMs(0L, -1))
        assertEquals(30_000L, stepSubtitleDelayMs(30_000L, 1))
        assertEquals(-30_000L, stepSubtitleDelayMs(-30_000L, -1))

        assertEquals("0.0s", formatSubtitleDelaySeconds(0L))
        assertEquals("+0.5s", formatSubtitleDelaySeconds(500L))
        assertEquals("-1.5s", formatSubtitleDelaySeconds(-1500L))
    }
}
