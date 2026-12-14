package com.sara.assistant

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/** Foreground service: app background mein ho tab bhi voice session, reconnect, tools aur "Hey Sara" sunna chalte rahen. */
class SaraService : Service() {
    private var wl: PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null
    private var glow: View? = null

    /** Edge Glow: doosri apps ke upar bhi kinaron par roshni (overlay permission ho to). */
    private fun showGlow() {
        try {
            if (glow != null || !Store.b("edgeglow", true) || !Settings.canDrawOverlays(this)) return
            val v = EdgeGlowView(this)
            val lp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT)
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(v, lp)
            glow = v
        } catch (e: Exception) { }
    }

    private fun hideGlow() {
        try { glow?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } } catch (e: Exception) { }
        glow = null
    }

    companion object {
        @Volatile var glowActive = false
        @Volatile var running = false
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun notif(): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, SaraService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val wake = WakeWord.enabled()
        return Notification.Builder(this, "sara")
            .setContentTitle(if (wake && !Brain.active) "SARA \"Hey Sara\" sun rahi hai" else "SARA background mein active hai")
            .setContentText("Tap karke app kholo").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi).addAction(android.R.drawable.ic_media_pause, "Band karo", stop).build()
    }

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        try { Store.init(this) } catch (_: Throwable) { }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("sara", "SARA", NotificationManager.IMPORTANCE_LOW))
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(1, notif())
        } catch (e: Exception) {
            // background se mic-service shuru karna Android ne roka: chupchap band, crash nahi
            Brain.logd("service foreground nahi ban saki: ${e.message}")
            stopSelf()
            return
        }
        running = true
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sara:live").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        } catch (e: Exception) { }
        // background mein Wi-Fi sust/band na ho (Gemini Live websocket na toote)
        try {
            wifi = (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager)
                .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sara:wifi").apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) { }
        showGlow()
        glowActive = glow != null
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "stop") {
            Store.put("wake", false)       // notification se "Band karo" = sab band, "Hey Sara" bhi
            WakeWord.disarm()
            Brain.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) return START_NOT_STICKY
        try { getSystemService(NotificationManager::class.java).notify(1, notif()) } catch (_: Exception) { }
        if (i?.getBooleanExtra("wake", false) == true && WakeWord.enabled()) WakeWord.arm(this)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        WakeWord.disarm()
        hideGlow()
        glowActive = false
        try { wl?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        try { wifi?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        super.onDestroy()
    }
}
