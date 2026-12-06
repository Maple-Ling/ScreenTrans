package com.screentrans

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs

/**
 * 文字擦除：把截图里识别出的文字区域用「周围背景色」填掉，
 * 得到一张"没有原文字但其他都没变"的底图，再把译文画上去，
 * 视觉上就是原文被替换掉，而不是盖了一层白块。
 */
object Inpainter {

    /**
     * 擦掉所有文字框，返回新的 Bitmap（原图不改）。
     *
     * 两个关键细节（之前造成黑色条纹 / 分界线的原因）：
     *   1. 上下必须多扩一些：ML Kit 的 boundingBox 紧贴字形，
     *      抗锯齿边缘和 descender（g/y/p 下半截）会超出 1–3px，
     *      不扩就会留下字的残影 → 看起来像黑色条纹。
     *   2. 填充同时用「左右」和「上下」两个方向的插值再平均，
     *      只用左右会在相邻两块的边界处对不上 → 看到分界线。
     */
    fun erase(src: Bitmap, boxes: List<Rect>): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src

        val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
        val px = IntArray(w * h)
        out.getPixels(px, 0, w, 0, 0, w, h)

        for (r in boxes) {
            val padX = 3
            // 上下按字高的 18% 扩，限制 3–10px，盖住抗锯齿和 descender
            val padY = (r.height() * 0.18f).toInt().coerceIn(3, 10)

            val l = (r.left - padX).coerceIn(0, w - 1)
            val rr = (r.right + padX).coerceIn(0, w - 1)
            val t = (r.top - padY).coerceIn(0, h - 1)
            val b = (r.bottom + padY).coerceIn(0, h - 1)
            if (rr - l < 4 || b - t < 4) continue

            val bw = (rr - l).toFloat()
            if (bw < 1f) continue

            // 取擦除框「外围一圈」像素的主色作为背景色，整块填同一个色。
            //
            // 为什么不能采样左右边界像素：
            // 文字很长顶到框边时，边界处是字符的抗锯齿半透明像素，
            // 采它会得到偏灰的颜色（就是「硬件支持」那行出现灰底的原因）；
            // 而外围一圈大部分是真正的背景，统计主色能直接跳过这些杂色。
            // 整块单色也避免了渐变条和横向条带。
            val bg = dominantBorderColor(px, w, h, l, t, rr, b)
            for (y in t until b) {
                val row = y * w
                for (x in l until rr) px[row + x] = bg
            }
        }

        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * 取原文字的颜色：以框内亮度中位数为背景，取与背景反差最大的那部分像素的平均色。
     * 译文用这个颜色画，看起来就像原本的字换了个内容。
     */
    fun textColor(src: Bitmap, rect: Rect): Int {
        val l = rect.left.coerceIn(0, src.width - 1)
        val t = rect.top.coerceIn(0, src.height - 1)
        val w = rect.width().coerceAtMost(src.width - l)
        val h = rect.height().coerceAtMost(src.height - t)
        if (w <= 0 || h <= 0) return Color.BLACK

        val px = IntArray(w * h)
        src.getPixels(px, 0, w, l, t, w, h)

        val lums = IntArray(px.size) { lum(px[it]) }
        val sortedLum = lums.clone()
        sortedLum.sort()
        val bgLum = sortedLum[sortedLum.size / 2]

        val idx = (0 until px.size).sortedByDescending { abs(lums[it] - bgLum) }
        val take = (px.size * 0.12f).toInt().coerceIn(1, px.size)

        var sr = 0L; var sg = 0L; var sb = 0L; var n = 0
        for (i in 0 until take) {
            val c = px[idx[i]]
            sr += (c shr 16) and 0xFF
            sg += (c shr 8) and 0xFF
            sb += c and 0xFF
            n++
        }
        var color = Color.rgb((sr / n).toInt(), (sg / n).toInt(), (sb / n).toInt())

        // 对比度保护：和背景太接近就退化成黑/白，保证可读
        val contrast = kotlin.math.abs(lum(color) - bgLum)
        if (contrast < 60) {
            color = if (bgLum > 140) Color.BLACK else Color.WHITE
        }
        return color
    }

    // ---------------------------------------------------------------- 工具
    private fun lerp(a: Int, b: Int, f: Float): Int {
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar + (br - ar) * f).toInt()
        val g = (ag + (bg - ag) * f).toInt()
        val bl = (ab + (bb - ab) * f).toInt()
        return Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), bl.coerceIn(0, 255))
    }

    private fun average(a: Int, b: Int): Int {
        val r = (((a shr 16) and 0xFF) + ((b shr 16) and 0xFF)) / 2
        val g = (((a shr 8) and 0xFF) + ((b shr 8) and 0xFF)) / 2
        val bl = ((a and 0xFF) + (b and 0xFF)) / 2
        return Color.rgb(r, g, bl)
    }

    /** 取某一列在 y 上下 radius 行内的平均色，用来平滑掉抗锯齿杂色 */
    private fun colAvg(px: IntArray, w: Int, h: Int, x: Int, y: Int, radius: Int): Int {
        val cx = x.coerceIn(0, w - 1)
        var sr = 0
        var sg = 0
        var sb = 0
        var n = 0
        for (yy in (y - radius)..(y + radius)) {
            if (yy < 0 || yy >= h) continue
            val c = px[yy * w + cx]
            sr += (c shr 16) and 0xFF
            sg += (c shr 8) and 0xFF
            sb += c and 0xFF
            n++
        }
        if (n == 0) return px[y.coerceIn(0, h - 1) * w + cx]
        return Color.rgb(sr / n, sg / n, sb / n)
    }

    /**
     * 取擦除框外围一圈像素的代表色（分通道取中位数）。
     * 外围大部分是真实背景，中位数就是背景色；
     * 少数字形抗锯齿杂色影响不到中位数。
     */
    private fun dominantBorderColor(
        px: IntArray, w: Int, h: Int,
        l: Int, t: Int, rr: Int, b: Int
    ): Int {
        val rs = ArrayList<Int>(512)
        val gs = ArrayList<Int>(512)
        val bs = ArrayList<Int>(512)

        fun add(x: Int, y: Int) {
            if (x < 0 || x >= w || y < 0 || y >= h) return
            val c = px[y * w + x]
            rs.add((c shr 16) and 0xFF)
            gs.add((c shr 8) and 0xFF)
            bs.add(c and 0xFF)
        }

        // 上下边框
        for (x in l..rr) {
            add(x, t - 1)
            add(x, b + 1)
        }
        // 左右边框
        for (y in t..b) {
            add(l - 1, y)
            add(rr + 1, y)
        }

        if (rs.isEmpty()) {
            return px[t.coerceIn(0, h - 1) * w + l.coerceIn(0, w - 1)]
        }
        rs.sort()
        gs.sort()
        bs.sort()
        val mid = rs.size / 2
        return Color.rgb(rs[mid], gs[mid], bs[mid])
    }

    private fun lum(c: Int): Int =
        (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
}
