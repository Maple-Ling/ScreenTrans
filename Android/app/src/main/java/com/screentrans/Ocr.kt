package com.screentrans

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Line(val text: String, val box: Rect)
data class Para(var text: String, var box: Rect, var trans: String = "", val lines: MutableList<Line> = mutableListOf())

object Ocr {
    private val client by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val CJK = Regex("[\\u4e00-\\u9fff]")
    private val LATIN = Regex("[A-Za-z0-9]")
    private val LETTER = Regex("[A-Za-z]")
    private val MEANINGFUL = Regex("[A-Za-z\\u4e00-\\u9fff]")

    /** ML Kit 中文识别：bundled 模型，离线，直接给出文字和包围盒 */
    fun recognize(bitmap: Bitmap): List<Line> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = Tasks.await(client.process(image), 40, TimeUnit.SECONDS)
        val out = ArrayList<Line>()
        result.textBlocks.forEach { block ->
            block.lines.forEach { line ->
                val t = line.text.trim()
                val r = line.boundingBox
                if (t.isNotEmpty() && r != null && r.height() > 6) {
                    out.add(Line(t, r))
                }
            }
        }
        return out
    }

    /**
     * 噪声过滤。
     * 除了状态栏数字、纯符号，还要挡住「图标被识别成文字」的情况：
     * ML Kit 经常把应用图标、功能图标识别成单字母或两个大写字母。
     */
    fun isNoise(l: Line): Boolean {
        val t = l.text.trim()
        if (t.isEmpty()) return true

        // 必须包含字母或汉字
        if (!MEANINGFUL.containsMatchIn(t)) return true

        val w = l.box.width()
        val h = l.box.height()
        if (w <= 0 || h <= 0) return true

        val hasCjk = CJK.containsMatchIn(t)
        val letterCount = LETTER.findAll(t).count()

        // 1. 单个字符：按钮字、图标上的字，没有翻译价值
        if (t.length == 1) return true

        // 2. 极短 + 近似正方形 + 尺寸偏大 → 图标（正常文字行是扁长的）
        if (t.length <= 2 && !hasCjk && w.toFloat() / h < 1.8f && h > 60) return true

        // 3. 两个纯大写拉丁字母 → 应用图标缩写（JD / QQ / TB…）
        if (t.length == 2 && !hasCjk && t.all { it.isUpperCase() }) return true

        // 4. 整行只有一两个字母，基本是噪声
        if (letterCount <= 1 && t.length <= 3) return true

        return false
    }

    /** 行 -> 段落：y 间距接近 + 左边界对齐 + 字号相近 */
    fun merge(lines: List<Line>): List<Para> {
        val sorted = lines.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val paras = ArrayList<Para>()
        var cur: Para? = null
        for (l in sorted) {
            val b = l.box
            val h = b.height().toFloat()
            val c = cur
            if (c == null) {
                cur = Para(l.text, Rect(b), lines = mutableListOf(l)); paras.add(cur); continue
            }
            val pb = c.box
            val ph = max(1f, pb.height().toFloat())
            val gap = b.top - pb.bottom
            val sameSize = h / ph in 0.7f..1.45f
            val aligned = abs(b.left - pb.left) <= max(8f, ph * 0.6f)
            val close = gap >= -ph * 0.4f && gap <= ph * 1.15f
            if (sameSize && aligned && close) {
                val prev = c.text.trimEnd()
                val next = l.text.trimStart()
                val needSpace = prev.isNotEmpty() && next.isNotEmpty() &&
                    LATIN.matches(prev.takeLast(1)) && LATIN.matches(next.take(1))
                c.text = prev + (if (needSpace) " " else "") + next
                c.box = Rect(min(pb.left, b.left), min(pb.top, b.top),
                    max(pb.right, b.right), max(pb.bottom, b.bottom))
                c.lines.add(l)
            } else {
                cur = Para(l.text, Rect(b), lines = mutableListOf(l)); paras.add(cur)
            }
        }
        return paras
    }

    /**
     * 判断「这段文字是否已经是目标语言」——是的话不必翻译，省流量省额度。
     *
     * 旧逻辑只看「中文占比 ≥ 40%」，中英混排（如「设置 Settings」）会被误判成中文而整段跳过，
     * 这就是「英文和中文组合翻不出来」的原因。现在改成按目标语言 + 更严格的占比：
     *   - 目标是中文：汉字占比 ≥ 70% 才跳过
     *   - 目标是英文/其他拉丁语：拉丁字母占比 ≥ 90% 才跳过
     *   - 目标是日/韩：一律不跳过（这两门语言混用汉字，没法靠字符判断）
     */
    fun isTargetLang(text: String, target: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        val cjk = CJK.findAll(t).count()
        val latin = LETTER.findAll(t).count()
        val total = cjk + latin
        if (total == 0) return true

        return when {
            target.startsWith("zh") -> cjk.toFloat() / total >= 0.70f
            target == "ja" || target == "ko" -> false
            else -> latin.toFloat() / total >= 0.90f
        }
    }
}
