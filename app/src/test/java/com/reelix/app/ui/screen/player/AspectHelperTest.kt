package com.reelix.app.ui.screen.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AspectHelperTest {

    @Test
    fun `Exo 原始模式对小于屏幕的 720x480 视频在 1080p 下缩回 1比1 像素`() {
        val scale = AspectHelper.exoOriginalRelativeScale(
            videoWidth = 720,
            videoHeight = 480,
            viewWidth = 1920,
            viewHeight = 1080,
        )
        // FIT 下 720x480 会被放大 1080/480 = 2.25 倍，原始模式需乘 1/2.25 回到 1:1
        assertEquals(480f / 1080f, scale, 0.0001f)
    }

    @Test
    fun `Exo 原始模式对大于屏幕的 4K 视频在 1080p 下保持等比缩小不裁切`() {
        val scale = AspectHelper.exoOriginalRelativeScale(
            videoWidth = 3840,
            videoHeight = 2160,
            viewWidth = 1920,
            viewHeight = 1080,
        )
        assertEquals(1f, scale, 0.0001f)
    }

    @Test
    fun `系统播放器 原始模式对 720x480 返回 1比1 视口比例`() {
        val (sx, sy) = AspectHelper.systemScaleFor(
            mode = AspectMode.ORIGINAL,
            videoWidth = 720,
            videoHeight = 480,
            viewWidth = 1920,
            viewHeight = 1080,
        )
        assertEquals(720f / 1920f, sx, 0.0001f)
        assertEquals(480f / 1080f, sy, 0.0001f)
    }

    @Test
    fun `系统播放器 原始模式对 4K 视频在 1080p 下不超出屏幕`() {
        val (sx, sy) = AspectHelper.systemScaleFor(
            mode = AspectMode.ORIGINAL,
            videoWidth = 3840,
            videoHeight = 2160,
            viewWidth = 1920,
            viewHeight = 1080,
        )
        assertEquals(1f, sx, 0.0001f)
        assertEquals(1f, sy, 0.0001f)
    }
}
