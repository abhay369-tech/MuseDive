package com.abhay.musedive

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*

/** MuseDive V5 — Jarvis/Ultron dark UI, gol orb hero. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var orb: OrbView
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun glass(r: Int, fill: Int, stroke: Int) = GradientDrawable().apply {
        cornerRadius = dp(r).toFloat(); setColor(fill); setStroke(dp(1), stroke)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(28), dp(20), dp(28)); setBackgroundColor(Color.rgb(3, 10, 18))
        }
        orb = OrbView(this)
        root.addView(orb, LinearLayout.LayoutParams(dp(190), dp(190)))
        root.addView(TextView(this).apply {
            text = "M U S E D I V E"; textSize = 26f; setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.3f
            gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0)
        })
        root.addView(TextView(this).apply {
            text = "PHASE 3 · SKYDIVE CORE · V11"; textSize = 12f; setTextColor(Color.rgb(0, 229, 255))
            letterSpacing = 0.35f; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(14))
        })
        status = TextView(this).apply {
            textSize = 14f; setTextColor(Color.rgb(160, 220, 235)); gravity = Gravity.CENTER
            background = glass(16, Color.argb(35, 0, 229, 255), Color.argb(110, 0, 229, 255))
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        fun btn(label: String, primary: Boolean = false, click: () -> Unit) {
            root.addView(Button(this).apply {
                text = label; textSize = 15f
                setTextColor(if (primary) Color.BLACK else Color.rgb(160, 240, 255))
                background = if (primary) glass(16, Color.rgb(0, 229, 255), Color.rgb(0, 229, 255))
                    else glass(16, Color.argb(30, 0, 229, 255), Color.argb(110, 0, 229, 255))
                setPadding(dp(16), dp(13), dp(16), dp(13)); setOnClickListener { click() }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        btn("◉  ORB DIKHAO / CHHUPAO", true) {
            val svc = MuseDiveService.instance
            when {
                svc == null -> output.text = "Pehle Accessibility me MuseDive ON karo."
                svc.isBubbleShown() -> svc.hideBubble()
                else -> { MuseDiveService.stopped = false; svc.showBubble()
                    output.text = "Orb aa gaya ◉ — dusri app kholo, orb dabao, command likho:\nyoutube kholo · 🎤 bolo · tap Search · scroll down · help" }
            }; refresh()
        }
        btn("🎤  Mic Permission (Hindi voice ke liye)") {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1)
            output.text = "Mic Allow karo, phir orb panel me 🎤 Bolo dabakar Hindi me bolo:\n\"YouTube kholo\" · \"gana roko\" · \"alarm 7 baje\""
        }
        btn("⚙  Accessibility Settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("🔋  Battery Unrestricted (Vivo)") {
            try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        // V11 AI Brain: optional key, sirf is phone me private save. Chat me kabhi mat bhejo.
        root.addView(TextView(this).apply {
            text = "🧠 AI BRAIN (optional, Skydive-style)"; textSize = 15f
            setTextColor(Color.rgb(0, 229, 255)); setPadding(dp(6), dp(14), dp(6), dp(6))
        })
        fun field(hint: String, value: String, password: Boolean = false) = EditText(this).apply {
            this.hint = hint; setText(value); setHintTextColor(Color.rgb(110,140,160))
            setTextColor(Color.WHITE); textSize = 13f; isSingleLine = true
            if (password) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = glass(12, Color.argb(40,255,255,255), Color.argb(90,0,229,255))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        val epField = field("Endpoint (OpenAI/OpenRouter/nabh)", AiBrain.endpoint(this))
        val modelField = field("Model (gpt-4o-mini / gpt-oss-20b…)", AiBrain.model(this))
        val keyField = field("API Key yahan dalo (chat me kabhi nahi)", "", true)
        root.addView(epField); root.addView(modelField); root.addView(keyField)
        btn("🧠  AI Key Save Karo") {
            if (keyField.text.isBlank() && !AiBrain.hasKey(this)) output.text = "Pehle key dalo dost. Key na ho to bhi local commands chalenge."
            else {
                AiBrain.save(this, epField.text.toString(), modelField.text.toString(),
                    keyField.text.toString().ifBlank { AiBrain.prefs(this).getString("key","").orEmpty() })
                keyField.setText("")
                output.text = "🧠 AI Brain taiyaar! Orb panel me likho/bolo:\nai youtube me lofi music search karo\nai settings me wifi kholo\nchutku ek joke sunao\n\nNote: AI use karne par screen ka text tumhare chune provider ko jata hai. Bank/UPI/WhatsApp screen kabhi nahi bhejte."
            }
        }
        btn("🗑  AI Key Hatao") { AiBrain.clear(this); output.text = "AI key hata di. Ab sab local chalega." }
        btn("⛔  STOP — sab band") {
            MuseDiveService.stopped = true; MuseDiveService.instance?.hideBubble(); refresh()
        }
        output = TextView(this).apply {
            text = "V11 me 300+ commands hain dost! Orb panel me \"help\" likho — saari list category-wise milegi.\n\nV11 Commands: koi bhi app naam se kholo (youtube / insta / termux…)\n🎤 Hindi voice · tap <naam> · <naam> dabao · type/likho · scroll/swipe\nback · home · screenshot · lock · volume · gana play/pause/next\nalarm 7 baje · timer 5 minute · google/youtube/maps par search\ntime · battery · apps (saari list) · help · phir se multi-step\n\nSafety: bank/UPI/WhatsApp blocked, send/delete/pay/call par CONFIRM."
            textSize = 13f; setTextColor(Color.rgb(140, 180, 200)); setPadding(dp(6), dp(12), dp(6), 0)
        }
        root.addView(output)
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(3, 10, 18)); addView(root) })
    }
    override fun onResume() {
        super.onResume()
        MuseDiveService.onStateChanged = { runOnUiThread { refresh() } }; refresh()
    }
    override fun onPause() { MuseDiveService.onStateChanged = null; super.onPause() }
    private fun refresh() {
        if (!::status.isInitialized) return
        val svc = MuseDiveService.instance
        orb.active = svc != null && !MuseDiveService.stopped
        status.text = when {
            svc == null -> "◌ OFFLINE — Accessibility ON karo"
            MuseDiveService.stopped -> "◉ STANDBY — STOP laga hai"
            svc.isBubbleShown() -> "◉ ONLINE — orb screen par hai"
            else -> "◉ ONLINE — orb dikhao"
        }
    }
}
