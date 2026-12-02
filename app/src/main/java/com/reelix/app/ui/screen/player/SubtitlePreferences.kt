package com.reelix.app.ui.screen.player

import java.util.Locale
import kotlin.math.roundToInt

const val SUBTITLE_SIZE_MIN = 16
const val SUBTITLE_SIZE_MAX = 52
const val SUBTITLE_SIZE_DEFAULT = 28
const val SUBTITLE_SIZE_STEP = 2

const val SUBTITLE_DELAY_MIN_MS = -30_000L
const val SUBTITLE_DELAY_MAX_MS = 30_000L
const val SUBTITLE_DELAY_STEP_MS = 500L

/** 选中「关闭字幕」时各内核传入的 key（包括 `"off"`、空串与 `null`）。 */
fun isSubtitleDisabledKey(key: String?): Boolean = key.isNullOrBlank() || key == "off"

fun clampSubtitleSize(size: Int): Int = size.coerceIn(SUBTITLE_SIZE_MIN, SUBTITLE_SIZE_MAX)

fun stepSubtitleSize(current: Int, deltaSteps: Int): Int =
    clampSubtitleSize(current + deltaSteps * SUBTITLE_SIZE_STEP)

/** Media3 SubtitleView 默认比例字号为 0.0533f，按 28 号为基准等比缩放。 */
fun exoSubtitleFractionalSize(size: Int): Float =
    0.0533f * (clampSubtitleSize(size).toFloat() / SUBTITLE_SIZE_DEFAULT)

/** LibVLC `--sub-text-scale` 接收百分比整数（100 为默认大小）。 */
fun vlcSubtitleTextScalePercent(size: Int): Int =
    ((clampSubtitleSize(size) * 100f) / SUBTITLE_SIZE_DEFAULT).roundToInt().coerceIn(50, 200)

fun stepSubtitleDelayMs(currentMs: Long, deltaSteps: Int): Long =
    (currentMs + deltaSteps * SUBTITLE_DELAY_STEP_MS).coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)

fun formatSubtitleDelaySeconds(delayMs: Long): String {
    val sec = delayMs / 1000.0
    return when {
        delayMs > 0L -> String.format(Locale.US, "+%.1fs", sec)
        delayMs < 0L -> String.format(Locale.US, "%.1fs", sec)
        else -> "0.0s"
    }
}
