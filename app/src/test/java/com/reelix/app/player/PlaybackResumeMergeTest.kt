package com.reelix.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResumeMergeTest {

    @Test
    fun `切到 VLC 兜底时若旧内核进度为 0 应保留尚未消费的 pendingSeekMs`() {
        val merged = mergePendingResume(
            previous = null,
            current = PlaybackResume(positionMs = 0L, playWhenReady = true, audio = null),
            pendingSeekMs = 125_000L,
        )
        assertEquals(125_000L, merged?.positionMs)
        assertEquals(true, merged?.playWhenReady)
    }

    @Test
    fun `旧内核已有真实播放进度时优先保留真实进度而非旧的 pendingSeekMs`() {
        val merged = mergePendingResume(
            previous = null,
            current = PlaybackResume(positionMs = 300_000L, playWhenReady = true, audio = null),
            pendingSeekMs = 125_000L,
        )
        assertEquals(300_000L, merged?.positionMs)
    }

    @Test
    fun `VLC 尚未拿到有效时长或不可 seek 时应延迟消费续播点`() {
        assertNull(resolveVlcPendingSeekTarget(pendingMs = 90_000L, seekable = false, durationMs = 600_000L, currentMs = 0L))
        assertNull(resolveVlcPendingSeekTarget(pendingMs = 90_000L, seekable = true, durationMs = 0L, currentMs = 0L))
    }

    @Test
    fun `VLC 就绪且当前位置落后续播点时应返回钳制后的 seek 目标`() {
        val target = resolveVlcPendingSeekTarget(pendingMs = 598_000L, seekable = true, durationMs = 600_000L, currentMs = 500L)
        assertEquals(595_000L, target)
    }

    @Test
    fun `VLC 通过 start-time 已落在续播点附近时无需重复 seek`() {
        assertFalse(shouldSeekToResumePosition(currentPositionMs = 124_500L, targetPositionMs = 125_000L))
        assertTrue(shouldSeekToResumePosition(currentPositionMs = 0L, targetPositionMs = 125_000L))
    }
}
