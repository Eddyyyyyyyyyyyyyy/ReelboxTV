package com.reelix.app.ui.component

import android.view.View

/**
 * 判断「焦点停留自动触发」是否应该执行：
 * 只有视图仍附着窗口、仍持有焦点、且当前尚未选中时才触发，
 * 避免快速扫过或数据刷新重绑焦点时重复触发。
 */
internal fun shouldTriggerFocusAutoSelect(
    attached: Boolean,
    hasFocus: Boolean,
    alreadySelected: Boolean,
): Boolean = attached && hasFocus && !alreadySelected

/**
 * 为筛选/分类控件提供统一的「焦点停留自动切换」防抖控制器：
 * 停留满 [delayMs] 且尚未选中时自动执行 [onSelect]；失焦、脱离窗口或主动点击时取消待执行任务。
 */
internal class FocusAutoSelectController(
    private val view: View,
    private val delayMs: Long,
    private val isAlreadySelected: () -> Boolean,
    private val onSelect: () -> Unit,
) {
    private val task = Runnable {
        if (shouldTriggerFocusAutoSelect(view.isAttachedToWindow, view.hasFocus(), isAlreadySelected())) {
            onSelect()
        }
    }

    init {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                cancel()
            }
        })
    }

    fun onFocusChanged(focused: Boolean) {
        view.removeCallbacks(task)
        if (focused && delayMs >= 0L && !isAlreadySelected()) {
            view.postDelayed(task, delayMs)
        }
    }

    fun cancel() {
        view.removeCallbacks(task)
    }
}
