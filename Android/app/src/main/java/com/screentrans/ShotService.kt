package com.screentrans

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.nio.ByteBuffer

/**
 * 常驻前台服务。
 *
 * 关键设计：录屏会话（MediaProjection）**只授权一次、长期保持**。
 * 之后每次点悬浮按钮直接从这个常驻会话取帧，
 * 不再弹系统授权框、不再启动 Activity —— 也就不会把界面切回我们自己的 App。
 */
class ShotService : Service() {

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var screenW = 0
    private var screenH = 0

    @Volatile private var wantFrame = false
    @Volatile private var onFrame: ((Bitmap) -> Unit)? = null

    private var overlay: OverlayView? = null
    private var selection: SelectionView? = null
    private var busy = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 14：声明了 mediaProjection 类型的前台服务，
        // startForeground 前必须先有录屏授权，否则抛 SecurityException 直接崩溃。
        // 只有 ACTION_INIT（带授权数据）才用 mediaProjection 类型，
        // 其余情况用 specialUse，避开这个检查。
        val isInit = intent?.action == ACTION_INIT
        try {
            when {
                Build.VERSION.SDK_INT >= 34 -> {
                    val type = if (isInit)
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    else
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    startForeground(1, notify(), type)
                }
                Build.VERSION.SDK_INT >= 29 -> {
                    if (isInit) {
                        startForeground(1, notify(),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                    } else {
                        startForeground(1, notify())
                    }
                }
                else -> startForeground(1, notify())
            }
        } catch (e: Exception) {
            toast("服务启动失败：${e.message ?: e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_INIT -> initSession(intent)
            ACTION_CAPTURE -> onCaptureRequest()
            ACTION_STOP -> { releaseSession(); stopSelf() }
            null -> if (projection == null) toast("服务未就绪，请先在 App 里授权录屏")
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------ 会话
    private fun initSession(intent: Intent) {
        val code = intent.getIntExtra("code", 0)
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra("data", Intent::class.java)
        else intent.getParcelableExtra("data")

        if (code == 0 || data == null) { toast("授权数据无效"); return }

        releaseSession()

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(code, data)
        if (mp == null) { toast("录屏授权失效，请重新授权"); return }

        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                releaseSession()
                Prefs.setSessionReady(this@ShotService, false)
                toast("录屏会话已结束，请回 App 重新授权")
            }
        }, handler)

        val dm = resources.displayMetrics
        // 必须用真实屏幕尺寸（含状态栏/导航栏）。
        // resources.displayMetrics 是应用可用区域，偏小会导致截图被压缩、
        // rowStride 与实际像素宽度对不上，从而出现横向条纹
        val size = realScreenSize()
        screenW = size[0]
        screenH = size[1]

        val r = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 3)
        // 持续消费帧，避免 BufferQueue 塞满导致系统镜像卡顿；需要时才存一帧
        r.setOnImageAvailableListener({ rd ->
            val img = runCatching { rd.acquireLatestImage() }.getOrNull()
                ?: return@setOnImageAvailableListener
            try {
                if (wantFrame) {
                    wantFrame = false
                    val bmp = imageToBitmap(img, screenW, screenH)
                    val cb = onFrame
                    onFrame = null
                    if (cb != null) handler.post { cb(bmp) }
                }
            } catch (_: Exception) {
                wantFrame = false
                onFrame = null
            } finally {
                runCatching { img.close() }
            }
        }, handler)

        virtualDisplay = mp.createVirtualDisplay(
            "screen-trans", screenW, screenH, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null
        )
        reader = r
        projection = mp
        Prefs.setSessionReady(this, true)
        toast("录屏已就绪，之后点悬浮按钮不用再授权")
    }

    /** 真实屏幕像素尺寸，包含状态栏、导航栏、刘海区域 */
    private fun realScreenSize(): IntArray {
        val wm = getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            if (b.width() > 0 && b.height() > 0) return intArrayOf(b.width(), b.height())
        }
        val p = android.graphics.Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(p)
        if (p.x > 0 && p.y > 0) return intArrayOf(p.x, p.y)
        val dm = resources.displayMetrics
        return intArrayOf(dm.widthPixels, dm.heightPixels)
    }

    private fun releaseSession() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { reader?.close() }
        reader = null
        runCatching { projection?.stop() }
        projection = null
        wantFrame = false
        onFrame = null
    }

    // ------------------------------------------------------------ 截屏
    private fun onCaptureRequest() {
        if (projection == null || reader == null) {
            toast("请先在 App 里点「授权录屏」")
            openApp()
            return
        }
        if (busy) { toast("正在处理中，请稍候"); return }
        if (Prefs.mode(this) == "selection") {
            showSelection()
        } else {
            grabFrame(null)
        }
    }

    private fun grabFrame(rect: Rect?) {
        if (onFrame != null) return          // 已有请求在等帧
        busy = true

        // 截图前先去掉所有自家 overlay：
        // 旧译文覆盖层、悬浮按钮都会被截进去，导致 OCR 把「译」也当文字翻一遍
        removeOverlay()
        FloatService.hideTemporarily()

        val timeout = Runnable {
            if (wantFrame) {
                wantFrame = false
                onFrame = null
                busy = false
                FloatService.showAgain()
                toast("截屏超时，请重试")
            }
        }
        handler.postDelayed(timeout, 3000)

        // 等浮窗/覆盖层隐藏这一帧渲染完成后再取帧
        handler.postDelayed({
            wantFrame = true
            onFrame = { full ->
                handler.removeCallbacks(timeout)
                FloatService.showAgain()
                process(full, rect)
            }
        }, 90)
    }

    private fun process(full: Bitmap, rect: Rect?) {
        Thread {
            try {
                val offX = rect?.left ?: 0
                val offY = rect?.top ?: 0
                val crop = if (rect != null && rect.width() > 4 && rect.height() > 4) {
                    Bitmap.createBitmap(full, rect.left, rect.top, rect.width(), rect.height())
                } else full

                val lines = Ocr.recognize(crop)
                    .filter { !Ocr.isNoise(it) }
                    .map {
                        Line(
                            it.text,
                            Rect(it.box.left + offX, it.box.top + offY,
                                it.box.right + offX, it.box.bottom + offY)
                        )
                    }
                if (lines.isEmpty()) {
                    toast("没识别到文字。请对着有文字的界面再试一次")
                    busy = false
                    return@Thread
                }
                val paras = Ocr.merge(lines)
                val lang = Prefs.targetLang(this)
                val todo = paras.filter {
                    !Ocr.isTargetLang(it.text, lang) && it.text.trim().length > 1
                }
                if (todo.isEmpty()) {
                    toast("没识别到需要翻译的文字（可能已经是目标语言）")
                    busy = false
                    return@Thread
                }
                val trans = Translator.translate(
                    todo.map { it.text }, lang, Prefs.provider(this)
                )
                todo.forEachIndexed { i, p -> p.trans = trans.getOrElse(i) { p.text } }

                // 只替换真正翻成功的段落：译文与原文相同 = 没翻成（专有名词/接口未处理），
                // 这种保留原样，不要擦掉再写回一模一样的字
                val changed = todo.filter {
                    it.trans.isNotBlank() && it.trans.trim() != it.text.trim()
                }
                if (changed.isEmpty()) {
                    toast("这段没能翻译，可在设置里换个翻译服务再试")
                    busy = false
                    return@Thread
                }

                // 只擦掉要替换的段落，擦完得到「无原文、其余不变」的底图
                val cleaned = Inpainter.erase(full, changed.map { it.box })
                // 译文颜色沿用原文字颜色，逐段落取色
                val renders = changed.map {
                    RenderItem(it.box, it.trans, Inpainter.textColor(full, it.box))
                }
                showOverlay(cleaned, renders)
            } catch (e: Exception) {
                FloatService.showAgain()
                toast("失败：${e.message ?: e.javaClass.simpleName}")
                busy = false
            }
        }.start()
    }

    private fun imageToBitmap(image: Image, w: Int, h: Int): Bitmap {
        val plane = image.planes[0]
        val buf: ByteBuffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * w
        val padded = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(buf)
        val out = Bitmap.createBitmap(padded, 0, 0, w, h)
        if (out !== padded) padded.recycle()
        return out
    }

    // ------------------------------------------------------------ 选区
    private fun showSelection() {
        busy = true
        handler.post {
            removeSelection()
            val v = SelectionView(this)
            v.onCancel = { removeSelection(); busy = false }
            v.onConfirm = { rect ->
                removeSelection()
                grabFrame(rect)
            }
            val lp = fullScreenParams(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            runCatching { wm.addView(v, lp) }.onFailure {
                toast("缺少悬浮窗权限")
                busy = false
            }
            selection = v
        }
    }

    private fun removeSelection() {
        selection?.let { runCatching { wm.removeView(it) } }
        selection = null
    }

    // ------------------------------------------------------------ 覆盖层
    private fun showOverlay(bg: Bitmap, items: List<RenderItem>) {
        handler.post {
            removeOverlay()
            busy = false
            val v = OverlayView(this)
            v.background = bg
            v.items = items
            v.onClose = { removeOverlay() }
            // 尺寸严格等于截图像素，1:1 不拉伸，否则译文会和背景错位
            val lp = WindowManager.LayoutParams(
                bg.width, bg.height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }
            runCatching { wm.addView(v, lp) }.onFailure { toast("缺少悬浮窗权限") }
            overlay = v
        }
    }

    private fun removeOverlay() {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
    }

    private fun fullScreenParams(extraFlags: Int): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or extraFlags,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        return lp
    }

    // ------------------------------------------------------------ 杂项
    override fun onDestroy() {
        removeOverlay()
        removeSelection()
        releaseSession()
        Prefs.setSessionReady(this, false)
        super.onDestroy()
    }

    private fun toast(s: String) = handler.post {
        runCatching { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    }

    private fun openApp() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun notify(): Notification {
        val ch = "shot"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(ch, "无界翻译", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return NotificationCompat.Builder(this, ch)
            .setContentTitle("无界翻译")
            .setContentText("录屏会话就绪，点悬浮按钮即可翻译")
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
    }

    companion object {
        const val ACTION_INIT = "com.screentrans.action.INIT"
        const val ACTION_CAPTURE = "com.screentrans.action.CAPTURE"
        const val ACTION_STOP = "com.screentrans.action.STOP"

        fun init(ctx: Context, code: Int, data: Intent) {
            val i = Intent(ctx, ShotService::class.java)
                .setAction(ACTION_INIT)
                .putExtra("code", code)
                .putExtra("data", data)
            androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        }

        fun capture(ctx: Context) {
            val i = Intent(ctx, ShotService::class.java).setAction(ACTION_CAPTURE)
            // 有 SYSTEM_ALERT_WINDOW 权限时后台启动前台服务是被豁免的
            runCatching {
                androidx.core.content.ContextCompat.startForegroundService(ctx, i)
            }
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, ShotService::class.java).setAction(ACTION_STOP)
            runCatching { ctx.startService(i) }
        }
    }
}
