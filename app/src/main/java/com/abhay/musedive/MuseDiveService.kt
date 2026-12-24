package com.abhay.musedive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.accessibility.*
import android.widget.*
import kotlin.math.abs

/** MuseDive Phase 2 V5 — Jarvis/Ultron orb + action engine + confirm gate. Local only, no INTERNET. */
class MuseDiveService : AccessibilityService() {
    companion object {
        @Volatile var instance: MuseDiveService? = null
        @Volatile var stopped = true
        @Volatile var lastPackage: String? = null
        @Volatile var onStateChanged: (() -> Unit)? = null
    }
    private var wm: WindowManager? = null
    private var orb: OrbView? = null
    private var panel: LinearLayout? = null
    private var confirmView: LinearLayout? = null
    private var panelText: TextView? = null
    private var torchOn = false
    private val main = Handler(Looper.getMainLooper())
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() { instance = this; onStateChanged?.invoke() }
    override fun onInterrupt() {}
    override fun onDestroy() { hideBubble(); instance = null; stopped = true; onStateChanged?.invoke(); super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        val cls = e.className?.toString().orEmpty()
        if (pkg == packageName || pkg == "com.android.systemui") return
        if (pkg.contains("inputmethod") || cls.contains("InputMethod")) return
        lastPackage = pkg
    }
    private fun recycle(n: AccessibilityNodeInfo?) {
        if (n != null && Build.VERSION.SDK_INT < 33) @Suppress("DEPRECATION") n.recycle()
    }
    private fun foregroundRoot(): AccessibilityNodeInfo? {
        // V6: panel khud focus le leta hai, isliye active window apna panel hota hai.
        // Apni package hamesha chhodo; peeche wali asli app (lastPackage) chuno,
        // warna sabse badi application window. Warna panel khud ko padh-padha kar loop banta tha.
        try {
            var best: AccessibilityNodeInfo? = null; var bestArea = -1L
            for (w in (windows ?: emptyList())) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val r = w.root ?: continue
                val pkg = r.packageName?.toString()
                if (pkg == null || pkg == packageName || pkg == "com.android.systemui") { recycle(r); continue }
                if (pkg == lastPackage) { recycle(best); return r }
                val b = Rect(); w.getBoundsInScreen(b)
                val area = b.width().toLong() * b.height()
                if (area > bestArea) { recycle(best); best = r; bestArea = area } else recycle(r)
            }
            if (best != null) return best
        } catch (_: Exception) {}
        val r = rootInActiveWindow
        return if (r?.packageName?.toString() == packageName) { recycle(r); null } else r
    }
    fun currentPackage(): String? {
        val r = foregroundRoot(); val pkg = r?.packageName?.toString() ?: lastPackage; recycle(r); return pkg
    }
    data class NodeItem(val index: Int, val label: String, val kind: String, val x: Int, val y: Int)
    fun snapshotItems(max: Int = 120): Pair<String?, List<NodeItem>> {
        val root = foregroundRoot() ?: return null to emptyList()
        val pkg = root.packageName?.toString() ?: lastPackage
        val out = mutableListOf<NodeItem>(); val seen = HashSet<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int, parentClick: Boolean) {
            if (n == null || out.size >= max || depth > 25) return
            val click = n.isClickable || parentClick
            if (n.isVisibleToUser && !n.isPassword) {
                val shown = n.text?.toString()?.trim().orEmpty()
                    .ifEmpty { n.contentDescription?.toString()?.trim().orEmpty() }
                if (shown.isNotEmpty()) {
                    val r = Rect(); n.getBoundsInScreen(r)
                    if (seen.add("$shown|${r.centerX()},${r.centerY()}")) {
                        val kind = when { n.isEditable -> "edit"; click -> "btn"; n.isScrollable -> "scroll"; else -> "txt" }
                        var label = shown
                        if (n.isCheckable) label += if (n.isChecked) " [ON]" else " [OFF]"
                        if (!n.isEnabled) label += " [disabled]"
                        out += NodeItem(out.size, label.take(90), kind, r.centerX(), r.centerY())
                    }
                }
            }
            for (i in 0 until n.childCount) { val ch = n.getChild(i); walk(ch, depth + 1, click); recycle(ch) }
        }
        walk(root, 0, false); recycle(root); return pkg to out
    }
    fun snapshotText(): List<String> {
        if (stopped) return listOf("⏸ STOP laga hai — CHALU dabao.")
        val (pkg, items) = snapshotItems()
        if (SafetyGate.check(pkg, "read", null) == SafetyGate.Decision.BLOCK)
            return listOf("⛔ Blocked app ($pkg) — screen nahi padhunga.")
        val lines = items.map { "[${it.index}] ${it.kind} \"${it.label}\" (${it.x},${it.y})" }
        return listOf("◉ $pkg") + lines.ifEmpty { listOf("(text nahi mila)") }
    }
    private fun gesture(points: List<Pair<Float, Float>>, dur: Long = 120) {
        val path = Path(); path.moveTo(points[0].first, points[0].second)
        points.drop(1).forEach { path.lineTo(it.first, it.second) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, dur)).build(), null, null)
    }
    fun tapAt(x: Int, y: Int) = gesture(listOf(x.toFloat() to y.toFloat()), 80)
    fun swipe(down: Boolean) {
        val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
        val x = w / 2f; val a = if (down) h * .75f else h * .30f; val b = if (down) h * .30f else h * .75f
        gesture(listOf(x to a, x to b), 320)
    }
    private fun findNode(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = foregroundRoot() ?: return null
        var found: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || found != null || d > 25) return
            if (n.isVisibleToUser && match(n)) { found = AccessibilityNodeInfo.obtain(n); return }
            for (i in 0 until n.childCount) { val ch = n.getChild(i); walk(ch, d + 1); recycle(ch) }
        }
        walk(root, 0); recycle(root); return found
    }
    private fun clickNodeOrParent(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(n)
        repeat(6) {
            val c = cur ?: return false
            if (c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            val parent = c.parent; recycle(c); cur = parent
        }
        return false
    }
    fun tapLabel(label: String): String {
        val node = findNode {
            it.text?.toString()?.contains(label, true) == true ||
            it.contentDescription?.toString()?.contains(label, true) == true
        } ?: return "❌ \"$label\" screen par nahi mila."
        val r = Rect(); node.getBoundsInScreen(r)
        val ok = clickNodeOrParent(node); recycle(node)
        if (!ok) tapAt(r.centerX(), r.centerY())
        return "👆 Tap: \"$label\""
    }
    fun typeText(text: String): String {
        val node = findNode { it.isEditable && it.isFocused } ?: findNode { it.isEditable }
            ?: return "❌ Type ki jagah nahi mili — pehle box tap karo."
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args); recycle(node)
        return if (ok) "⌨️ Likha: \"$text\"" else "❌ Type nahi hua."
    }
    fun openApp(name: String): String {
        val known = mapOf("youtube" to "com.google.android.youtube", "chrome" to "com.android.chrome",
            "settings" to "com.android.settings", "instagram" to "com.instagram.android",
            "telegram" to "org.telegram.messenger", "camera" to "com.android.camera")
        val key = name.lowercase().trim()
        var pkg = known.entries.firstOrNull { key.contains(it.key) }?.value
        if (pkg == null) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pkg = packageManager.queryIntentActivities(intent, 0)
                .firstOrNull { it.loadLabel(packageManager).toString().contains(name, true) }
                ?.activityInfo?.packageName
        }
        if (pkg == null) return "❌ \"$name\" app nahi mila."
        if (SafetyGate.isBlockedPackage(pkg)) return "⛔ Blocked app — nahi kholunga."
        // V7: QUERY_ALL_PACKAGES ke saath saari apps dikhengi. Teen tareeke try karo:
        // 1) getLaunchIntentForPackage  2) queryIntentActivities se exact component
        // 3) MAIN/LAUNCHER + setPackage. Error me V7 tag + asli wajah dikhegi,
        // taaki pata chale naya version chal raha hai ya purana.
        var launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            val probe = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            val hit = packageManager.queryIntentActivities(probe, 0).firstOrNull()
            if (hit != null) launch = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(pkg, hit.activityInfo.name))
            else launch = probe
        }
        return try {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(launch)
            "🚀 V7 Khola: $name"
        } catch (e: Exception) {
            "❌ V7 App nahi khula ($pkg): ${e.javaClass.simpleName} ${e.message}"
        }
    }
    fun runCommand(raw: String, result: (String) -> Unit) {
        val cmd = raw.trim(); if (cmd.isEmpty()) return
        if (stopped) { result("⏸ STOP laga hai — CHALU dabao."); return }
        val decision = SafetyGate.check(currentPackage(),
            if (cmd.startsWith("type", true)) "type" else "action", cmd)
        if (decision == SafetyGate.Decision.BLOCK) { result("⛔ Blocked — ye nahi karunga."); return }
        if (decision == SafetyGate.Decision.CONFIRM) {
            showConfirm(cmd) { execute(cmd, result) }; result("⚠️ Confirm popup dekho…"); return
        }
        execute(cmd, result)
    }
    private fun closePanel() {
        panel?.let { runCatching { wm?.removeView(it) } }; panel = null; panelText = null
    }
    private fun execute(cmd: String, result: (String) -> Unit) {
        val low = cmd.lowercase()
        // V6: panel screen ka 72% dhakta tha — scroll/tap panel par hi padta tha.
        // Action se pehle panel band; tap/type/scroll ke baad nayi screen ke saath wapas.
        val reopen = low.contains("scroll") || low.startsWith("tap ") || low.startsWith("type ") || low.startsWith("likho ")
        if (!low.contains("torch")) closePanel()
        val msg = when {
            low == "back" || low == "piche" -> { performGlobalAction(GLOBAL_ACTION_BACK); "◀ Back" }
            low == "home" -> { performGlobalAction(GLOBAL_ACTION_HOME); "⌂ Home" }
            low == "recents" -> { performGlobalAction(GLOBAL_ACTION_RECENTS); "▦ Recents" }
            low == "notifications" -> { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); "🔔 Notifications" }
            low.contains("scroll down") || low == "neeche" -> { swipe(true); "⬇ Scroll down" }
            low.contains("scroll up") || low == "upar" -> { swipe(false); "⬆ Scroll up" }
            low.startsWith("open ") -> openApp(cmd.drop(5))
            low.endsWith(" kholo") -> openApp(cmd.dropLast(5))
            low.startsWith("tap ") -> {
                val q = cmd.drop(4).trim(); val idx = q.toIntOrNull()
                if (idx != null) {
                    val item = snapshotItems().second.getOrNull(idx)
                    if (item == null) "❌ Number $idx nahi hai."
                    else { tapAt(item.x, item.y); "👆 Tap [${item.index}] ${item.label}" }
                } else tapLabel(q)
            }
            low.startsWith("type ") -> typeText(cmd.drop(5))
            low.startsWith("likho ") -> typeText(cmd.drop(6))
            low.contains("torch") -> try {
                val cm = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it)
                        .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                if (id == null) "❌ Torch nahi mili."
                else { torchOn = !torchOn; cm.setTorchMode(id, torchOn); if (torchOn) "🔦 Torch ON" else "🔦 Torch OFF" }
            } catch (e: Exception) { "❌ Torch error: ${e.message}" }
            else -> "🤔 Samjha nahi. Try: open youtube / tap Search / scroll down / back"
        }
        result(msg)
        if (reopen) main.postDelayed({ if (panel == null && !stopped) togglePanel() }, 900)
    }
    private fun glass(radius: Int, fill: Int, stroke: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat(); setColor(fill); setStroke(dp(1), stroke)
    }
    fun showBubble() {
        if (orb != null) return
        val w = getSystemService(WINDOW_SERVICE) as WindowManager; wm = w
        val view = OrbView(this).apply { active = !stopped; contentDescription = "MuseDive orb" }
        val size = dp(72)
        val params = WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.END; x = dp(10); y = dp(180) }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var downTime = 0L; var moved = false
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; downTime = e.eventTime; startX = params.x; startY = params.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (downX - e.rawX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (!moved && abs(dx) + abs(dy) > slop * 2) moved = true
                    if (moved) { params.x = startX + dx; params.y = startY + dy; runCatching { w.updateViewLayout(view, params) } }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved && e.eventTime - downTime < 600) {
                    v.performClick()
                    // V6: orb dabana hi user ki haan hai — STOP apne aap hat jayega.
                    if (panel == null) { stopped = false; view.active = true }
                    togglePanel()
                }; true }
                MotionEvent.ACTION_CANCEL -> { moved = false; true }
                else -> false
            }
        }
        view.setOnClickListener {}
        w.addView(view, params); orb = view
    }
    fun hideBubble() {
        val w = wm ?: return
        listOf<View?>(panel, confirmView, orb).forEach { v -> v?.let { runCatching { w.removeView(it) } } }
        panel = null; confirmView = null; orb = null; panelText = null
    }
    fun isBubbleShown() = orb != null
    private fun refreshPanel() { panelText?.text = snapshotText().joinToString("\n") }
    private fun chip(label: String, cmd: String, status: TextView) = TextView(this).apply {
        text = label; setTextColor(Color.rgb(140, 240, 255)); textSize = 13f
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = glass(20, Color.argb(40, 0, 229, 255), Color.argb(120, 0, 229, 255))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
        setOnClickListener { runCommand(cmd) { status.text = it } }
    }
    private fun togglePanel() {
        val w = wm ?: return
        panel?.let { runCatching { w.removeView(it) }; panel = null; panelText = null; return }
        val status = TextView(this).apply {
            text = if (stopped) "◉ V7 · STOP — CHALU dabao" else "◉ V7 · Online — command likho"
            setTextColor(Color.rgb(0, 229, 255)); textSize = 13f; setPadding(dp(16), dp(8), dp(16), 0)
        }
        val title = TextView(this).apply {
            text = "M U S E D I V E  ·  V7"; setTextColor(Color.WHITE); textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.25f; setPadding(dp(16), dp(14), dp(16), 0)
        }
        val input = EditText(this).apply {
            hint = "open youtube · tap Search · scroll down…"
            setHintTextColor(Color.rgb(110, 140, 160)); setTextColor(Color.WHITE); textSize = 15f
            background = glass(14, Color.argb(60, 255, 255, 255), Color.argb(90, 0, 229, 255))
            setPadding(dp(14), dp(10), dp(14), dp(10)); isSingleLine = true
        }
        val go = Button(this).apply {
            text = "▶ RUN"; setTextColor(Color.BLACK); textSize = 14f
            background = glass(14, Color.rgb(0, 229, 255), Color.rgb(0, 229, 255))
            setOnClickListener { runCommand(input.text.toString()) { status.text = it } }
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(8), dp(12), 0)
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(go, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        }
        val chips1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(4), dp(8), 0)
            addView(chip("◀ Back", "back", status)); addView(chip("⌂ Home", "home", status))
            addView(chip("⬇ Scroll", "scroll down", status)); addView(chip("⬆ Scroll", "scroll up", status))
        }
        val chips2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0)
            addView(chip("▶ YouTube", "open youtube", status))
            addView(chip("⚙ Settings", "open settings", status)); addView(chip("🔦 Torch", "torch", status))
        }
        val tv = TextView(this).apply {
            text = snapshotText().joinToString("\n"); setTextColor(Color.rgb(200, 230, 240))
            textSize = 12.5f; typeface = Typeface.MONOSPACE; setPadding(dp(16), dp(10), dp(16), dp(16))
        }
        panelText = tv
        fun smallBtn(label: String, click: () -> Unit) = Button(this).apply {
            text = label; setTextColor(Color.rgb(140, 240, 255)); textSize = 12f
            background = glass(12, Color.argb(35, 0, 229, 255), Color.argb(100, 0, 229, 255))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
            setOnClickListener { click() }
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(6), dp(12), dp(12))
            addView(smallBtn(if (stopped) "▶ CHALU" else "⛔ STOP") {
                stopped = !stopped; orb?.active = !stopped
                status.text = if (stopped) "◉ STOP — sab band" else "◉ Online"
                (getChildAt(0) as Button).text = if (stopped) "▶ CHALU" else "⛔ STOP"; refreshPanel()
            })
            addView(smallBtn("↻ Refresh") { refreshPanel() })
            addView(smallBtn("📋 Copy") {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("MuseDive", tv.text)); status.text = "✓ Copied"
            })
            addView(smallBtn("✖ Close") { togglePanel() })
        }
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(24, Color.argb(242, 4, 14, 24), Color.argb(160, 0, 229, 255))
            addView(title); addView(status); addView(inputRow); addView(chips1); addView(chips2)
            addView(ScrollView(this@MuseDiveService).apply { addView(tv) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(footer)
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            (resources.displayMetrics.heightPixels * 0.72).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 0, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.CENTER }
        runCatching { w.addView(rootLayout, params); panel = rootLayout }
    }
    private fun showConfirm(cmd: String, onAllow: () -> Unit) {
        val w = wm ?: return
        confirmView?.let { runCatching { w.removeView(it) } }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(18), dp(20), dp(18))
            background = glass(24, Color.argb(248, 24, 6, 10), Color.rgb(255, 70, 70))
            addView(TextView(this@MuseDiveService).apply {
                text = "⚠️ CONFIRM KARO"; setTextColor(Color.rgb(255, 90, 90)); textSize = 17f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            })
            addView(TextView(this@MuseDiveService).apply {
                text = "\"$cmd\"\n\nYe sensitive ho sakta hai. Pakka karu?"
                setTextColor(Color.WHITE); textSize = 15f; setPadding(0, dp(10), 0, dp(14))
            })
            val row = LinearLayout(this@MuseDiveService).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Button(this@MuseDiveService).apply {
                text = "✖ CANCEL"; setTextColor(Color.WHITE)
                background = glass(14, Color.argb(60, 255, 255, 255), Color.GRAY)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) }
                setOnClickListener { confirmView?.let { runCatching { w.removeView(it) } }; confirmView = null }
            })
            row.addView(Button(this@MuseDiveService).apply {
                text = "✓ ALLOW"; setTextColor(Color.WHITE)
                background = glass(14, Color.rgb(200, 40, 40), Color.rgb(255, 70, 70))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener {
                    confirmView?.let { runCatching { w.removeView(it) } }; confirmView = null; onAllow()
                }
            })
            addView(row)
        }
        val params = WindowManager.LayoutParams((resources.displayMetrics.widthPixels * 0.86).toInt(), -2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 0, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.CENTER }
        runCatching { w.addView(box, params); confirmView = box }
    }
}
