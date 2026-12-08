package com.reelix.app.ui.screen.library

/**
 * Pure sizing rules for the artwork rail and the enlarged preview.
 *
 * Keeping these out of the view makes the "two rows always fit" guarantee testable
 * without an Android runtime.
 */
internal data class ArtworkRailCellSize(
    val widthPx: Int,
    val heightPx: Int,
    val imageHeightPx: Int,
    val labelHeightPx: Int,
)

internal fun artworkRailCellSize(
    railHeightPx: Int,
    gapPx: Int,
    labelHeightPx: Int,
): ArtworkRailCellSize {
    val safeGap = gapPx.coerceAtLeast(0)
    val safeLabel = labelHeightPx.coerceAtLeast(0)
    val height = ((railHeightPx - safeGap) / 2).coerceAtLeast(safeLabel + 40)
    val imageHeight = (height - safeLabel).coerceAtLeast(40)
    val width = (imageHeight * 2 / 3).coerceAtLeast(40)
    return ArtworkRailCellSize(width, height, imageHeight, safeLabel)
}

/** 竖向多列海报网格：按可用宽度均分 [columns] 列并保持 2:3 海报比例。 */
internal fun artworkGridCellSize(
    gridWidthPx: Int,
    columns: Int = 4,
    gapPx: Int,
    labelHeightPx: Int,
): ArtworkRailCellSize {
    val safeCols = columns.coerceAtLeast(1)
    val safeGap = gapPx.coerceAtLeast(0)
    val safeLabel = labelHeightPx.coerceAtLeast(0)
    val width = ((gridWidthPx - safeGap * (safeCols - 1)) / safeCols).coerceAtLeast(40)
    val imageHeight = (width * 3 / 2).coerceAtLeast(40)
    return ArtworkRailCellSize(width, imageHeight + safeLabel, imageHeight, safeLabel)
}

/**
 * 常规浏览态右侧上下预览区（上海报 2:3、下横图 16:9）：
 * 按可用高度和宽度自适应分配，保证海报和横图都能完整显示且不被裁切。
 */
internal fun artworkCompactStackPreviewSize(
    availableWidthPx: Int,
    availableHeightPx: Int,
    gapPx: Int,
): ArtworkLargePreviewSize {
    val safeGap = gapPx.coerceAtLeast(0)
    val usableH = (availableHeightPx - safeGap).coerceAtLeast(120)
    var portraitH = (usableH * 0.52f).toInt().coerceAtLeast(60)
    var portraitW = (portraitH * 2 / 3).coerceAtLeast(40)
    if (portraitW > availableWidthPx) {
        portraitW = availableWidthPx.coerceAtLeast(40)
        portraitH = (portraitW * 3 / 2).coerceAtLeast(60)
    }
    var landscapeH = (usableH - portraitH).coerceAtLeast(45)
    var landscapeW = (landscapeH * 16 / 9).coerceAtLeast(80)
    if (landscapeW > availableWidthPx) {
        landscapeW = availableWidthPx.coerceAtLeast(80)
        landscapeH = (landscapeW * 9 / 16).coerceAtLeast(45)
    }
    return ArtworkLargePreviewSize(
        portraitWidthPx = portraitW,
        portraitHeightPx = portraitH,
        landscapeWidthPx = landscapeW,
        landscapeHeightPx = landscapeH,
        columnWidthPx = maxOf(portraitW, landscapeW),
    )
}

internal data class ArtworkLargePreviewSize(
    val portraitWidthPx: Int,
    val portraitHeightPx: Int,
    val landscapeWidthPx: Int,
    val landscapeHeightPx: Int,
    val columnWidthPx: Int,
)

internal fun artworkLargePreviewSize(
    mainWidthPx: Int,
    mainHeightPx: Int,
    textHeightPx: Int,
    gapPx: Int,
    maxColumnRatio: Float = 0.58f,
): ArtworkLargePreviewSize {
    val safeGap = gapPx.coerceAtLeast(0)
    val availableHeight = (mainHeightPx - textHeightPx - safeGap).coerceAtLeast(120)
    var portraitHeight = availableHeight
    var portraitWidth = (portraitHeight * 2 / 3).coerceAtLeast(40)
    var landscapeWidth = (portraitWidth * 3 / 2).coerceAtLeast(40)
    var landscapeHeight = (landscapeWidth * 9 / 16).coerceAtLeast(40)
    if (landscapeHeight > availableHeight) {
        landscapeHeight = availableHeight
        landscapeWidth = (landscapeHeight * 16 / 9).coerceAtLeast(40)
    }
    var columnWidth = portraitWidth + safeGap + landscapeWidth
    val maxColumnWidth = (mainWidthPx * maxColumnRatio).toInt()
    if (maxColumnWidth > 0 && columnWidth > maxColumnWidth) {
        val scale = maxColumnWidth.toFloat() / columnWidth
        portraitWidth = (portraitWidth * scale).toInt().coerceAtLeast(40)
        portraitHeight = (portraitWidth * 3 / 2).coerceAtLeast(40)
        landscapeWidth = (landscapeWidth * scale).toInt().coerceAtLeast(40)
        landscapeHeight = (landscapeWidth * 9 / 16).coerceAtLeast(40)
        columnWidth = portraitWidth + safeGap + landscapeWidth
    }
    return ArtworkLargePreviewSize(
        portraitWidthPx = portraitWidth,
        portraitHeightPx = portraitHeight,
        landscapeWidthPx = landscapeWidth,
        landscapeHeightPx = landscapeHeight,
        columnWidthPx = columnWidth,
    )
}
