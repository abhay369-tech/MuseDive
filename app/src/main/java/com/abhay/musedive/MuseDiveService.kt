package com.abhay.musedive

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/**
 * MuseDive Phase 1 fixed — sirf "aankh", tap/type ab bhi nahi
 * (canPerformGestures=false). AntiGem review ki kamiyan sudhari:
 * 1) Floating bubble (TYPE_ACCESSIBILITY_OVERLAY, extra permission nahi):
 *    dusri app ke upar rehkar wahi screen padhta hai — pehle sirf
 *    MuseDive ki apni screen padhti thi.
 * 2) isVisibleToUser filter + dedupe + compact indexed format.
 * 3) flagReportViewIds (viewIdResourceName) aur
 *    flagRetrieveInteractiveWindows (windows list) ab sach me use hote hain.
 * 4) lastPackage keyboard/SystemUI/apni app se overwrite nahi hota.
 * 5) API <33 par node.recycle().
 * 6) SafetyGate.check() ab padhne se pehle call hota hai.
 */
class MuseDiveService : AccessibilityService() {

    companion object {
        @Volatile var instance: MuseDiveService? = null
        @Volatile var stopped: Boolean = true
        @Volatile var lastPackage: String? = null
        /** MainActivity live status ke liye. */
        @Volatile var onStateChanged: (() -> Unit)? = null
    }

    private var windowManager: WindowManager? = null
    private var bubble: Button? = null
    private var panel: LinearLayout? = null

    override fun onServiceConnected() {
        instance = this
        onStateChanged?.invoke()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        hideBubble()
        instance = null
        stopped = true
        onStateChanged?.invoke()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()
        // Keyboard, notification shade, SystemUI aur apni app asli app ko
        // overwrite na karein — warna blocklist check galat ho jata tha.
        if (pkg == packageName || pkg == "com.android.systemui") return
        if (pkg.contains("inputmethod") || cls.contains("InputMethod")) return
        if (pkg == "com.google.android.inputmethod.latin" ||
            pkg.startsWith("com.touchtype.swiftkey")) return
        lastPackage = pkg
    }

    /**
     * Apni overlay/app chhodkar saamne wali asli app ka root.
     * v3 fix: sirf isActive/isFocused window (split-screen/PiP me galat
     * window nahi padhegi). Caller root ka malik hai — use ke baad
     * recycle(root) caller karega (API <33 par).
     */
    private fun foregroundRoot(): AccessibilityNodeInfo? {
        try {
            // Active/focused pehle, baaki baad me — par chunna sirf
            // active/focused me se hai; koi na mile to fallback neeche.
            val sorted = (windows ?: emptyList())
                .sortedByDescending { it.isActive || it.isFocused }
            for (w in sorted) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                if (!w.isActive && !w.isFocused) continue
                val root = w.root ?: continue
                val pkg = root.packageName?.toString()
                if (pkg != null && pkg != packageName) return root
                recycle(root)
            }
        } catch (_: Exception) { /* windows na mile to neeche fallback */ }
        // Fallback: active window ka root (caller recycle karega).
        return rootInActiveWindow
    }

    fun currentPackage(): String? {
        val root = foregroundRoot()
        val pkg = root?.packageName?.toString() ?: lastPackage
        // v3 fix: rootInActiveWindow dobara mat bulao — har call ek naya
        // AccessibilityNodeInfo banata hai jo recycle nahi hota tha (leak).
        recycle(root)
        return pkg
    }

    private fun recycle(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < 33) {
            @Suppress("DEPRECATION") node.recycle()
        }
    }

    fun snapshotText(maxNodes: Int = 120): List<String> {
        if (stopped) return listOf("⏸ MuseDive ruka hai. Pehle app me 'Chalu karo' dabao.")
        val root = foregroundRoot()
            ?: return listOf("Screen nahi mili. Koi app kholo, phir dobara try karo.")
        val pkg = root.packageName?.toString() ?: lastPackage
        // SafetyGate.check ab sach me call hota hai (pehle dead code tha).
        if (SafetyGate.check(pkg, "read", null) == SafetyGate.Decision.BLOCK) {
            recycle(root)
            return listOf("⛔ Ye app block list me hai ($pkg). MuseDive iski screen nahi padhega.")
        }
        val out = mutableListOf("📱 App: ${pkg ?: "?"}")
        val seen = HashSet<String>()
        var index = 0
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || index >= maxNodes || depth > 25) return
            // Hidden/off-screen nodes junk bhar dete the — sirf visible.
            if (node.isVisibleToUser && !node.isPassword) {
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val shown = text.ifEmpty { desc }
                if (shown.isNotEmpty()) {
                    val r = Rect(); node.getBoundsInScreen(r)
                    val key = "$shown|${r.centerX()},${r.centerY()}"
                    if (seen.add(key)) {
                        val kind = when {
                            node.isEditable -> "edit"
                            node.isClickable -> "btn"
                            else -> "txt"
                        }
                        val id = node.viewIdResourceName
                            ?.substringAfterLast('/')?.let { " id:$it" } ?: ""
                        // Compact indexed format: AI ke liye chhota/fast.
                        out += "[$index] $kind \"$shown\" (${r.centerX()},${r.centerY()})$id"
                        index++
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                walk(child, depth + 1)
                recycle(child)
            }
        }
        walk(root, 0)
        recycle(root)
        if (out.size == 1) out += "(Is screen par padhne layak text nahi mila.)"
        return out
    }

    // ---- Floating bubble: dusri app ke upar se screen padhna ----
    fun showBubble() {
        if (bubble != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val btn = Button(this).apply {
            text = "👁"
            setBackgroundColor(Color.argb(220, 20, 20, 20))
            setTextColor(Color.WHITE)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 24; y = 240 }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var downTime = 0L; var moved = false
        // V4 BUG FIX: pehle threshold sirf 24 raw px tha (~9dp) — aam tap
        // me ungli itna hil hi jati hai, isliye tap "drag" samjha jata tha
        // aur panel khulta hi nahi tha (video me yahi dikha). Ab system
        // touch-slop (dp-based) use hota hai, aur drag shuru hone se pehle
        // bubble hilta bhi nahi.
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; downTime = e.eventTime
                    startX = params.x; startY = params.y; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (downX - e.rawX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (!moved && abs(dx) + abs(dy) > slop * 2) moved = true
                    if (moved) {
                        params.x = startX + dx; params.y = startY + dy
                        runCatching { wm.updateViewLayout(btn, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dist = abs(e.rawX - downX) + abs(e.rawY - downY)
                    if (!moved && dist <= slop * 2 && e.eventTime - downTime < 600) {
                        v.performClick(); togglePanel()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> { moved = false; true }
                else -> false
            }
        }
        btn.setOnClickListener { /* tap upar touch listener me handle hota hai */ }
        wm.addView(btn, params)
        bubble = btn
    }

    fun hideBubble() {
        val wm = windowManager ?: return
        panel?.let { runCatching { wm.removeView(it) } }; panel = null
        bubble?.let { runCatching { wm.removeView(it) } }; bubble = null
    }

    fun isBubbleShown(): Boolean = bubble != null

    private fun togglePanel() {
        val wm = windowManager ?: return
        panel?.let { runCatching { wm.removeView(it) }; panel = null; return }
        val lines = runCatching { snapshotText() }
            .getOrElse { listOf("⚠️ Screen padhne me error: ${it.message}") }
        val tv = TextView(this).apply {
            text = lines.joinToString("\n")
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(32, 16, 32, 32)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@MuseDiveService).apply {
                text = "↻ Refresh"
                setOnClickListener {
                    tv.text = runCatching { snapshotText() }
                        .getOrElse { listOf("⚠️ Error: ${it.message}") }
                        .joinToString("\n")
                }
            })
            addView(Button(this@MuseDiveService).apply {
                text = "📋 Copy"
                setOnClickListener {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("MuseDive", tv.text))
                    text = "✓ Copied"
                }
            })
            addView(Button(this@MuseDiveService).apply {
                text = "✖ Close"
                setOnClickListener { togglePanel() }
            })
        }
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 15, 15, 15))
            addView(header)
            addView(ScrollView(this@MuseDiveService).apply { addView(tv) })
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            (resources.displayMetrics.heightPixels * 0.6).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        runCatching { wm.addView(rootLayout, params); panel = rootLayout }
    }
}
