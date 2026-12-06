package com.screentrans

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.content.ContextCompat

/** 下拉状态栏的快捷开关（OPPO/小米/华为等都支持） */
class QSTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateState()
    }

    override fun onClick() {
        super.onClick()
        try {
            val running = FloatService.isRunning(this)
            when {
                running -> {
                    stopService(Intent(this, FloatService::class.java))
                    Prefs.setFloatAlive(this, false)
                    toast("已关闭悬浮按钮")
                }
                !Settings.canDrawOverlays(this) -> {
                    toast("请先授予悬浮窗权限")
                    openApp()
                    return
                }
                else -> {
                    // FloatService 是前台服务，从快捷开关（后台场景）必须用 startForegroundService，
                    // 用 startService 会被 Android 8+ 拒绝并且静默失败 —— 这就是"点了没反应"的原因
                    ContextCompat.startForegroundService(
                        this, Intent(this, FloatService::class.java)
                    )
                    Prefs.setFloatAlive(this, true)
                    if (!Prefs.sessionReady(this)) {
                        toast("悬浮按钮已开启，但还需在 App 里点「授权录屏」才能翻译")
                        openApp()
                    } else {
                        toast("悬浮按钮已开启")
                    }
                }
            }
        } catch (e: Exception) {
            toast("操作失败：${e.message ?: "未知错误"}")
        }
        Handler(Looper.getMainLooper()).postDelayed({ updateState() }, 400)
    }

    private fun updateState() {
        val running = FloatService.isRunning(this)
        Prefs.setFloatAlive(this, running)
        qsTile?.let {
            it.state = if (running)
                android.service.quicksettings.Tile.STATE_ACTIVE
            else android.service.quicksettings.Tile.STATE_INACTIVE
            it.updateTile()
        }
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(i)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
