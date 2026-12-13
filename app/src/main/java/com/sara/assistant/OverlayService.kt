package com.sara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageView
import kotlin.math.abs

/**
 * Overlay: SARA app peeche chali jati hai aur screen par ek floating gol icon rehta hai (kheench kar kahin bhi rakh sakte ho).
 * Icon dabao -> SARA wahin se khulti hai jahan chhori thi. "doosri apps ke upar dikhao" ki ijazat chahiye.
 */
class OverlayService : Service() {
    companion object { @Volatile var running = false }

    private var wm: WindowManager? = null
    private var bubble: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { shutdown(); return START_NOT_STICKY }
        try { startFg() } catch (e: Exception) { shutdown(); return START_NOT_STICKY }
        if (!Settings.canDrawOverlays(this)) { shutdown(); return START_NOT_STICKY }
        if (bubble == null) showBubble()
        running = true
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("sara_overlay", "SARA overlay", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 2,
            Intent(this, OverlayService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val n = Notification.Builder(this, "sara_overlay")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("SARA overlay chalu hai")
            .setContentText("Floating icon dabao ya yahan tap karo: SARA khul jayegi")
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Band karo", stop)
            .build()
        if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(3, n)
    }

    private fun showBubble() {
        val dm = resources.displayMetrics
        val size = (58 * dm.density).toInt()
        val img = ImageView(this).apply {
            setImageResource(R.drawable.sara_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1B1240.toInt())
                setStroke((2 * dm.density).toInt(), 0xFFA78BFA.toInt())
            }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            elevation = 8 * dm.density
        }
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = dm.heightPixels / 3
        }
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        img.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val mx = e.rawX - tx
                    val my = e.rawY - ty
                    if (abs(mx) > 12f || abs(my) > 12f) moved = true
                    if (moved) {
                        lp.x = (sx + mx).toInt(); lp.y = (sy + my).toInt()
                        try { wm?.updateViewLayout(v, lp) } catch (_: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openApp()
                    else {
                        lp.x = if (lp.x + size / 2 < dm.widthPixels / 2) 0 else dm.widthPixels - size
                        try { wm?.updateViewLayout(v, lp) } catch (_: Exception) { }
                    }
                    true
                }
                else -> false
            }
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try { wm?.addView(img, lp); bubble = img } catch (e: Exception) { shutdown() }
    }

    private fun openApp() {
        try {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) { }
        shutdown()
    }

    private fun removeBubble() {
        try { bubble?.let { wm?.removeView(it) } } catch (_: Exception) { }
        bubble = null
    }

    private fun shutdown() {
        removeBubble()
        running = false
        try { stopForeground(true) } catch (_: Exception) { }
        stopSelf()
    }

    override fun onDestroy() { removeBubble(); running = false; super.onDestroy() }
}
