package com.screentrans

import android.app.ActivityManager
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var btnFloat: Button
    private lateinit var rgProvider: RadioGroup
    private lateinit var rgMode: RadioGroup
    private lateinit var spLang: Spinner

    private val langCodes = arrayOf("zh-Hans", "zh-Hant", "en", "ja", "ko", "ru")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        status = findViewById(R.id.status)
        btnFloat = findViewById(R.id.btnFloat)
        rgProvider = findViewById(R.id.rgProvider)
        rgMode = findViewById(R.id.rgMode)
        spLang = findViewById(R.id.spLang)

        setupLangSpinner()
        setupProvider()
        setupMode()
        setupHideRecents()

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"))
            )
        }

        findViewById<Button>(R.id.btnAuth).setOnClickListener {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            runCatching { startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION) }
                .onFailure { toast("无法打开录屏授权") }
        }

        btnFloat.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                toast(getString(R.string.need_overlay))
                return@setOnClickListener
            }
            if (FloatService.isRunning(this)) {
                stopService(Intent(this, FloatService::class.java))
            } else {
                // FloatService 是前台服务，统一用 startForegroundService
                androidx.core.content.ContextCompat.startForegroundService(
                    this, Intent(this, FloatService::class.java)
                )
            }
            btnFloat.postDelayed({ refresh() }, 400)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PROJECTION) return
        if (resultCode == RESULT_OK && data != null) {
            ShotService.init(this, resultCode, data)
            toast("录屏已授权，之后点悬浮按钮不会再弹窗")
        } else {
            toast("已取消录屏授权")
        }
        status.postDelayed({ refresh() }, 600)
    }

    override fun onResume() {
        super.onResume()
        applyRecentsOption()
        refresh()
    }

    // ------------------------------------------------------------ 最近任务隐藏
    private fun setupHideRecents() {
        val sw = findViewById<SwitchCompat>(R.id.swHideRecents)
        sw.isChecked = Prefs.hideRecents(this)
        sw.setOnCheckedChangeListener { _, checked ->
            Prefs.setHideRecents(this, checked)
            applyRecentsOption()
            toast(if (checked) "已从最近任务隐藏" else "已恢复显示在最近任务")
        }
        applyRecentsOption()
    }

    /**
     * 动态把本 App 的所有任务从「最近任务」列表里剔除 / 恢复。
     * 桌面图标不受影响，用户仍然可以从桌面、通知栏、快捷开关回来。
     */
    private fun applyRecentsOption() {
        val hide = Prefs.hideRecents(this)
        runCatching {
            val am = getSystemService(ActivityManager::class.java)
            am.appTasks.forEach { it.setExcludeFromRecents(hide) }
        }
    }

    // ------------------------------------------------------------ 语言
    private fun setupLangSpinner() {
        val names = resources.getStringArray(R.array.lang_names)
        spLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        val idx = langCodes.indexOf(Prefs.targetLang(this))
        spLang.setSelection(if (idx >= 0) idx else 0)
        spLang.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                Prefs.setTargetLang(this@MainActivity, langCodes[pos])
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    // ------------------------------------------------------------ 服务
    private fun setupProvider() {
        rgProvider.check(when (Prefs.provider(this)) {
            "google" -> R.id.rbGoogle
            "mymemory" -> R.id.rbMemory
            else -> R.id.rbEdge
        })
        rgProvider.setOnCheckedChangeListener { _, id ->
            Prefs.setProvider(this, when (id) {
                R.id.rbGoogle -> "google"
                R.id.rbMemory -> "mymemory"
                else -> "edge"
            })
        }
    }

    // ------------------------------------------------------------ 模式
    private fun setupMode() {
        rgMode.check(if (Prefs.mode(this) == "selection") R.id.rbSelection else R.id.rbFull)
        rgMode.setOnCheckedChangeListener { _, id ->
            Prefs.setMode(this, if (id == R.id.rbSelection) "selection" else "full")
        }
    }

    // ------------------------------------------------------------ 状态
    private fun refresh() {
        val overlay = Settings.canDrawOverlays(this)
        val session = Prefs.sessionReady(this)
        // 以服务实际是否在运行作为唯一依据，并回写标志位自愈
        val float = FloatService.isRunning(this)
        Prefs.setFloatAlive(this, float)

        status.text = buildString {
            append(if (overlay) "✓ 悬浮窗权限已授予" else "✗ 未授予悬浮窗权限")
            append("\n")
            append(if (session) "✓ 录屏会话就绪，点悬浮按钮直接截屏"
            else "✗ 录屏未授权，点悬浮按钮会弹授权框")
            append("\n")
            append(if (float) "✓ 悬浮按钮运行中" else "✗ 悬浮按钮未开启")
        }
        btnFloat.text = getString(if (float) R.string.btn_hide else R.string.btn_float)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object { private const val REQ_PROJECTION = 2001 }
}
