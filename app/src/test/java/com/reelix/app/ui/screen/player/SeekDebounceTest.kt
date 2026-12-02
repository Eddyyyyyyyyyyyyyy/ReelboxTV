package com.reelix.app.ui.screen.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeekDebounceTest {

    @Test
    fun `连续快进时应基于 pendingTargetMs 累加而不是重复从当前播放位置起算`() {
        val first = accumulateSeekTarget(
            pendingTargetMs = null,
            currentPositionMs = 60_000L,
            durationMs = 600_000L,
            direction = 1,
            stepMs = 10_000L,
        )
        assertEquals(70_000L, first)

        val second = accumulateSeekTarget(
            pendingTargetMs = first,
            currentPositionMs = 60_000L,
            durationMs = 600_000L,
            direction = 1,
            stepMs = 10_000L,
        )
        assertEquals(80_000L, second)
    }

    @Test
    fun `快退和快进边界钳制在 0 到总时长之间`() {
        assertEquals(
            0L,
            accumulateSeekTarget(
                pendingTargetMs = 5_000L,
                currentPositionMs = 5_000L,
                durationMs = 600_000L,
                direction = -1,
                stepMs = 10_000L,
            ),
        )
        assertEquals(
            600_000L,
            accumulateSeekTarget(
                pendingTargetMs = 595_000L,
                currentPositionMs = 595_000L,
                durationMs = 600_000L,
                direction = 1,
                stepMs = 10_000L,
            ),
        )
    }

    @Test
    fun `无效总时长或方向为 0 时返回 null`() {
        assertNull(accumulateSeekTarget(null, 10_000L, 0L, 1, 10_000L))
        assertNull(accumulateSeekTarget(null, 10_000L, 600_000L, 0, 10_000L))
    }
}
