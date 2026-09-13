package com.example.aircastreceiver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.view.Surface

class AirPlayService : Service() {

    private lateinit var native_:    AirPlayNativeImpl
    private lateinit var mdns:       MdnsAdvertiser
    private lateinit var video:      VideoRenderer
    private lateinit var audio:      AudioPlayer
    private var wakeLock:  PowerManager.WakeLock?  = null
    private var wifiLock:  WifiManager.WifiLock?   = null
    private var receiverRunning = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Waiting for AirPlay…"))
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val surface = intent?.getParcelableExtra<Surface>(EXTRA_SURFACE)
        val name    = intent?.getStringExtra(EXTRA_NAME)    ?: "AirCast"
        val mac     = intent?.getStringExtra(EXTRA_MAC)     ?: "AA:BB:CC:DD:EE:FF"
        val port    = intent?.getIntExtra(EXTRA_PORT, 7000) ?: 7000

        if (surface == null) {
            Log.e(TAG, "No Surface provided — stopping")
            stopSelf(); return START_NOT_STICKY
        }

        if (receiverRunning) {
            video.updateSurface(surface)
            Log.i(TAG, "Surface updated on rotation")
        } else {
            audio  = AudioPlayer().also { it.start() }
            video  = VideoRenderer(surface).also { it.start() }
            mdns   = MdnsAdvertiser(this)

            native_ = AirPlayNativeImpl(video, audio, mdns, name)
            if (!native_.startReceiver(name, mac, port, filesDir.absolutePath)) {
                Log.e(TAG, "Native receiver failed to start")
                stopSelf(); return START_NOT_STICKY
            }

            mdns.start(name, mac, native_.getRaopPort(), native_.getAirPlayPort())
            updateNotification("Ready — waiting for AirPlay…")
            Log.i(TAG, "AirPlay receiver ready on ports ${native_.getRaopPort()} / ${native_.getAirPlayPort()}")
            receiverRunning = true
        }

        return START_STICKY
    }

    override fun onDestroy() {
        if (receiverRunning) {
            mdns.stop()
            native_.stopReceiver()
            video.stop()
            audio.stop()
        }
        releaseLocks()
        AirPlayNativeImpl.onConnectionChanged = null
        super.onDestroy()
    }

    private fun acquireLocks() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$TAG:wake").apply { acquire() }

        val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "$TAG:wifi").apply { acquire() }

        wm.createMulticastLock("$TAG:mcast").acquire()
    }

    private fun releaseLocks() {
        wakeLock?.release(); wakeLock = null
        wifiLock?.release(); wifiLock = null
    }

    private fun createNotificationChannel() {
        val ch = NotificationChannel(CHANNEL_ID, "AirPlay Receiver",
            NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("AirCast Receiver")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()

    private fun updateNotification(text: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        const val EXTRA_SURFACE = "surface"
        const val EXTRA_NAME    = "name"
        const val EXTRA_MAC     = "mac"
        const val EXTRA_PORT    = "port"

        private const val TAG        = "AirPlayService"
        private const val NOTIF_ID   = 1
        private const val CHANNEL_ID = "aircast_receiver"
    }
}
