package com.screentrans

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View

data class RenderItem(val box: Rect, val text: String, val color: Int)

/**
 * 「截图替换」式覆盖层：
 *   1. 整屏铺一张"文字已被擦除、其余完全没变"的截图
 *   2. 在原文字的位置上直接画译文（不画任何底衬、不加蒙版）
 *   3. 点任意处关闭，恢复真实屏幕
 */
class OverlayView(context: Context) : View(context) {

    var background: Bitmap? = null
    var items: List<RenderItem> = emptyList()
    var onClose: (() -> Unit)? = null

    private val dm = resources.displayMetrics
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val minSize = 8f * dm.scaledDensity

    override fun onDraw(canvas: Canvas) {
        val bg = background
        if (bg != null && !bg.isRecycled) {
            // 1:1 绘制，View 尺寸即截图像素尺寸
            canvas.drawBitmap(bg, 0f, 0f, bmpPaint)
        }

        for (item in items) {
            if (item.text.isBlank()) continue
            drawReplaced(canvas, item)
        }
    }

    /** 让译文尽量占满原文字框：从原字号往下缩，直到高度塞得进去 */
    private fun drawReplaced(canvas: Canvas, item: RenderItem) {
        val box = item.box
        if (box.width() <= 0 || box.height() <= 0) return

        tp.color = item.color
        val targetW = box.width().coerceAtLeast(24)
        val targetH = box.height()

        var size = targetH * 0.92f
        var layout = build(item.text, size, targetW)
        var guard = 0
        while (layout.height > targetH * 1.05f && size > minSize && guard++ < 14) {
            size *= 0.9f
            layout = build(item.text, size, targetW)
        }
        // 横向放不下时继续缩
        guard = 0
        while (layout.width > targetW * 1.02f && size > minSize && guard++ < 14) {
            size *= 0.88f
            layout = build(item.text, size, targetW)
        }

        canvas.save()
        // 垂直居中原文字位置，避免擦除区上下露出空白
        val dy = box.top + (targetH - layout.height) / 2f
        canvas.translate(box.left.toFloat(), dy)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun build(text: String, sizePx: Float, widthPx: Int): StaticLayout {
        tp.textSize = sizePx
        return StaticLayout.Builder
            .obtain(text, 0, text.length, tp, widthPx)
            .setLineSpacing(0f, 1.0f)
            .setIncludePad(false)
            .setBreakStrategy(StaticLayout.BREAK_STRATEGY_SIMPLE)
            .build()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) onClose?.invoke()
        return true
    }
}
