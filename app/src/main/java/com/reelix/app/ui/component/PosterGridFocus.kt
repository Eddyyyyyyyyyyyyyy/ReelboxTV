package com.reelix.app.ui.component

/**
 * 列表提交完成后是否应该把焦点放回网格。
 *
 * 两种来源必须分开看：
 * - [pendingFocus]：页面明确要求“恢复焦点”，只是当时列表还是空的。
 *   这是欠用户的债，跟自动抢焦点开关无关，列表一到就必须还。
 * - 自动抢焦点：只有 [autoFocusEnabled] 打开、且提交前网格确实有焦点时才做，
 *   用于数据刷新后把焦点留在同一张卡上，避免冷启动时把焦点从导航栏拽走。
 */
internal fun shouldFocusOnCommit(
    pendingFocus: Boolean,
    autoFocusEnabled: Boolean,
    hadFocus: Boolean,
    gridHasFocus: Boolean,
): Boolean = pendingFocus || (autoFocusEnabled && hadFocus && gridHasFocus)
