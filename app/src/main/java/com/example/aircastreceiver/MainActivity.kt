package com.example.aircastreceiver

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import java.net.NetworkInterface

class MainActivity : ComponentActivity(), SurfaceHolder.Callback {

    private lateinit var container: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surfaceView = SurfaceView(this).also { it.holder.addCallback(this) }
        container.addView(surfaceView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ))
        setContentView(container)

        VideoRenderer.onVideoSizeChanged = { w, h ->
            mainHandler.post { fitSurface(w, h) }
        }
    }

    private fun fitSurface(videoW: Int, videoH: Int) {
        if (videoW <= 0 || videoH <= 0) return
        val screenW = container.width
        val screenH = container.height
        if (screenW <= 0 || screenH <= 0) return

        val scale = minOf(screenW.toFloat() / videoW, screenH.toFloat() / videoH)
        surfaceView.layoutParams = FrameLayout.LayoutParams(
            (videoW * scale).toInt(),
            (videoH * scale).toInt(),
            Gravity.CENTER
        )
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val intent = Intent(this, AirPlayService::class.java).apply {
            putExtra(AirPlayService.EXTRA_SURFACE, holder.surface)
            putExtra(AirPlayService.EXTRA_NAME,    "AirCast Receiver")
            putExtra(AirPlayService.EXTRA_MAC,     getMacAddress())
        }
        ContextCompat.startForegroundService(this, intent)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopService(Intent(this, AirPlayService::class.java))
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
}
