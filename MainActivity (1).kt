package com.click.driver

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import android.graphics.Typeface
import android.view.Gravity

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("click_settings", MODE_PRIVATE) }
    private lateinit var fare: EditText
    private lateinit var pickup: EditText
    private lateinit var rate: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 36, 32, 28)
            setBackgroundColor(0xFF101820.toInt())
        }
        root.addView(TextView(this).apply {
            text = "CLICK"; textSize = 30f; setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "مساعد سائق جيني • النسخة الأولية"; textSize = 15f
            setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
        })
        root.addView(space())
        fare = field(root, "أقل أجرة (دينار)", prefs.getString("min_fare", "1") ?: "1")
        pickup = field(root, "أقصى مسافة وصول (كم)", prefs.getString("max_pickup", "5") ?: "5")
        rate = field(root, "أقل عائد لكل كم (دينار)", prefs.getString("min_rate", "0.35") ?: "0.35")

        root.addView(Button(this).apply {
            text = "حفظ الإعدادات"
            setOnClickListener {
                val f = fare.text.toString().toDoubleOrNull()
                val p = pickup.text.toString().toDoubleOrNull()
                val r = rate.text.toString().toDoubleOrNull()
                if (f == null || p == null || r == null || f < 0 || p < 0 || r < 0) {
                    Toast.makeText(this@MainActivity, "أدخل أرقاماً صحيحة", Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putString("min_fare", f.toString())
                        .putString("max_pickup", p.toString())
                        .putString("min_rate", r.toString()).apply()
                    Toast.makeText(this@MainActivity, "تم حفظ الإعدادات", Toast.LENGTH_SHORT).show()
                }
            }
        })
        root.addView(Button(this).apply {
            text = "تفعيل صلاحية قراءة الإشعارات"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "تفعيل قراءة شاشة طلب جيني"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        status = TextView(this).apply { textSize = 14f; setTextColor(0xFFFFFFFF.toInt()) }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "اختبار قراءة صورة الطلب المرسلة"
            setOnClickListener {
                val sample = "JOD 1.50 يبعد 540م يبعد 3 دقائق رحلة 10 دقائق"
                val parsed = RideParser.parse(sample)
                val result = buildString {
                    append("نتيجة الاختبار التجريبي\n")
                    append("الأجرة: ").append(parsed.fare?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "غير مقروءة").append(" دينار\n")
                    append("مسافة الوصول: ").append(parsed.pickupKm?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "غير مقروءة").append(" كم\n")
                    append("مسافة الرحلة: ").append(parsed.tripKm?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "غير ظاهرة في الصورة").append("\n")
                    append("القرار: البيانات غير مكتملة؛ لن نصنف الطلب مطابقاً قبل معرفة مسافة الرحلة.")
                }
                status.text = result
            }
        })
        root.addView(Button(this).apply {
            text = "فتح تطبيق جيني"
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage(JeenyNotificationListener.JEENY_PACKAGE)
                if (launch != null) startActivity(launch)
                else Toast.makeText(this@MainActivity, "تطبيق جيني للسائقين غير مثبت أو اسم الحزمة مختلف", Toast.LENGTH_LONG).show()
            }
        })
        root.addView(space())
        root.addView(TextView(this).apply {
            text = "مهم: CLICK لا يقبل الرحلة تلقائياً. يقرأ النص الظاهر وينبهك، ثم تراجع الطلب وتضغط قبول بنفسك."
            textSize = 13f; setTextColor(0xFFFFFFFF.toInt())
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        if (::status.isInitialized) {
            val accessibilityEnabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.contains("$packageName/com.click.driver.JeenyAccessibilityService") == true
            status.text = "الإشعارات: ${if (enabled) "مفعّلة" else "غير مفعّلة"}\nقراءة شاشة جيني: ${if (accessibilityEnabled) "مفعّلة" else "غير مفعّلة"}"
        }
    }

    private fun field(parent: LinearLayout, title: String, value: String): EditText {
        parent.addView(TextView(this).apply {
            text = title; setTextColor(0xFFFFFFFF.toInt()); textSize = 15f
        })
        return EditText(this).apply {
            setText(value); setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFFBBBBBB.toInt())
            parent.addView(this)
        }
    }
    private fun space() = TextView(this).apply { text = " "; textSize = 8f }
}
