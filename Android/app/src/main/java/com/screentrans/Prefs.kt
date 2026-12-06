package com.screentrans

import android.content.Context

object Prefs {
    private const val NAME = "screentrans"
    private fun sp(c: Context) = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun targetLang(c: Context): String = sp(c).getString("target", "zh-Hans") ?: "zh-Hans"
    fun setTargetLang(c: Context, v: String) = sp(c).edit().putString("target", v).apply()

    /** 翻译服务：edge / google / mymemory */
    fun provider(c: Context): String = sp(c).getString("provider", "edge") ?: "edge"
    fun setProvider(c: Context, v: String) = sp(c).edit().putString("provider", v).apply()

    /** 翻译模式：full 全屏 / selection 选框 */
    fun mode(c: Context): String = sp(c).getString("mode", "full") ?: "full"
    fun setMode(c: Context, v: String) = sp(c).edit().putString("mode", v).apply()

    fun floatAlive(c: Context): Boolean = sp(c).getBoolean("float", false)
    fun setFloatAlive(c: Context, v: Boolean) = sp(c).edit().putBoolean("float", v).apply()

    /** 是否从最近任务（多任务）列表里隐藏自己 */
    fun hideRecents(c: Context): Boolean = sp(c).getBoolean("hide_recents", false)
    fun setHideRecents(c: Context, v: Boolean) = sp(c).edit().putBoolean("hide_recents", v).apply()

    /** 录屏会话是否就绪 */
    fun sessionReady(c: Context): Boolean = sp(c).getBoolean("session", false)
    fun setSessionReady(c: Context, v: Boolean) = sp(c).edit().putBoolean("session", v).apply()
}
