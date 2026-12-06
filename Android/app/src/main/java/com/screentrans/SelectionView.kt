package com.screentrans

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View

/** 选区界面：拖动/缩放一个框，点「翻译此区域」后只翻框内内容 */
class SelectionView(context: Context) : View(context) {

    var onConfirm: ((Rect) -> Unit)? = null
    var onCancel: (() -> Unit)? = null

    private val dm = resources.displayMetrics
    private val box = RectF()
    private val startBox = RectF()

    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val clearPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * dm.density
        color = 0xFF2563EB.toInt()
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2563EB.toInt() }
    private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2563EB.toInt() }
    private val btnCancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF475569.toInt() }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 16f * dm.scaledDensity
        textAlign = Paint.Align.CENTER
    }

    private val btnOk = RectF()
    private val btnCancel = RectF()
    private val handle = 26f * dm.density

    private var touchMode = 0        // 0 无 / 1 移动 / 2 缩放 / 3 确认按钮 / 4 取消按钮
    private var downX = 0f
    private var downY = 0f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (box.isEmpty) box.set(w * 0.06f, h * 0.30f, w * 0.94f, h * 0.62f)
        val bw = 130f * dm.density
        val bh = 46f * dm.density
        val gap = 18f * dm.density
        val cy = h - bh - 64f * dm.density
        btnCancel.set(w / 2f - bw - gap / 2, cy, w / 2f - gap / 2, cy + bh)
        btnOk.set(w / 2f + gap / 2, cy, w / 2f + bw + gap / 2, cy + bh)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 框外压暗、框内保持透明（能看清要翻的内容）
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        canvas.drawRect(0f, 0f, w, h, dimPaint)
        canvas.drawRect(box, clearPaint)
        canvas.restoreToCount(layer)

        canvas.drawRect(box, linePaint)

        // 右下角缩放手柄
        canvas.drawRect(box.right - handle / 2, box.bottom - handle / 2,
            box.right + handle / 2, box.bottom + handle / 2, handlePaint)

        // 底部按钮
        val r = 12f * dm.density
        canvas.drawRoundRect(btnCancel, r, r, btnCancelPaint)
        canvas.drawRoundRect(btnOk, r, r, btnPaint)
        val by1 = btnOk.centerY() - (tp.descent() + tp.ascent()) / 2
        canvas.drawText("取消", btnCancel.centerX(), by1, tp)
        canvas.drawText("翻译此区域", btnOk.centerX(), by1, tp)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                startBox.set(box)
                touchMode = when {
                    btnOk.contains(e.x, e.y) -> 3
                    btnCancel.contains(e.x, e.y) -> 4
                    isNearHandle(e.x, e.y) -> 2
                    box.contains(e.x, e.y) -> 1
                    else -> 0
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                when (touchMode) {
                    1 -> {
                        box.set(startBox)
                        box.offset(dx, dy)
                        clampInside(width, height)
                    }
                    2 -> {
                        box.set(startBox)
                        box.right = (startBox.right + dx).coerceIn(box.left + 80f * dm.density, width.toFloat())
                        box.bottom = (startBox.bottom + dy).coerceIn(box.top + 60f * dm.density, height.toFloat())
                    }
                }
                if (touchMode == 1 || touchMode == 2) invalidate()
            }
            MotionEvent.ACTION_UP -> {
                when (touchMode) {
                    3 -> if (btnOk.contains(e.x, e.y)) onConfirm?.invoke(
                        Rect(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt())
                    )
                    4 -> if (btnCancel.contains(e.x, e.y)) onCancel?.invoke()
                }
                touchMode = 0
            }
        }
        return true
    }

    private fun isNearHandle(x: Float, y: Float): Boolean {
        val cx = box.right
        val cy = box.bottom
        return kotlin.math.abs(x - cx) <= handle && kotlin.math.abs(y - cy) <= handle
    }

    private fun clampInside(w: Int, h: Int) {
        val bw = box.width()
        val bh = box.height()
        var l = box.left
        var t = box.top
        if (l < 0) l = 0f
        if (t < 0) t = 0f
        if (l + bw > w) l = w - bw
        if (t + bh > h) t = h - bh
        box.left = l
        box.top = t
        box.right = l + bw
        box.bottom = t + bh
    }
}
