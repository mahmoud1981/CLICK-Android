package com.click.driver

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/** Reads visible Jeeny offer text only. It never presses the accept button. */
class JeenyAccessibilityService : AccessibilityService() {
    private var lastFingerprint = ""
    private var lastPostedAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != JeenyNotificationListener.JEENY_PACKAGE) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) return

        val root = rootInActiveWindow ?: return
        val lines = mutableListOf<String>()
        collectText(root, lines)
        val screenText = lines.joinToString(" ").trim()
        if (screenText.isBlank()) return
        val fingerprint = screenText.hashCode().toString()
        val now = System.currentTimeMillis()
        if (fingerprint == lastFingerprint && now - lastPostedAt < 8_000) return
        lastFingerprint = fingerprint
        lastPostedAt = now

        val ride = RideParser.parse(screenText)
        val prefs = getSharedPreferences("click_settings", Context.MODE_PRIVATE)
        val minFare = prefs.getString("min_fare", "1")?.toDoubleOrNull() ?: 1.0
        val maxPickup = prefs.getString("max_pickup", "5")?.toDoubleOrNull() ?: 5.0
        val minRate = prefs.getString("min_rate", "0.35")?.toDoubleOrNull() ?: 0.35

        if (ride.fare != null && ride.fare < minFare) return
        if (ride.pickupKm != null && ride.pickupKm > maxPickup) return

        val complete = ride.fare != null && ride.pickupKm != null && ride.tripKm != null && ride.totalKm != null && ride.totalKm > 0
        val rate = if (complete) ride.fare!! / ride.totalKm!! else null
        if (rate != null && rate < minRate) return

        val message = buildString {
            append(if (complete) "طلب يطابق شروط CLICK مبدئياً" else "طلب جديد — بيانات غير مكتملة")
            ride.fare?.let { append(" • الأجرة ").append(String.format(Locale.US, "%.2f", it)).append(" د.أ") }
            ride.pickupKm?.let { append(" • الوصول ").append(String.format(Locale.US, "%.2f", it)).append(" كم") }
            ride.tripKm?.let { append(" • الرحلة ").append(String.format(Locale.US, "%.2f", it)).append(" كم") }
            rate?.let { append(" • العائد ").append(String.format(Locale.US, "%.2f", it)).append(" د.أ/كم") }
            if (!complete) append(" • راجع المسافة الإجمالية يدوياً")
        }
        postClickAlert(message)
    }

    private fun collectText(node: AccessibilityNodeInfo, out: MutableList<String>) {
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
        for (i in 0 until node.childCount) node.getChild(i)?.let { child ->
            collectText(child, out)
            child.recycle()
        }
    }

    private fun postClickAlert(message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = "click_matches"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "تنبيهات CLICK", NotificationManager.IMPORTANCE_HIGH))
        }
        val launch = packageManager.getLaunchIntentForPackage(JeenyNotificationListener.JEENY_PACKAGE)
            ?: Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(this, 21, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else Notification.Builder(this)
        manager.notify(2101, builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("CLICK — فحص طلب جيني").setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message)).setContentIntent(pending).setAutoCancel(true).build())
    }

    override fun onInterrupt() = Unit
}
