package com.reelix.app.ui.screen.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 原生 View 版二维码，逐格绘制 BitMatrix，避免转 Bitmap 后的插值模糊。
 */
class QrCodeView(context: Context) : View(context) {
    private var currentData: String? = null
    private var matrix: BitMatrix? = null
    private val bgPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val fgPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }

    fun setData(data: String?) {
        val normalized = data?.trim().takeUnless { it.isNullOrBlank() }
        if (normalized == currentData) return
        currentData = normalized
        matrix = normalized?.let { text ->
            runCatching {
                val hints = mapOf(
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                    EncodeHintType.MARGIN to 1,
                    EncodeHintType.CHARACTER_SET to "UTF-8",
                )
                QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
            }.getOrNull()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val bitMatrix = matrix ?: return
        val cols = bitMatrix.width
        val rows = bitMatrix.height
        if (cols <= 0 || rows <= 0) return

        val cellW = w / cols
        val cellH = h / rows
        for (y in 0 until rows) {
            val top = y * cellH
            val bottom = top + cellH + 0.5f
            for (x in 0 until cols) {
                if (bitMatrix[x, y]) {
                    val left = x * cellW
                    canvas.drawRect(left, top, left + cellW + 0.5f, bottom, fgPaint)
                }
            }
        }
    }
}
