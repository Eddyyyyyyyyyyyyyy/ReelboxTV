package com.reelix.app.data.web

/**
 * 局域网设置服务只在需要展示二维码的页面开启，其余时间关闭以缩小暴露面。
 */
fun shouldRunSettingsWebServer(
    showSettings: Boolean,
    isHomeSetupVisible: Boolean,
): Boolean = showSettings || isHomeSetupVisible
