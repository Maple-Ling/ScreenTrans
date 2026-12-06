package com.screentrans

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.lang.ref.WeakReference

/**
 * 透明的中间页：只负责向系统申请「录屏」授权。
 *
 * 关键设计：授权成功后**不立即 finish**。
 * 因为它是全透明的，留在前台时屏幕内容仍然显示用户原来的界面，
 * 这样 ShotService 截屏截到的就是用户想翻译的那个 App。
 * 等截屏完成后再由 ShotService 调 closeIfAny() 关掉它，
 * 避免系统把任务栈切回我们自己的 MainActivity。
 */
class CaptureActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        if (savedInstanceState != null) { finish(); return }
        // 兜底：8 秒还没人关我，就自己退出，避免卡在透明页
        handler.postDelayed(timeout, 8000)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        runCatching { startActivityForResult(mpm.createScreenCaptureIntent(), REQ) }
            .onFailure { finish() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, ShotService::class.java)
                .putExtra("code", resultCode)
                .putExtra("data", data)
            runCatching { ContextCompat.startForegroundService(this, i) }
                .onFailure { finish() }
            // 这里不 finish，等 ShotService 截完屏
        } else {
            finish()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeout)
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    companion object {
        private const val REQ = 1001
        var current: WeakReference<CaptureActivity>? = null
            private set

        /** 截屏完成后由 ShotService 调用，回到用户原来的界面 */
        fun closeIfAny() {
            current?.get()?.let { a ->
                a.handler.post {
                    if (!a.isFinishing) a.finish()
                }
            }
        }
    }
}
