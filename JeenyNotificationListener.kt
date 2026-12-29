package com.click.driver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Locale

class JeenyNotificationListener : NotificationListenerService() {
    companion object {
        const val JEENY_PACKAGE = "me.com.easytaxista"
        private const val CHANNEL = "click_matches"
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != JEENY_PACKAGE) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = buildString {
            append(extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty())
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { append(" ").append(it) }
            append(" ").append(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty())
        }.trim()
        val parsed = RideParser.parse("$title $body")
        if (title.isBlank() && body.isBlank()) return

        val prefs = getSharedPreferences("click_settings", Context.MODE_PRIVATE)
        val minFare = prefs.getString("min_fare", "1")?.toDoubleOrNull() ?: 1.0
        val maxPickup = prefs.getString("max_pickup", "5")?.toDoubleOrNull() ?: 5.0
        val minRate = prefs.getString("min_rate", "0.35")?.toDoubleOrNull() ?: 0.35

        val fareKnown = parsed.fare != null
        val pickupKnown = parsed.pickupKm != null
        val rateKnown = parsed.fare != null && parsed.totalKm != null && parsed.totalKm > 0.0
        val fareOk = fareKnown && parsed.fare!! >= minFare
        val pickupOk = pickupKnown && parsed.pickupKm!! <= maxPickup
        val rateOk = rateKnown && parsed.fare!! / parsed.totalKm!! >= minRate

        val decision = when {
            fareKnown && !fareOk -> "غير مطابقة: الأجرة أقل من الحد"
            pickupKnown && !pickupOk -> "غير مطابقة: مسافة الوصول أكبر من الحد"
            rateKnown && !rateOk -> "غير مطابقة: العائد لكل كم أقل من المطلوب"
            fareOk && pickupOk && rateOk -> "مطابقة لشروطك"
            else -> "بيانات غير مكتملة — راجع الطلب يدوياً"
        }
        if (decision.startsWith("غير مطابقة")) return

        val detail = buildString {
            append(decision)
            parsed.fare?.let { append(" • الأجرة: ").append(String.format(Locale.US, "%.2f", it)).append(" د.أ") }
            parsed.pickupKm?.let { append(" • الوصول: ").append(it).append(" كم") }
            if (rateKnown) append(" • العائد: ").append(String.format(Locale.US, "%.2f", parsed.fare!! / parsed.totalKm!!)).append("/كم")
        }
        showClickNotification(if (decision == "مطابقة لشروطك") "رحلة مطابقة لشروطك" else "طلب جديد — تحقق من البيانات", detail)
    }

    private fun showClickNotification(title: String, body: String) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "تنبيهات CLICK", NotificationManager.IMPORTANCE_HIGH))
        }
        val launch = packageManager.getLaunchIntentForPackage(JEENY_PACKAGE) ?: Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(this, 10, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).build()
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }
}

data class ParsedRide(val fare: Double?, val pickupKm: Double?, val tripKm: Double?) {
    val totalKm: Double? get() = if (pickupKm != null && tripKm != null) pickupKm + tripKm else null
}

object RideParser {
    private fun normalize(s: String): String {
        val arabic = "٠١٢٣٤٥٦٧٨٩"
        val persian = "۰۱۲۳۴۵۶۷۸۹"
        return s.map { c ->
            when {
                arabic.indexOf(c) >= 0 -> ('0'.code + arabic.indexOf(c)).toChar()
                persian.indexOf(c) >= 0 -> ('0'.code + persian.indexOf(c)).toChar()
                c == '٫' -> '.'
                c == '،' -> ','
                else -> c
            }
        }.joinToString("").lowercase(Locale.ROOT)
    }

    private fun firstNumber(text: String, patterns: List<Regex>): Double? {
        for (pattern in patterns) {
            val match = pattern.find(text) ?: continue
            match.groupValues.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    fun parse(raw: String): ParsedRide {
        val s = normalize(raw)
        val fare = firstNumber(s, listOf(
            Regex("""(?:jod|jd|د\.?ا|دينار|fare|الأجرة|الاجرة|السعر)\s*[:\-]?\s*([0-9]+(?:\.[0-9]+)?)"""),
            Regex("""([0-9]+(?:\.[0-9]+)?)\s*(?:jod|jd|د\.?ا|دينار)""")
        ))
        // Jeeny's offer screen may show pickup distance as metres, e.g. "يبعد 540م".
        val pickupKm = firstNumber(s, listOf(
            Regex("""(?:يبعد|تبعد|pickup|pick.?up|استلام|الوصول|الى الراكب|إلى الراكب)\D{0,18}([0-9]+(?:\.[0-9]+)?)\s*(?:متر|م|meters?|m)"""),
            Regex("""(?:يبعد|تبعد|pickup|pick.?up|استلام|الوصول|الى الراكب|إلى الراكب)\D{0,18}([0-9]+(?:\.[0-9]+)?)\s*(?:km|كم|كيلومتر)""")
        ))?.let { value ->
            val unitText = Regex("""(?:يبعد|تبعد|pickup|pick.?up|استلام|الوصول|الى الراكب|إلى الراكب)\D{0,18}[0-9]+(?:\.[0-9]+)?\s*(متر|م|meters?|m|km|كم|كيلومتر)""").find(s)?.groupValues?.getOrNull(1)
            if (unitText in listOf("متر", "م", "meter", "meters", "m")) value / 1000.0 else value
        }
        val trip = firstNumber(s, listOf(
            Regex("""(?:trip distance|distance of trip|مسافة الرحلة|المسافة الإجمالية)\D{0,18}([0-9]+(?:\.[0-9]+)?)\s*(?:km|كم|كيلومتر)""")
        ))
        return ParsedRide(fare, pickupKm, trip)
    }
}
