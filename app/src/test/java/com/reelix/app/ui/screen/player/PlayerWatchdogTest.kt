package com.reelix.app.ui.screen.player

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerWatchdogTest {

    @Test
    fun `首帧已渲染或进度已推进时判定为通过`() {
        assertEquals(
            WatchdogVerdict.PASS,
            evaluateEngineWatchdog(
                manualLocked = false,
                firstFrameRendered = true,
                playbackState = Player.STATE_READY,
                currentPositionMs = 0L,
                bufferedPositionMs = 0L,
                previousBufferedPositionMs = 0L,
                durationMs = 0L,
                networkBps = 0L,
                elapsedMs = 12_000L,
            ),
        )
        assertEquals(
            WatchdogVerdict.PASS,
            evaluateEngineWatchdog(
                manualLocked = false,
                firstFrameRendered = false,
                playbackState = Player.STATE_READY,
                currentPositionMs = 1_200L,
                bufferedPositionMs = 5_000L,
                previousBufferedPositionMs = 0L,
                durationMs = 600_000L,
                networkBps = 0L,
                elapsedMs = 12_000L,
            ),
        )
    }

    @Test
    fun `初始宽限期满但正在下载或缓冲有进展时续期等待而不误切`() {
        assertEquals(
            WatchdogVerdict.EXTEND,
            evaluateEngineWatchdog(
                manualLocked = false,
                firstFrameRendered = false,
                playbackState = Player.STATE_BUFFERING,
                currentPositionMs = 0L,
                bufferedPositionMs = 3_000L,
                previousBufferedPositionMs = 1_000L,
                durationMs = 600_000L,
                networkBps = 512_000L,
                elapsedMs = 12_000L,
            ),
        )
    }

    @Test
    fun `初始宽限期满且无网速无缓冲无时长时立即切换下一内核`() {
        assertEquals(
            WatchdogVerdict.FAILOVER,
            evaluateEngineWatchdog(
                manualLocked = false,
                firstFrameRendered = false,
                playbackState = Player.STATE_BUFFERING,
                currentPositionMs = 0L,
                bufferedPositionMs = 0L,
                previousBufferedPositionMs = 0L,
                durationMs = 0L,
                networkBps = 0L,
                elapsedMs = 12_000L,
            ),
        )
    }

    @Test
    fun `超过最大宽限上限仍未出画面且进度为 0 时触发切换`() {
        assertEquals(
            WatchdogVerdict.FAILOVER,
            evaluateEngineWatchdog(
                manualLocked = false,
                firstFrameRendered = false,
                playbackState = Player.STATE_BUFFERING,
                currentPositionMs = 0L,
                bufferedPositionMs = 10_000L,
                previousBufferedPositionMs = 8_000L,
                durationMs = 600_000L,
                networkBps = 256_000L,
                elapsedMs = 28_000L,
            ),
        )
    }

    @Test
    fun `用户手动指定内核后不再触发看门狗自动切走`() {
        assertEquals(
            WatchdogVerdict.PASS,
            evaluateEngineWatchdog(
                manualLocked = true,
                firstFrameRendered = false,
                playbackState = Player.STATE_BUFFERING,
                currentPositionMs = 0L,
                bufferedPositionMs = 0L,
                previousBufferedPositionMs = 0L,
                durationMs = 0L,
                networkBps = 0L,
                elapsedMs = 30_000L,
            ),
        )
    }
}
