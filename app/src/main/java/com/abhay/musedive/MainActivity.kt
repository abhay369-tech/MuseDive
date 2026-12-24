package com.abhay.musedive

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 1 fixed screen. AntiGem review fixes:
 * - Log limit (50 line) — pehle bina limit badhta tha.
 * - Service ON/OFF par live status update (onStateChanged callback).
 * - Battery Unrestricted ka direct button (Vivo/OriginOS kill se bachav).
 * - Floating bubble show/hide button: dusri app ke upar se screen padho.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var log: TextView
    private val logLines = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun text(s: String, size: Float = 16f) = TextView(this).apply {
            text = s; textSize = size; setPadding(0, pad / 2, 0, pad / 2)
        }
        fun button(s: String, click: () -> Unit) = Button(this).apply {
            text = s; setOnClickListener { click() }
        }

        root.addView(text("MuseDive — Phase 1 fixed (sirf screen padhna)", 20f))
        status = text(""); root.addView(status)

        root.addView(button("1) Accessibility Settings kholo") {
            logLine("Accessibility Settings kholi")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("2) Battery Unrestricted karo (Vivo ke liye zaroori)") {
            logLine("Battery settings kholi")
            try {
                startActivity(Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })
        root.addView(button("3) Chalu karo") {
            MuseDiveService.stopped = false
            logLine("Chalu kiya")
            refreshStatus()
        })
        root.addView(button("⛔ STOP — padhna band karo") {
            MuseDiveService.stopped = true
            MuseDiveService.instance?.hideBubble()
            logLine("STOP dabaya, bubble bhi band")
            refreshStatus()
        })
        root.addView(button("4) Floating bubble dikhao / chhupao (👁)") {
            val svc = MuseDiveService.instance
            when {
                svc == null -> output.text =
                    "Service ON nahi hai. Pehle step 1 se MuseDive ON karo."
                svc.isBubbleShown() -> { svc.hideBubble(); logLine("Bubble chhupaya") }
                else -> {
                    svc.showBubble()
                    output.text = "Bubble aa gaya 👁 — ab koi dusri app kholo, " +
                        "bubble dabao, usi app ki screen padhi jayegi. " +
                        "Bubble ghaseet (drag) bhi sakte ho, panel dabane se band hoga."
                    logLine("Bubble dikhaya")
                }
            }
            refreshStatus()
        })
        root.addView(button("5) Yahi screen padho (test)") {
            val svc = MuseDiveService.instance
            if (svc == null) {
                output.text = "Service ON nahi hai. Pehle step 1 se MuseDive ON karo."
            } else {
                val lines = svc.snapshotText()
                output.text = lines.joinToString("\n")
                logLine("Screen padhi: ${lines.size} line")
            }
        })

        root.addView(text("Screen par jo dikha:", 18f))
        output = text("Abhi kuch nahi padha."); root.addView(output)
        root.addView(text("Log (aakhri 50):", 18f))
        log = text(""); root.addView(log)

        setContentView(ScrollView(this).apply { addView(root) })
        logLine("App khula")
    }

    override fun onResume() {
        super.onResume()
        // Service ON/OFF hote hi status live badle.
        MuseDiveService.onStateChanged = { runOnUiThread { refreshStatus() } }
        refreshStatus()
    }

    override fun onPause() {
        MuseDiveService.onStateChanged = null
        super.onPause()
    }

    private fun refreshStatus() {
        if (!::status.isInitialized) return
        val svc = MuseDiveService.instance
        status.text = when {
            svc == null -> "Halat: Service BAND hai — step 1 se ON karo."
            MuseDiveService.stopped ->
                "Halat: Service ON hai, par STOP laga hai. 'Chalu karo' dabao."
            svc.isBubbleShown() ->
                "Halat: ON + chalu + bubble dikh raha hai. Dusri app kholo, 👁 dabao."
            else -> "Halat: ON + chalu hai. Bubble dikhakar dusri app padho."
        }
    }

    private fun logLine(s: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logLines.addFirst("[$time] $s")
        while (logLines.size > 50) logLines.removeLast() // memory bloat band
        if (::log.isInitialized) log.text = logLines.joinToString("\n")
    }
}
