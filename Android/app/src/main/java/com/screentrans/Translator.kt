package com.screentrans

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 多服务翻译。按 Prefs.provider 选择：
 *   edge     —— Microsoft Edge 免费接口，稳定，批量（默认）
 *   google   —— Google 免费接口，易被 429 限流，批量
 *   mymemory —— MyMemory，匿名额度只有 5000 字/天，逐条慢
 */
object Translator {

    fun translate(texts: List<String>, target: String, provider: String): List<String> {
        if (texts.isEmpty()) return emptyList()
        return when (provider) {
            "google" -> google(texts, target)
            "mymemory" -> mymemory(texts, target)
            else -> edge(texts, target)
        }
    }

    // ---------------------------------------------------------------- Edge
    private fun edge(texts: List<String>, target: String): List<String> {
        val out = ArrayList<String>(texts.size)
        texts.chunked(40).forEach { out.addAll(edgeBatch(it, target)) }
        return out
    }

    private fun edgeBatch(texts: List<String>, target: String): List<String> {
        val conn = URL("https://edge.microsoft.com/translate/translatetext?from=&to=$target")
            .openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://edge.microsoft.com")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")

        val arr = JSONArray()
        texts.forEach { arr.put(escape(it)) }
        conn.outputStream.use { it.write(arr.toString().toByteArray()) }

        val code = conn.responseCode
        if (code != 200) throw RuntimeException("Edge 接口返回 $code（可能被限流）")
        val payload = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        if (payload.length() != texts.size) {
            // 条数不符：一条坏数据不该拖垮整批，逐条重试
            if (texts.size <= 1) return texts
            return texts.map { t ->
                runCatching { edgeBatch(listOf(t), target).first() }.getOrDefault(t)
            }
        }

        return List(texts.size) { i ->
            val item = payload.optJSONObject(i)
            val txt = item?.optJSONArray("translations")?.optJSONObject(0)?.optString("text")
                ?: payload.optString(i)
            unescape(txt)
        }
    }

    // ---------------------------------------------------------------- Google
    private fun google(texts: List<String>, target: String): List<String> {
        val out = ArrayList<String>(texts.size)
        texts.chunked(20).forEach { chunk ->
            // Google 的 q 只认一条，但可以把多行拼起来用换行一起翻
            val joined = chunk.joinToString("\n") { it.replace(Regex("\\s*\\n+\\s*"), " ") }
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx" +
                "&sl=auto&tl=$target&dt=t&q=" + URLEncoder.encode(joined, "UTF-8")
            val body = httpGet(url)
            val arr = JSONArray(body)
            val segs = arr.optJSONArray(0) ?: throw RuntimeException("Google 返回格式异常")
            val whole = StringBuilder()
            for (i in 0 until segs.length()) {
                val seg = segs.optJSONArray(i)
                if (seg != null && seg.length() > 0) whole.append(seg.optString(0))
            }
            val lines = whole.toString().split("\n")
            if (lines.size >= chunk.size) {
                chunk.indices.forEach { i -> out.add(lines[i].trim()) }
            } else {
                // 行数对不上就逐条重来，保证不错位
                chunk.forEach { out.add(googleOne(it, target)) }
            }
        }
        return out
    }

    private fun googleOne(text: String, target: String): String {
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx" +
            "&sl=auto&tl=$target&dt=t&q=" + URLEncoder.encode(text, "UTF-8")
        val arr = JSONArray(httpGet(url))
        val segs = arr.optJSONArray(0) ?: return text
        val sb = StringBuilder()
        for (i in 0 until segs.length()) {
            val seg = segs.optJSONArray(i)
            if (seg != null && seg.length() > 0) sb.append(seg.optString(0))
        }
        return sb.toString().trim()
    }

    // ---------------------------------------------------------------- MyMemory
    private fun mymemory(texts: List<String>, target: String): List<String> {
        val lang = if (target == "zh-Hans" || target == "zh-CN") "zh-CN" else target
        return texts.map { t ->
            val url = "https://api.mymemory.translated.net/get?q=" +
                URLEncoder.encode(t, "UTF-8") + "&langpair=auto|$lang"
            val obj = JSONObject(httpGet(url))
            unescape(obj.optJSONObject("responseData")?.optString("translatedText") ?: t)
        }
    }

    // ---------------------------------------------------------------- 工具
    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
        val code = conn.responseCode
        if (code != 200) throw RuntimeException("接口返回 $code")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
}
