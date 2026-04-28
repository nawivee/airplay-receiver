package com.example.aircastreceiver

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import java.net.NetworkInterface

class MainActivity : ComponentActivity(), SurfaceHolder.Callback {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getPreferences(MODE_PRIVATE) }

    private lateinit var rootLayout: FrameLayout
    private lateinit var homeView: ScrollView
    private lateinit var castView: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private lateinit var nameOverlay: TextView
    private lateinit var disconnectOverlay: FrameLayout

    private var isCasting = false
    private var currentSurface: Surface? = null
    private var serviceRunning = false
    private var videoW = 0
    private var videoH = 0

    private lateinit var nameEdit: EditText
    private lateinit var portEdit: EditText
    private lateinit var keepScreenOnToggle: CheckBox
    private lateinit var showOverlayToggle: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rootLayout = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(rootLayout)

        buildHomeView()
        buildCastView()
        buildDisconnectOverlay()

        rootLayout.addView(homeView, FrameLayout.LayoutParams(MATCH, MATCH))
        showHome()

        AirPlayNativeImpl.onConnectionChanged = { connected ->
            mainHandler.post {
                if (!connected && isCasting) showDisconnected()
            }
        }
    }

    override fun onDestroy() {
        AirPlayNativeImpl.onConnectionChanged = null
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (isCasting) {
            stopCasting()
        } else {
            super.onBackPressed()
        }
    }

    // ==================================================================
    // Home screen
    // ==================================================================

    private fun buildHomeView() {
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 72, 40, 48)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        content.addView(TextView(this).apply {
            text = "AirCast Receiver"
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 8 })

        content.addView(TextView(this).apply {
            text = "iPhone / iPad / Mac 屏幕镜像接收器"
            textSize = 13f
            setTextColor(Color.argb(180, 255, 255, 255))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 36 })

        content.addView(buildCard("设备设置", buildSettingsContent()),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 16 })
        content.addView(buildCard("使用方法", buildInstructionsContent()),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 16 })

        content.addView(Button(this).apply {
            text = "开始接收"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#007AFF"))
            setPadding(64, 16, 64, 16)
            setOnClickListener { startCasting() }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            topMargin = 28
            gravity = Gravity.CENTER
        })

        homeView = scroll.apply { addView(content) }
    }

    private fun buildCard(title: String, content: View): FrameLayout {
        return FrameLayout(this).apply {
            setBackgroundColor(Color.argb(35, 255, 255, 255))
            val inner = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(22, 14, 22, 14)
            }
            inner.addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, 12)
            })
            inner.addView(content)
            addView(inner)
        }
    }

    private fun buildSettingsContent(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        layout.addView(buildLabeledRow("设备名称") { input ->
            nameEdit = input.apply {
                setText(getDeviceName())
                setTextColor(Color.WHITE)
                setHintTextColor(Color.argb(120, 255, 255, 255))
                hint = "输入设备名称"
                setSingleLine()
            }
        })

        layout.addView(buildLabeledRow("端口号") { input ->
            portEdit = input.apply {
                setText(getPort().toString())
                setTextColor(Color.WHITE)
                setHintTextColor(Color.argb(120, 255, 255, 255))
                hint = "7000"
                inputType = InputType.TYPE_CLASS_NUMBER
                setSingleLine()
            }
        })

        layout.addView(CheckBox(this).apply {
            text = "保持屏幕常亮"
            setTextColor(Color.WHITE)
            isChecked = true
            setPadding(0, 6, 0, 6)
            keepScreenOnToggle = this
        })

        layout.addView(CheckBox(this).apply {
            text = "投屏时显示设备名称"
            setTextColor(Color.WHITE)
            isChecked = getShowOverlay()
            setPadding(0, 6, 0, 6)
            showOverlayToggle = this
        })

        return layout
    }

    private fun buildInstructionsContent(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val steps = listOf(
            "1. 确保 Android 设备与 Apple 设备连接同一 Wi-Fi",
            "2. 在 iPhone/iPad 上从右上角下滑打开控制中心",
            "3. 点击「屏幕镜像」按钮",
            "4. 在设备列表中找到上方设置的名称并点击",
            "5. 等待片刻，画面将显示在本设备上"
        )
        for ((i, step) in steps.withIndex()) {
            layout.addView(TextView(this).apply {
                text = step
                textSize = 13f
                setTextColor(Color.argb(200, 255, 255, 255))
                setPadding(0, if (i == 0) 0 else 8, 0, 0)
            })
        }

        layout.addView(TextView(this).apply {
            text = "\nMac 用户：点击菜单栏的「屏幕镜像」图标，选择本设备。"
            textSize = 12f
            setTextColor(Color.argb(140, 255, 255, 255))
            setPadding(0, 14, 0, 0)
        })

        layout.addView(TextView(this).apply {
            text = "Android TV / 投影仪：本应用支持安装在电视和投影仪上。"
            textSize = 12f
            setTextColor(Color.argb(140, 255, 255, 255))
            setPadding(0, 6, 0, 0)
        })

        return layout
    }

    // ==================================================================
    // Cast screen
    // ==================================================================

    private fun buildCastView() {
        castView = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surfaceView = SurfaceView(this).also { it.holder.addCallback(this) }
        castView.addView(surfaceView, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))

        nameOverlay = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(128, 0, 0, 0))
            gravity = Gravity.CENTER
            setPadding(32, 12, 32, 12)
            textSize = 14f
            visibility = View.GONE
        }
        val nameParams = FrameLayout.LayoutParams(WRAP, WRAP,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        nameParams.topMargin = 64
        castView.addView(nameOverlay, nameParams)

        VideoRenderer.onVideoSizeChanged = { w, h ->
            videoW = w; videoH = h
            mainHandler.post { fitSurface(w, h) }
        }
    }

    private fun fitSurface(videoW: Int, videoH: Int) {
        if (videoW <= 0 || videoH <= 0) return
        val screenW = rootLayout.width
        val screenH = rootLayout.height
        if (screenW <= 0 || screenH <= 0) return
        val scale = minOf(screenW.toFloat() / videoW, screenH.toFloat() / videoH)
        surfaceView.layoutParams = FrameLayout.LayoutParams(
            (videoW * scale).toInt(),
            (videoH * scale).toInt(),
            Gravity.CENTER
        )
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        currentSurface = holder.surface
        val name = nameEdit.text.toString().trim().ifEmpty { "AirCast" }
        val port = portEdit.text.toString().toIntOrNull() ?: 7000
        saveSettings(name, port)

        nameOverlay.text = name
        nameOverlay.visibility = if (showOverlayToggle.isChecked) View.VISIBLE else View.GONE

        val intent = Intent(this, AirPlayService::class.java).apply {
            putExtra(AirPlayService.EXTRA_SURFACE, holder.surface)
            putExtra(AirPlayService.EXTRA_NAME, name)
            putExtra(AirPlayService.EXTRA_PORT, port)
            putExtra(AirPlayService.EXTRA_MAC, getMacAddress())
        }
        ContextCompat.startForegroundService(this, intent)
        serviceRunning = true
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (videoW > 0 && videoH > 0) {
            mainHandler.post { fitSurface(videoW, videoH) }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        currentSurface = null
        if (serviceRunning) {
            stopService(Intent(this, AirPlayService::class.java))
            serviceRunning = false
        }
    }

    // ==================================================================
    // Disconnect overlay
    // ==================================================================

    private fun buildDisconnectOverlay() {
        disconnectOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(180, 0, 0, 0))
            visibility = View.GONE
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(220, 30, 30, 30))
            setPadding(40, 32, 40, 32)
        }

        card.addView(TextView(this).apply {
            text = "连接已断开"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = "Apple 设备已停止投屏"
            textSize = 14f
            setTextColor(Color.argb(180, 255, 255, 255))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 24)
        })
        card.addView(Button(this).apply {
            text = "返回主界面"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#007AFF"))
            setPadding(48, 12, 48, 12)
            setOnClickListener { stopCasting() }
        })

        val cardParams = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER)
        cardParams.setMargins(48, 0, 48, 0)
        disconnectOverlay.addView(card, cardParams)
    }

    // ==================================================================
    // State transitions
    // ==================================================================

    private fun showHome() {
        isCasting = false
        homeView.visibility = View.VISIBLE
        castView.visibility = View.GONE
        disconnectOverlay.visibility = View.GONE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startCasting() {
        val name = nameEdit.text.toString().trim()
        if (name.isEmpty()) {
            nameEdit.error = "请输入设备名称"
            return
        }
        val port = portEdit.text.toString().toIntOrNull()
        if (port == null || port < 1 || port > 65535) {
            portEdit.error = "请输入有效端口 (1-65535)"
            return
        }

        if (keepScreenOnToggle.isChecked) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        isCasting = true

        homeView.visibility = View.GONE

        if (castView.parent == null) {
            rootLayout.addView(castView, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        castView.visibility = View.VISIBLE

        if (disconnectOverlay.parent == null) {
            rootLayout.addView(disconnectOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        disconnectOverlay.visibility = View.GONE
    }

    private fun showDisconnected() {
        disconnectOverlay.visibility = View.VISIBLE
        disconnectOverlay.bringToFront()
    }

    private fun stopCasting() {
        if (serviceRunning) {
            stopService(Intent(this, AirPlayService::class.java))
            serviceRunning = false
        }
        showHome()
    }

    // ==================================================================
    // Preferences
    // ==================================================================

    private fun getDeviceName(): String {
        return prefs.getString(PREF_DEVICE_NAME, "AirCast Receiver") ?: "AirCast Receiver"
    }

    private fun getPort(): Int {
        return prefs.getInt(PREF_PORT, 7000)
    }

    private fun getShowOverlay(): Boolean {
        return prefs.getBoolean(PREF_SHOW_OVERLAY, true)
    }

    private fun saveSettings(name: String, port: Int) {
        prefs.edit()
            .putString(PREF_DEVICE_NAME, name)
            .putInt(PREF_PORT, port)
            .putBoolean(PREF_SHOW_OVERLAY, showOverlayToggle.isChecked)
            .apply()
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private fun buildLabeledRow(label: String, setup: (EditText) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4, 0, 10)
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 12f
                setTextColor(Color.argb(180, 255, 255, 255))
                setPadding(0, 0, 0, 4)
            })
            val input = EditText(this@MainActivity).also { setup(it) }
            addView(input)
        }
    }

    private fun getMacAddress(): String {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.firstOrNull { it.name.equals("wlan0", ignoreCase = true) }
                ?.hardwareAddress
                ?.joinToString(":") { "%02X".format(it) }
                ?: "AA:BB:CC:DD:EE:FF"
        } catch (_: Exception) { "AA:BB:CC:DD:EE:FF" }
    }

    companion object {
        private const val PREF_DEVICE_NAME = "device_name"
        private const val PREF_PORT = "port"
        private const val PREF_SHOW_OVERLAY = "show_overlay"

        private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
