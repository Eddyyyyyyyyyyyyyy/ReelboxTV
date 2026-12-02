package com.reelix.app.ui.screen.player

import androidx.media3.common.Player

const val WATCHDOG_INITIAL_GRACE_MS = 12_000L
const val WATCHDOG_STEP_MS = 2_000L
const val WATCHDOG_MAX_GRACE_MS = 28_000L

enum class WatchdogVerdict {
    /** 已正常渲染首帧或播放推进，看门狗结束观察 */
    PASS,
    /** 正在拉流或缓冲推进中，继续延长宽限期 */
    EXTEND,
    /** 连续无进展或超出最大宽限期，自动切换下一内核 */
    FAILOVER,
}

/**
 * 播放器起播看门狗纯判定：
 * - 用户在菜单里手动指定内核时，不再做超时强切；
 * - 首帧已渲染且状态就绪、或进度已推进时直接放行；
 * - 若仍在积极下载/缓冲/已读出时长，允许在 [maxGraceMs] 内分段续命，避免刚连上就被误切；
 * - 真正毫无进展或超过上限才触发自动兜底。
 */
fun evaluateEngineWatchdog(
    manualLocked: Boolean,
    firstFrameRendered: Boolean,
    playbackState: Int,
    currentPositionMs: Long,
    bufferedPositionMs: Long,
    previousBufferedPositionMs: Long,
    durationMs: Long,
    networkBps: Long,
    elapsedMs: Long,
    initialGraceMs: Long = WATCHDOG_INITIAL_GRACE_MS,
    maxGraceMs: Long = WATCHDOG_MAX_GRACE_MS,
): WatchdogVerdict {
    if (manualLocked) return WatchdogVerdict.PASS
    if (playbackState == Player.STATE_READY && (firstFrameRendered || currentPositionMs > 0L)) {
        return WatchdogVerdict.PASS
    }
    if (currentPositionMs > 0L) return WatchdogVerdict.PASS
    if (elapsedMs < initialGraceMs) return WatchdogVerdict.EXTEND
    if (elapsedMs >= maxGraceMs) return WatchdogVerdict.FAILOVER

    val hasActiveProgress = networkBps > 0L ||
        bufferedPositionMs > previousBufferedPositionMs ||
        durationMs > 0L
    return if (hasActiveProgress) WatchdogVerdict.EXTEND else WatchdogVerdict.FAILOVER
}
