package com.screentrans

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

/**
 * 圆形悬浮按钮：单击翻译屏幕，长按进设置。
 *
 * 用前台服务承载，否则退出 App 后会被 ROM 清后台直接杀掉，
 * 导致浮窗消失、状态标志位卡在「运行中」无法恢复。
 */
class FloatService : Service() {

    private lateinit var wm: WindowManager
    private var view: View? = null
    private lateinit var lp: WindowManager.LayoutParams
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        wm = getSystemService(WindowManager::class.java)
        show()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (view == null) show()
        return START_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun show() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        instance = this
        val size = dp(40)
        val tv = TextView(this).apply {
            text = "译"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF2563EB.toInt())
                setStroke(dp(1), 0xCCFFFFFF.toInt())
            }
            elevation = dp(6).toFloat()
        }

        lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - size - dp(12)
            y = resources.displayMetrics.heightPixels / 3
        }

        var downX = 0f; var downY = 0f
        var startX = 0; var startY = 0
        var moved = false; var longPressed = false

        val longPressAction = Runnable {
            longPressed = true
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        tv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false; longPressed = false
                    handler.postDelayed(longPressAction, 550)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(5).toFloat() || abs(dy) > dp(5).toFloat()) {
                        moved = true
                        handler.removeCallbacks(longPressAction)
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        wm.updateViewLayout(v, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressAction)
                    if (!moved && !longPressed) {
                        // 录屏会话没就绪时不要启动 ShotService，否则会被系统拒绝/崩溃
                        if (!Prefs.sessionReady(this@FloatService)) {
                            android.widget.Toast.makeText(
                                this@FloatService,
                                "请先打开「无界翻译」点「授权录屏」",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            startActivity(
                                Intent(this@FloatService, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } else {
                            ShotService.capture(this@FloatService)
                        }
                    }
                    true
                }
                else -> true
            }
        }

        runCatching { wm.addView(tv, lp) }
        view = tv
        Prefs.setFloatAlive(this, true)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        Prefs.setFloatAlive(this, false)
    }

    // ------------------------------------------------------------ 临时隐藏
    private fun setVisible(visible: Boolean) {
        handler.post {
            view?.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    // ------------------------------------------------------------ 前台通知
    private fun startForegroundCompat() {
        val ch = "float"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(ch, "悬浮按钮", NotificationManager.IMPORTANCE_MIN)
            )
        }
        val n = NotificationCompat.Builder(this, ch)
            .setContentTitle("无界翻译")
            .setContentText("悬浮按钮运行中，点它翻译屏幕")
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        when {
            Build.VERSION.SDK_INT >= 34 ->
                startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            Build.VERSION.SDK_INT >= 29 -> startForeground(2, n, 0)
            else -> startForeground(2, n)
        }
    }

    companion object {
        @Volatile
        private var instance: FloatService? = null

        /** 截图前把悬浮按钮藏起来，否则它会被 OCR 当成文字翻译一遍 */
        fun hideTemporarily() { instance?.setVisible(false) }

        /** 截完恢复显示 */
        fun showAgain() { instance?.setVisible(true) }

        /**
         * 查服务的**真实**运行状态，不要依赖 Prefs 标志位。
         * 服务被系统 kill 时 onDestroy 不会执行，标志位会卡在 true。
         */
        fun isRunning(c: Context): Boolean {
            return try {
                val am = c.getSystemService(android.app.ActivityManager::class.java) ?: return false
                @Suppress("DEPRECATION")
                am.getRunningServices(Int.MAX_VALUE).any {
                    it.service.className == FloatService::class.java.name
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}
