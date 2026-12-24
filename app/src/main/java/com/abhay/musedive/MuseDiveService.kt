package com.abhay.musedive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import java.io.ByteArrayOutputStream
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.app.SearchManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.view.*
import android.view.accessibility.*
import android.widget.*
import kotlin.math.abs
import org.json.JSONObject

/** MuseDive Phase 6 V14 — Jarvis/Ultron orb + action engine + confirm gate. Skydive-style: local commands + optional AI brain loop. */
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

    override fun onServiceConnected() { instance = this; initVoice(); onStateChanged?.invoke() }
    override fun onInterrupt() {}
    override fun onDestroy() { voiceSession=false; continuousMic?.stop(); hideMicIndicator(); recognizer?.destroy(); tts?.shutdown(); hideBubble(); instance = null; stopped = true; onStateChanged?.invoke(); super.onDestroy() }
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
    fun tapAt(x: Int, y: Int) = gesture(listOf(x.toFloat() to y.toFloat()), 60)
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
    // ---------- V12: saari apps, Hindi naam, voice, zyada commands ----------
    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    private val aliases = mapOf(
        "yutub" to "youtube", "yt" to "youtube", "insta" to "instagram",
        "gram" to "instagram", "tg" to "telegram", "browser" to "chrome",
        "setting" to "settings", "setings" to "settings", "photo" to "gallery",
        "photos" to "gallery", "tasveer" to "gallery", "file" to "files",
        "ghadi" to "clock", "hisab" to "calculator", "calc" to "calculator",
        "naksha" to "maps", "map" to "maps", "mail" to "gmail",
        "playstore" to "play store", "gana" to "spotify", "music" to "spotify",
        "call" to "phone", "dialer" to "phone", "sms" to "messages",
        "message" to "messages", "sampark" to "contacts", "note" to "notes",
        "train" to "where is my train", "rail" to "irctc", "x" to "twitter")
    private val knownPkgs = mapOf(
        "youtube" to "com.google.android.youtube", "chrome" to "com.android.chrome",
        "settings" to "com.android.settings", "instagram" to "com.instagram.android",
        "telegram" to "org.telegram.messenger", "camera" to "com.android.camera",
        "gmail" to "com.google.android.gm", "maps" to "com.google.android.apps.maps",
        "drive" to "com.google.android.apps.docs", "play store" to "com.android.vending",
        "spotify" to "com.spotify.music", "facebook" to "com.facebook.katana",
        "snapchat" to "com.snapchat.android", "netflix" to "com.netflix.mediaclient",
        "amazon" to "in.amazon.mShop.android.shopping", "flipkart" to "com.flipkart.android",
        "meesho" to "com.meesho.supply", "zomato" to "com.application.zomato",
        "swiggy" to "in.swiggy.android", "ola" to "com.olacabs.customer",
        "uber" to "com.ubercab", "irctc" to "cris.org.in.prs.ima",
        "github" to "com.github.android", "chatgpt" to "com.openai.chatgpt",
        "termux" to "com.termux", "whatsapp" to "com.whatsapp",
        "calculator" to "com.android.calculator2", "clock" to "com.android.deskclock",
        "calendar" to "com.google.android.calendar", "contacts" to "com.android.contacts",
        "messages" to "com.google.android.apps.messaging", "phone" to "com.android.dialer",
        "gallery" to "com.android.gallery3d", "files" to "com.android.documentsui")
    private fun launcherApps(): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .distinctBy { it.second }.sortedBy { it.first.lowercase() }
    }
    /** Naam se app dhundo: exact > shuru > beech me. Score 0 = nahi mila. */
    private fun matchApp(rawName: String): Triple<String, String, Int>? {
        var name = rawName.lowercase().trim().removeSuffix(" app").trim()
        aliases[name]?.let { name = it }
        val q = norm(name); if (q.isEmpty()) return null
        var best: Triple<String, String, Int>? = null
        for ((label, pkg) in launcherApps()) {
            val l = norm(label)
            val score = when {
                l == q -> 100; l.startsWith(q) -> 85; q.startsWith(l) && l.length > 2 -> 80
                l.contains(q) -> 65; q.contains(l) && l.length > 2 -> 60; else -> 0 }
            if (score > (best?.third ?: 0)) best = Triple(label, pkg, score)
        }
        if (best != null && best.third >= 60) return best
        knownPkgs[name]?.let { return Triple(name, it, 55) }
        knownPkgs.entries.firstOrNull { name.contains(it.key) }
            ?.let { return Triple(it.key, it.value, 50) }
        return best?.takeIf { it.third > 0 }
    }
    fun openApp(name: String): String {
        val hit = matchApp(name) ?: return "❌ V14 \"$name\" app nahi mila. \"apps\" likho, saari list dikhegi."
        val (label, pkg, _) = hit
        if (SafetyGate.isBlockedPackage(pkg)) return "⛔ Blocked app ($label) — nahi kholunga."
        var launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            val probe = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            val hitAct = packageManager.queryIntentActivities(probe, 0).firstOrNull()
            launch = if (hitAct != null) Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(pkg, hitAct.activityInfo.name)) else probe
        }
        return try {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(launch); "🚀 V14 Khola: $label"
        } catch (e: Exception) {
            "❌ V14 App nahi khula ($label): ${e.javaClass.simpleName} ${e.message}"
        }
    }
    private fun appsText(): String {
        val apps = launcherApps()
        return "📱 Saari apps (${apps.size}) — naam bolo/likho, khul jayegi:\n" +
            apps.joinToString("\n") { (label, pkg) ->
                (if (SafetyGate.isBlockedPackage(pkg)) "⛔ " else "• ") + label }
    }
    private fun helpText(filter: String = "") = CommandCatalog.helpText(filter)
    // ----- Hindi voice: sunna (mic) + bolna (TTS) -----
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var voiceOn = true
    private var recognizer: SpeechRecognizer? = null
    private fun initVoice() {
        if (tts != null) return
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("hi", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    tts?.setLanguage(Locale.ENGLISH)
                // Companionable jaisi warm male feel: phone TTS se best match, pitch/rate tune.
                // (Asli chutku voice clone nahi hai — wo cloud voice hai, ye offline phone voice hai.)
                tts?.setPitch(0.88f); tts?.setSpeechRate(0.96f)
                runCatching {
                    tts?.voices?.firstOrNull { v ->
                        v.locale.language == "hi" && v.name.contains("male", true)
                    }?.let { tts?.voice = it }
                }
                ttsReady = true
            }
        }
    }
    // ===== V14 VOICE ENGINE: AudioRecord lagatar mic, BEEP/RESTART LOOP BAND =====
    @Volatile var voiceSession = false
    @Volatile private var listening = false
    @Volatile private var micTestMode = false
    private var voiceLang = "hi-IN"
    private var langFallbackTried = false
    private var voiceErrors = 0
    private var sessionResult: ((String) -> Unit)? = null
    private var micIndicator: TextView? = null
    private var heardBanner: TextView? = null
    // V14: ek hi mic, lagatar khula. Restart loop aur beep hamesha ke liye band.
    private var continuousMic: ContinuousMic? = null
    @Volatile private var micProcessing = false
    /** Chhote sound effects — code se bante hain, file size zero. */
    private fun sfx(kind: String) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
            when (kind) {
                "start" -> { /* V14: mic par beep bilkul nahi */ }
                "ok" -> tg.startTone(ToneGenerator.TONE_PROP_ACK, 180)
                "error" -> tg.startTone(ToneGenerator.TONE_PROP_NACK, 220)
                "confirm" -> tg.startTone(ToneGenerator.TONE_PROP_PROMPT, 200)
                else -> { }
            }
        }
    }
    private fun showMicIndicator(text: String) {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager; wm = w
        val tv = micIndicator ?: TextView(this).also { v ->
            v.setTextColor(Color.WHITE); v.textSize = 17f
            v.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            v.gravity = Gravity.CENTER; v.setPadding(dp(18), dp(12), dp(18), dp(12))
            v.background = glass(28, Color.argb(235, 190, 20, 20), Color.rgb(255, 90, 90))
            val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT)
                .apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(36) }
            runCatching { w.addView(v, lp) }; micIndicator = v
        }
        tv.text = text; tv.visibility = View.VISIBLE
    }
    private fun hideMicIndicator() {
        micIndicator?.let { runCatching { wm?.removeView(it) } }; micIndicator = null
    }
    /** Suna hua text BADA dikhao — user ko pakka pata chale kya suna. */
    private fun showHeard(text: String) {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager; wm = w
        heardBanner?.let { runCatching { w.removeView(it) } }
        val tv = TextView(this).apply {
            this.text = text; setTextColor(Color.WHITE); textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER; setPadding(dp(20), dp(14), dp(20), dp(14))
            background = glass(20, Color.argb(240, 4, 40, 30), Color.rgb(0, 255, 170))
        }
        val lp = WindowManager.LayoutParams((resources.displayMetrics.widthPixels * 0.92).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(110) }
        runCatching { w.addView(tv, lp) }; heardBanner = tv
        main.postDelayed({ if (heardBanner === tv) {
            runCatching { w.removeView(tv) }; heardBanner = null } }, 5000)
    }
    private fun voiceErrorText(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "🎤 Mic permission nahi mili — MuseDive app kholo, Allow karo. (code $code)"
        SpeechRecognizer.ERROR_NO_MATCH ->
            "🎤 Awaaz aayi par shabd samjha nahi — saaf bolo, phone munh ke paas rakho. (code $code)"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "🎤 Kuch suna hi nahi — beep ke baad turant bolo. (code $code)"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "🎤 Network problem — voice ke liye internet chahiye, Wi-Fi/data check karo. (code $code)"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            "🎤 Mic busy hai — ek second ruk kar phir bolo. (code $code)"
        SpeechRecognizer.ERROR_AUDIO ->
            "🎤 Mic se awaaz nahi aa rahi — koi aur app mic use kar raha hoga, use band karo. (code $code)"
        SpeechRecognizer.ERROR_CLIENT ->
            "🎤 Voice service band ho gayi — phir try karo. (code $code)"
        SpeechRecognizer.ERROR_SERVER ->
            "🎤 Voice server jawab nahi de raha — thodi der baad try karo. (code $code)"
        12, 13 -> "🎤 Hindi voice pack nahi mila — English (en-IN) se try kar raha hu. (code $code)"
        else -> "🎤 Voice error code $code — phir try karo."
    }
    /** Mic level meter — Abhay ko live dikhe ki awaaz ja rahi hai. */
    private fun showMicLevel(level: Float, speaking: Boolean) {
        val bars = (level * 10).toInt().coerceIn(0, 10)
        val meter = "█".repeat(bars) + "░".repeat(10 - bars)
        showMicIndicator(if (speaking) "🔴 BOL RAHE HO  $meter" else "🎤 SUN RAHA HU  $meter")
    }
    /** TTS khatm hote hi sunna jaari — mic kabhi band/restart nahi hota. */
    private fun resumeMicAfterSpeech() {
        main.postDelayed(object : Runnable {
            override fun run() {
                if (!voiceSession) return
                if (tts?.isSpeaking == true || micProcessing) main.postDelayed(this, 350)
                else { continuousMic?.resume(); orb?.mode = 1
                    showMicIndicator("🎤 SUN RAHA HU  ░░░░░░░░░░") }
            }
        }, 500)
    }
    fun startVoiceSession(result: (String) -> Unit) {
        stopped = false; orb?.active = true; sessionResult = result
        if (!AiBrain.hasKey(this)) {
            // Key na ho to lagatar session nahi — ek baar push-to-talk, restart kabhi nahi.
            voiceSession = false
            result("🎤 Kuch bhi bolne par samajhne ke liye free Gemini key chahiye dost — app me \"Gemini Free\" preset se key dalo (chat me kabhi nahi). Bina key sirf fixed command chalega, ek baar sun raha hu, bolo…")
            listenOnce(result); return
        }
        if (voiceSession && continuousMic?.isRunning == true) {
            result("🎙 Voice session pehle se CHALU hai — bolo dost, sun raha hu."); return
        }
        voiceSession = true; voiceErrors = 0; orb?.mode = 1
        continuousMic?.stop()
        val mic = ContinuousMic(this,
            onLevel = { level, speaking -> main.post { if (voiceSession && !micProcessing) showMicLevel(level, speaking) } },
            onUtterance = { wav -> main.post { handleUtterance(wav) } },
            onError = { msg -> main.post { voiceSession = false; hideMicIndicator(); result(msg) } })
        continuousMic = mic
        if (!mic.start()) { voiceSession = false; return }
        result("🎙 Voice session CHALU — mic lagatar khula hai, beep nahi aayegi. Step by step bolo. Band: \"session band karo\"")
        showMicIndicator("🎤 SUN RAHA HU  ░░░░░░░░░░")
        speak("Voice session chalu dost, bolo kya karu", force = true)
    }
    /**
     * V14 AI-FIRST: awaaz khatm -> fresh screenshot + screen list + awaaz
     * EK saath AI dimaag ko. AI matlab samjhe, goal banaye, phir aiGoal loop
     * screen dekh-dekh kar kaam kare. Fixed 318-command matcher yahan NAHI
     * chalta — wo sirf bina-key fallback hai.
     */
    private fun handleUtterance(wav: ByteArray) {
        val result = sessionResult ?: { panelText?.text = it }
        if (!voiceSession) return
        micProcessing = true; orb?.mode = 3
        showMicIndicator("🟠 SAMAJH RAHA HU…")
        val blocked = SafetyGate.isBlockedPackage(currentPackage())
        val screen = if (blocked) null else snapshotText().joinToString("\n")
        val recent = history.takeLast(4).joinToString(" | ").ifEmpty { "koi nahi" }
        captureScreenshot { jpeg ->
            Thread {
                val reply = runCatching {
                    AiBrain.askAudioScreen(this, wav, screen,
                        if (blocked) null else jpeg, agentMode, recent) }
                main.post {
                    micProcessing = false
                    if (!voiceSession) return@post
                    reply.onFailure {
                        result("🎤 Samajh nahi aaya dost: ${it.message} — phir bolo, sun raha hu.")
                        speak("Samajh nahi aaya dost, phir bolo")
                        resumeMicAfterSpeech(); return@post
                    }
                    val raw = reply.getOrDefault("")
                    val json = runCatching {
                        JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1))
                    }.getOrNull()
                    val heard = json?.optString("heard")?.trim().orEmpty().ifEmpty { raw.trim() }
                    val goal = json?.optString("goal")?.trim().orEmpty()
                    val chatReply = json?.optString("reply")?.trim().orEmpty()
                    if (heard.isEmpty() && goal.isEmpty()) { resumeMicAfterSpeech(); return@post }
                    showHeard("🎤 Suna: \"$heard\"")
                    result("🎤 Suna: \"$heard\"")
                    history.add(heard); if (history.size > 30) history.removeAt(0)
                    stopped = false; orb?.active = true
                    val low = (goal + " " + heard).lowercase()
                    when {
                        goal.equals("session band karo", true) ||
                        low.contains("session band") || low.contains("sunna band") -> {
                            stopVoiceSession(result)
                            speak("Session band kar diya dost", force = true) }
                        goal.equals("ruk jao", true) -> {
                            aiRunning = false; aiGeneration++; slowScrolling = false
                            result("⏸ Ruk gaya dost — agla kaam bolo")
                            speak("Ruk gaya dost"); resumeMicAfterSpeech() }
                        low.contains("dekho mode") -> { agentMode = "dekho"
                            result("👀 Dekho mode — sirf samjhaunga"); speak("Dekho mode chalu")
                            resumeMicAfterSpeech() }
                        low.contains("madad mode") -> { agentMode = "madad"
                            result("🤝 Madad mode — poochh kar karunga"); speak("Madad mode chalu")
                            resumeMicAfterSpeech() }
                        low.contains("khud karo mode") || low.contains("khud mode") -> {
                            agentMode = "khud"
                            result("🚀 Khud karo mode — khud karunga"); speak("Khud karo mode chalu")
                            resumeMicAfterSpeech() }
                        goal.isNotEmpty() -> {
                            result("🧠 Samjha: $goal")
                            aiGoal(goal, result); resumeMicAfterSpeech() }
                        chatReply.isNotEmpty() -> {
                            result("🧠 $chatReply"); speak(chatReply)
                            resumeMicAfterSpeech() }
                        else -> resumeMicAfterSpeech()
                    }
                }
            }.start()
        }
    }
    fun stopVoiceSession(result: ((String) -> Unit)? = null) {
        voiceSession = false; listening = false; micProcessing = false; orb?.mode = 0
        continuousMic?.stop(); continuousMic = null
        runCatching { recognizer?.cancel() }; hideMicIndicator()
        result?.invoke("⏹ Voice session band — mic band kar diya.")
    }
    fun startMicTest(result: (String) -> Unit) {
        stopped = false
        if (AiBrain.hasKey(this)) {
            // Asli test: continuous mic + level meter, ek utterance par PASS.
            result("🧪 Mic test: bolo kuch bhi — upar level meter hilega, suna hua yahi dikhega…")
            val prev = sessionResult
            sessionResult = { msg ->
                result(msg)
                if (msg.startsWith("🎤 Suna:")) {
                    result("🧪 Mic test PASS ✅ Awaaz saaf ja rahi hai!")
                    stopVoiceSession(); sessionResult = prev
                }
            }
            voiceSession = false; startVoiceSession(sessionResult!!)
        } else {
            micTestMode = true
            result("🧪 Mic test (bina key, ek baar): kuch bolo, suna hua yahi dikhega…")
            listenOnce(result)
        }
    }
    private fun startVoice(result: (String) -> Unit) {
        stopped = false; orb?.active = true
        if (voiceSession) { sessionResult = result
            result("🎙 Session chalu hai — bolo dost, sun raha hu."); return }
        listenOnce(result) // push-to-talk: sirf ek baar, restart kabhi nahi
    }
    private fun listenOnce(result: (String) -> Unit) {
        if (listening) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            voiceSession = false; hideMicIndicator()
            result("🎤 Mic permission nahi hai — MuseDive app kholte hi Allow karo, ya Settings > Apps > MuseDive > Permissions > Microphone ON karo.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceSession = false
            result("❌ Is phone par speech service nahi mili. Settings > Apps > Default apps > Digital assistant / Voice input me Google voice typing chuno, aur Gboard me Hindi voice typing ON karo.")
            return
        }
        tts?.stop() // push-to-talk ek baar: TTS roko, suno, khatm. Restart kabhi nahi.
        listening = true
        runCatching { recognizer?.destroy() }
        val rec = SpeechRecognizer.createSpeechRecognizer(this); recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {
                orb?.mode = 1; // V14: beep nahi showMicIndicator("🔴 🎤 SUN RAHA HU — BOLO")
                result("🔴 Sun raha hu ($voiceLang) — bolo dost…")
            }
            override fun onBeginningOfSpeech() { showMicIndicator("🔴 🎤 SUN LIYA — BOLTE RAHO") }
            override fun onRmsChanged(v: Float) { showMicLevel(((v + 2f) / 12f).coerceIn(0f, 1f), true) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { showMicIndicator("🟠 🎤 SAMAJH RAHA HU…") }
            override fun onError(code: Int) {
                listening = false; hideMicIndicator()
                // hi-IN pack na mile to en-IN fallback, ek baar.
                if ((code == 12 || code == 13) && voiceLang == "hi-IN" && !langFallbackTried) {
                    langFallbackTried = true; voiceLang = "en-IN"
                    orb?.mode = 0; sfx("error"); result(voiceErrorText(code))
                    main.postDelayed({ listenOnce(result) }, 500); return
                }
                orb?.mode = 0; sfx("error"); result(voiceErrorText(code))
                if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    voiceSession = false; return
                }
                voiceErrors++; micTestMode = false
                // V14: error par restart LOOP nahi. Ek baar suna, khatm.
                result("🎤 Phir sunna ho to 🎤 Bolo dabao, ya free key dal kar lagatar session chalu karo.")
            }
            override fun onResults(b: Bundle?) {
                listening = false; hideMicIndicator(); voiceErrors = 0; orb?.mode = 3; sfx("ok")
                val said = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (said.isEmpty()) {
                    result("🎤 Khaali suna — 🎤 Bolo dabakar phir bolo."); return
                }
                // Devanagari -> Hinglish, phir SEEDHA command engine me.
                val cmd = hinglish(said).trim()
                showHeard("🎤 Suna: \"$said\"\n✅ Samjha: $cmd")
                result("🎤 Suna: \"$said\"  →  ✅ Samjha: $cmd")
                if (micTestMode) {
                    micTestMode = false
                    result("🧪 Mic test PASS ✅ Suna: \"$said\" | Samjha: $cmd — voice sahi kaam kar raha hai!")
                    speak("Mic test pass dost, suna $cmd", force = true); return
                }
                // Voice command aate hi STOP khud hate.
                stopped = false; orb?.active = true
                val low = cmd.lowercase()
                if (low.contains("session band") || low.contains("sunna band") ||
                    low == "voice band karo" || low.contains("lagatar band")) {
                    stopVoiceSession(result); speak("Session band kar diya dost", force = true); return
                }
                runCommand(cmd, result)
            }
            override fun onPartialResults(b: Bundle?) {
                val part = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (part.isNotEmpty()) {
                    showMicIndicator("🔴 🎤 \"$part\"")
                    result("🎤 Sun raha hu: \"$part\"…")
                }
            }
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo dost…")
        }
        tts?.stop()
        runCatching { rec.startListening(intent) }.onFailure {
            listening = false; hideMicIndicator()
            result("🎤 Mic shuru nahi hua: ${it.message}")
        }
    }
    private var lastSpoken = ""
    private var lastSpokenAt = 0L
    /**
     * V14 TTS pakad-pakad fix: ek baar me EK chhota vakya, wahi baat
     * dohrana band, jaldi-jaldi bolna band. Pehle har result bolta tha aur
     * QUEUE_FLUSH se awaaz kat-kat kar aati thi — wahi pareshaani thi.
     */
    private fun speak(text: String, force: Boolean = false) {
        if ((!voiceOn && !force) || !ttsReady) return
        var clean = text.replace(Regex("[^\\p{L}\\p{N} .,!?\\-:]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        // Sirf pehla vakya — lambi list kabhi mat bolo.
        val cut = clean.indexOfFirst { it == '.' || it == '!' || it == '?' }
        if (cut in 12..160) clean = clean.substring(0, cut + 1)
        clean = clean.take(140).trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!force && clean.equals(lastSpoken, true) && now - lastSpokenAt < 6000) return
        if (!force && now - lastSpokenAt < 900) return // kat-kat bolna band
        lastSpoken = clean; lastSpokenAt = now
        if (voiceSession) continuousMic?.pause()
        orb?.mode = 2
        tts?.stop()
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "musedive")
        if (voiceSession) resumeMicAfterSpeech()
    }
    // ----- V14: slow scroll, AI loop, auto-search -----
    @Volatile private var slowScrolling = false
    @Volatile private var aiRunning = false
    private val history = mutableListOf<String>()
    // V14 Skydive process: Dekho (sirf samjhaye/pointer) · Madad (poochh kar kare) · Khud (khud kare)
    private var agentMode: String
        get() = getSharedPreferences("musedive", MODE_PRIVATE).getString("mode", "madad") ?: "madad"
        set(v) { getSharedPreferences("musedive", MODE_PRIVATE).edit().putString("mode", v).apply() }
    private fun modeLabel() = when (agentMode) {
        "dekho" -> "👀 Dekho mode"; "khud" -> "🚀 Khud karo mode"; else -> "🤝 Madad mode" }
    private val actionLog = mutableListOf<String>()
    private fun logAction(entry: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).format(Date())
        actionLog.add("[$t] $entry"); if (actionLog.size > 50) actionLog.removeAt(0)
        getSharedPreferences("musedive", MODE_PRIVATE).edit()
            .putString("actionlog", actionLog.joinToString("\n")).apply()
    }
    private fun screenHash() = snapshotText().joinToString("|").hashCode().toString()
    @Volatile private var actionSpeed = 2 // V14 default FAST: 0 deliberate 1 balanced 2 fast
    @Volatile private var planMode=false
    private var customRules=""
    private var overlayView: TextView?=null
    private var pointerView: View?=null
    private var lastScreenHash=""
    private var usageStart=0L
    private var lastCommand=""
    private var speechRate=0.96f
    private fun slowScroll(result: (String) -> Unit) {
        if (slowScrolling) { result("🐢 Dheere scroll chal raha hai — roko bolna ho to 'scroll roko'"); return }
        slowScrolling = true; closePanel()
        fun step() {
            if (!slowScrolling || stopped) { slowScrolling = false; return }
            val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
            gesture(listOf(w/2f to h*0.62f, w/2f to h*0.42f), 900)
            main.postDelayed({ step() }, 1400)
        }
        step(); result("🐢 Dheere-dheere scroll shuru — 'scroll roko' se band")
    }
    private fun scrollUntil(label: String, tapIt: Boolean, result: (String) -> Unit) {
        closePanel(); var tries = 0
        fun step() {
            if (stopped) return
            val hit = snapshotItems().second.firstOrNull { it.label.contains(label, true) }
            if (hit != null) {
                if (tapIt) tapAt(hit.x, hit.y)
                result("🔍 Mil gaya: ${hit.label}" + if (tapIt) " — tap kar diya" else ""); speak("Mil gaya dost, ${hit.label}"); return
            }
            if (++tries > 12) { result("❌ 12 scroll ke baad bhi '$label' nahi mila"); return }
            swipe(true); main.postDelayed({ step() }, 1100)
        }
        step()
    }
    private fun searchInApp(app: String, query: String, result: (String) -> Unit) {
        result(openApp(app)); closePanel()
        main.postDelayed({
            if (stopped) return@postDelayed
            val s = tapLabel("Search")
            main.postDelayed({
                if (stopped) return@postDelayed
                result(typeText(query))
                main.postDelayed({
                    // suggestion/enter: pehla matching result tap try, warna rehne do
                    val hit = snapshotItems().second.firstOrNull {
                        it.kind == "btn" && it.label.contains(query.take(12), true) }
                    if (hit != null) { tapAt(hit.x, hit.y); result("🔎 '$query' khola") }
                    else result("🔎 '$query' likh diya — result dabao")
                }, 1400)
            }, 1200)
        }, 2200)
    }
    @Volatile private var aiGeneration = 0
    /** Screenshot JPEG (max 512px wide, V14 fast) — blocked app par kabhi nahi. */
    private fun captureScreenshot(cb: (ByteArray?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30 || SafetyGate.isBlockedPackage(currentPackage())) { cb(null); return }
        runCatching {
            takeScreenshot(0, { r -> r.run() }, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val bmp = runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        result.hardwareBuffer.close(); soft
                    }.getOrNull()
                    if (bmp == null) { cb(null); return }
                    val scale = 512f / maxOf(bmp.width, 1)
                    val small = if (scale < 1f) Bitmap.createScaledBitmap(
                        bmp, 512, (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
                    val out = ByteArrayOutputStream()
                    small.compress(Bitmap.CompressFormat.JPEG, 50, out)
                    cb(out.toByteArray())
                }
                override fun onFailure(errorCode: Int) { cb(null) }
            })
        }.onFailure { cb(null) }
    }
    /**
     * Skydive-same AI loop: goal -> screenshot + accessibility list -> AI ek
     * command -> safety -> execute -> phir screen. Beech me naya kaam bolo
     * to purana ruk kar naya shuru (steer), "ruk jao" se turant stop.
     */
    private fun aiGoal(goal: String, result: (String) -> Unit) {
        if (!AiBrain.hasKey(this)) {
            result("🧠 AI key nahi hai dost. MuseDive app me upar \"Gemini Free\" ya \"OpenRouter Free\" dabao, free key bana kar wahi dalo (chat me kabhi nahi). Bina key ke local commands chalte rahenge."); return
        }
        if (SafetyGate.isBlockedPackage(currentPackage())) { result("⛔ Blocked app par AI nahi chalega."); return }
        val gen = ++aiGeneration
        val steering = aiRunning
        aiRunning = true; closePanel()
        result(if (steering) "🧠 Theek hai, purana chhod kar naya kaam: $goal"
               else "🧠 Kar raha hu dost: $goal")
        // V14: shuru me bolna band — jawab sirf kaam khatm par, ek vakya.
        var stepNo = 0; var lastCmd = ""; var repeats = 0; val doneSteps = mutableListOf<String>()
        fun loop() {
            if (gen != aiGeneration || !aiRunning || stopped) return
            if (SafetyGate.isBlockedPackage(currentPackage())) {
                aiRunning = false; result("⛔ Blocked app aa gaya, AI ruk gaya."); return }
            if (++stepNo > 15) { aiRunning = false
                result("🧠 15 step ho gaye, ruk raha hu. Phir bolo to aage karunga."); return }
            val screen = snapshotText().joinToString("\n").take(3500)
            captureScreenshot { jpeg ->
                if (gen != aiGeneration || !aiRunning || stopped) return@captureScreenshot
                val system = "Tum MuseDive ho, Android phone agent (Skydive jaisa). User ne fixed command nahi diya, apni baat boli hai — goal ka matlab samjho, khud plan banao. Har step par FRESH screenshot aur screen list milti hai, dono dekho. Har baar SIRF ek step do, kuch aur nahi. " +
                    "Allowed steps: open <app> | tap <label> | tap <number> | type <text> | scroll down | scroll up | swipe left | swipe right | back | home | recents | notifications | volume badhao | volume kam karo | torch chalu | torch band | pointer <label> | wait | DONE <ek chhota Hinglish vakya> | ASK <ek chhota sawal>. " +
                    "SPEED: screen saaf dikhe aur agle 2-5 steps pakke hon to ek saath PLAN do: PLAN: step1 | step2 | step3 — jaise PLAN: open youtube | tap Search | type lofi. Shak ho to sirf ek step do. " +
                    "Process: pehle pichla step CHECK karo screen dekh kar — hua to aage, nahi hua to DUSRA tareeka try karo, wahi command dohrana mat. " +
                    (if (agentMode == "dekho") "DEKHO mode hai: sirf pointer/DONE/ASK do, tap/type bilkul nahi. " else "") +
                    "User rules: " + (getSharedPreferences("musedive", MODE_PRIVATE).getString("rules", "") ?: "") +
                    ". Bank/UPI/WhatsApp/password/OTP kabhi mat chhuo. Send/delete/pay/call par DONE se pehle ASK karo. Hinglish samjho. Orb/panel ko ignore karo."
                val user = "Goal: $goal\nStep: $stepNo/15\nAb tak kiya: " + doneSteps.takeLast(6).joinToString(" -> ").ifEmpty { "kuch nahi" } + "\nScreen list:\n$screen"
                Thread {
                    val reply = runCatching { AiBrain.askVision(this, system, user, jpeg) }
                        .getOrElse { "ASK AI se jawab nahi aaya: ${it.message}" }
                    main.post {
                        if (gen != aiGeneration || !aiRunning || stopped) return@post
                        val cmd = reply.lines().firstOrNull()?.trim().orEmpty()
                        when {
                            cmd.startsWith("DONE", true) -> { aiRunning = false
                                val ans = cmd.drop(4).trim().ifEmpty { "Ho gaya dost" }
                                result("✅ $ans"); speak(ans) }
                            cmd.startsWith("ASK", true) -> { aiRunning = false
                                result("❓ ${cmd.drop(3).trim()}"); speak(cmd.drop(3).trim()) }
                            cmd.equals("wait", true) -> main.postDelayed({ loop() }, 900)
                            cmd.startsWith("PLAN:", true) -> {
                                val steps = cmd.drop(5).split("|").map { it.trim() }
                                    .filter { it.isNotEmpty() }.take(5)
                                if (steps.isEmpty()) { main.postDelayed({ loop() }, 400) }
                                else {
                                    result("🧠 Plan: " + steps.joinToString(" → "))
                                    steps.forEachIndexed { i, st ->
                                        main.postDelayed({
                                            if (gen == aiGeneration && aiRunning && !stopped &&
                                                !SafetyGate.isBlockedPackage(currentPackage())) {
                                                doneSteps.add(st); logAction("🧠 Plan step: $st")
                                                runSingle(st, { /* status */ }, verifyRetry = true)
                                            }
                                        }, i * 800L)
                                    }
                                    main.postDelayed({ loop() }, steps.size * 800L + 700L)
                                }
                            }
                            cmd.isEmpty() -> { aiRunning = false; result("🧠 AI khaali jawab diya, ruk gaya") }
                            else -> {
                                if (cmd == lastCmd) repeats++ else { repeats = 0; lastCmd = cmd }
                                if (repeats >= 2) { aiRunning = false
                                    result("🧠 Ek hi step baar-baar ho raha tha, ruk gaya: $cmd"); return@post }
                                doneSteps.add(cmd); result("🧠 Step $stepNo: $cmd")
                                logAction("🧠 AI step $stepNo: $cmd")
                                if (cmd.startsWith("pointer ", true)) {
                                    val q = cmd.drop(8).trim()
                                    val hit = snapshotItems().second.firstOrNull { it.label.contains(q, true) }
                                    if (hit != null) showPointer(hit.x, hit.y, hit.label)
                                } else runSingle(cmd, { /* status */ }, verifyRetry = true)
                                main.postDelayed({ loop() }, when (actionSpeed) { 0 -> 1400L; 2 -> 500L; else -> 900L })
                            }
                        }
                    }
                }.start()
            }
        }
        loop()
    }
    private fun aiChat(q: String, result: (String) -> Unit) {
        if (!AiBrain.hasKey(this)) { result("🧠 Chat ke liye AI key chahiye — app me AI Brain me dalo. Bina key: help likho."); return }
        result("🧠 Soch raha hu…")
        Thread {
            val ans = runCatching { AiBrain.ask(this,
                "Tum chutku ho, Abhay ke dost. Simple Hinglish me chhota, saaf jawab do.", q) }
                .getOrElse { "AI error: ${it.message}" }
            main.post { result("🧠 $ans"); speak(ans) }
        }.start()
    }
    private fun audio() = getSystemService(AUDIO_SERVICE) as AudioManager
    private fun volume(dir: Int): String {
        audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        return when (dir) {
            AudioManager.ADJUST_RAISE -> "🔊 Volume badhaya"
            AudioManager.ADJUST_LOWER -> "🔉 Volume kam kiya"
            AudioManager.ADJUST_MUTE -> "🔇 Mute"
            else -> "🔊 Unmute" }
    }
    private fun media(key: Int, msg: String): String {
        audio().dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio().dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)); return msg
    }
    private fun openIntent(intent: Intent, msg: String): String = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(intent); msg
    } catch (e: Exception) { "❌ Nahi khula: ${e.javaClass.simpleName}" }
    private fun search(where: String, query: String): String {
        val q = query.trim().removeSuffix("search karo").removeSuffix("search").trim()
        if (q.isEmpty()) return "❌ Kya search karu?"
        return when (where) {
            "youtube" -> openIntent(Intent(Intent.ACTION_SEARCH)
                .setPackage("com.google.android.youtube").putExtra("query", q),
                "🔎 YouTube par: $q")
            "maps", "map" -> openIntent(Intent(Intent.ACTION_VIEW,
                Uri.parse("geo:0,0?q=" + Uri.encode(q))), "🗺️ Maps par: $q")
            "play store", "playstore" -> openIntent(Intent(Intent.ACTION_VIEW,
                Uri.parse("market://search?q=" + Uri.encode(q))), "🛒 Play Store par: $q")
            else -> openIntent(Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, q), "🔎 Google par: $q")
        }
    }
    private fun swipeH(left: Boolean) {
        val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
        val y = h / 2f; val a = if (left) w * .82f else w * .18f; val b = if (left) w * .18f else w * .82f
        gesture(listOf(a to y, b to y), 300)
    }
    private fun tapByQuery(q: String, mode: String): String {
        val idx = q.trim().toIntOrNull()
        val item = if (idx != null) snapshotItems().second.getOrNull(idx) else null
        if (idx != null && item == null) return "❌ Number $idx nahi hai."
        if (item != null) {
            when (mode) {
                "long" -> gesture(listOf(item.x.toFloat() to item.y.toFloat()), 650)
                "double" -> { tapAt(item.x, item.y)
                    main.postDelayed({ tapAt(item.x, item.y) }, 180) }
                else -> tapAt(item.x, item.y)
            }
            return "👆 ${if (mode == "long") "Long press" else if (mode == "double") "Double tap" else "Tap"} [${item.index}] ${item.label}"
        }
        if (mode == "tap") return tapLabel(q.trim())
        val node = findNode {
            it.text?.toString()?.contains(q.trim(), true) == true ||
            it.contentDescription?.toString()?.contains(q.trim(), true) == true
        } ?: return "❌ \"${q.trim()}\" screen par nahi mila."
        val r = Rect(); node.getBoundsInScreen(r); recycle(node)
        if (mode == "long") gesture(listOf(r.centerX().toFloat() to r.centerY().toFloat()), 650)
        else { tapAt(r.centerX(), r.centerY())
            main.postDelayed({ tapAt(r.centerX(), r.centerY()) }, 180) }
        return "👆 ${if (mode == "long") "Long press" else "Double tap"}: \"${q.trim()}\""
    }


    // ---------- V12: 300+ commands ke naye families ----------
    private fun settingsIntent(action: String, msg: String) = openIntent(Intent(action), msg)
    private fun streamVolume(stream: Int, dir: Int, name: String): String {
        audio().adjustStreamVolume(stream, dir, AudioManager.FLAG_SHOW_UI)
        return if (dir == AudioManager.ADJUST_RAISE) "🔊 $name volume badhaya" else "🔉 $name volume kam kiya"
    }
    private fun pinch(out: Boolean): String {
        val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
        val cx = w / 2f; val cy = h / 2f; val near = w * 0.08f; val far = w * 0.32f
        val a1 = if (out) cx - near else cx - far; val b1 = if (out) cx - far else cx - near
        val a2 = if (out) cx + near else cx + far; val b2 = if (out) cx + far else cx + near
        val p1 = Path().apply { moveTo(a1, cy); lineTo(b1, cy) }
        val p2 = Path().apply { moveTo(a2, cy); lineTo(b2, cy) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0, 350))
            .addStroke(GestureDescription.StrokeDescription(p2, 0, 350)).build(), null, null)
        return if (out) "🔍 Zoom in" else "🔍 Zoom out"
    }
    private fun bigSwipe(down: Boolean, times: Int = 1): String {
        val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
        repeat(times) { i ->
            main.postDelayed({
                val a = if (down) h * 0.88f else h * 0.12f
                val b = if (down) h * 0.12f else h * 0.88f
                gesture(listOf(w / 2f to a, w / 2f to b), 380)
            }, i * 450L)
        }
        return if (down) "⬇ Neeche gaya" else "⬆ Upar gaya"
    }
    private fun focusedEditable(): AccessibilityNodeInfo? =
        findNode { it.isEditable && it.isFocused } ?: findNode { it.isEditable }
    private fun editAction(action: Int, msg: String): String {
        val node = focusedEditable() ?: return "❌ Type ki jagah nahi mili — pehle box tap karo."
        val ok = node.performAction(action); recycle(node)
        return if (ok) msg else "❌ Nahi hua, box me text select karo pehle."
    }
    private fun deleteFromText(word: Boolean): String {
        val node = focusedEditable() ?: return "❌ Type ki jagah nahi mili."
        val cur = node.text?.toString().orEmpty(); recycle(node)
        if (cur.isEmpty()) return "⌨️ Box pehle se khaali hai"
        val next = if (word) cur.trimEnd().substringBeforeLast(' ', "") else cur.dropLast(1)
        return typeText(next)
    }
    private fun calc(exprRaw: String): String {
        val expr = exprRaw.replace("x", "*").replace("×", "*").replace("÷", "/")
            .replace(Regex("[^0-9+\\-*/.() ]"), "").trim()
        if (expr.isEmpty() || !expr.any { it.isDigit() }) return "❌ Hisaab bolo: hisaab 5+3"
        return try {
            var pos = 0
            fun peek(): Char? = expr.getOrNull(pos)
            lateinit var parseExpr: () -> Double
            lateinit var parseTerm: () -> Double
            lateinit var parseFactor: () -> Double
            parseFactor = {
                while (peek() == ' ') pos++
                when (peek()) {
                    '(' -> { pos++; val v = parseExpr(); if (peek() == ')') pos++; v }
                    '-' -> { pos++; -parseFactor() }
                    else -> { val st = pos
                        while (peek()?.let { it.isDigit() || it == '.' } == true) pos++
                        expr.substring(st, pos).toDouble() }
                }
            }
            parseTerm = {
                var v = parseFactor()
                var done = false
                while (!done) { when (peek()) {
                    '*' -> { pos++; v *= parseFactor() }
                    '/' -> { pos++; v /= parseFactor() }
                    else -> done = true } }
                v
            }
            parseExpr = {
                var v = parseTerm()
                var done = false
                while (!done) { when (peek()) {
                    '+' -> { pos++; v += parseTerm() }
                    '-' -> { pos++; v -= parseTerm() }
                    else -> done = true } }
                v
            }
            val v = parseExpr()
            val shown = if (v == v.toLong().toDouble()) v.toLong().toString()
                else String.format(Locale.ENGLISH, "%.4f", v).trimEnd('0').trimEnd('.')
            "🧮 $expr = $shown"
        } catch (e: Exception) { "❌ Hisaab samjha nahi: $exprRaw" }
    }
    private fun executeExtra(cmd: String, low: String, result: (String) -> Unit): String? {
        val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
        // --- baat-cheet ---
        when (low) {
            "hello", "hi", "namaste" -> return "👋 Hello dost! Bolo kya karu? \"help\" se ${CommandCatalog.total} commands dekho."
            "kaun ho tum", "tum kaun ho" -> return "🤖 Main MuseDive V14 hu dost — tumhara phone agent. App kholna, tap, scroll, search, voice sab karta hu."
            "tumhara naam kya hai", "naam kya hai" -> return "✨ Mera naam MuseDive V14 hai dost."
            "shukriya", "thanks", "thank you", "dhanyavaad" -> return "😊 Koi baat nahi dost!"
            "bye dost", "bye", "alvida" -> return "👋 Bye dost! Orb yahi rahega, jab chaho bula lena."
        }
        // --- repeat / undo / panel / orb ---
        if (low in listOf("phir se karo", "repeat karo", "repeat")) {
            if (lastCommand.isEmpty()) return "❌ Pichla command yaad nahi hai"
            main.postDelayed({ runCommand(lastCommand, result) }, 300)
            return "🔁 Phir se: $lastCommand"
        }
        if (low == "undo karo" || low == "undo") {
            performGlobalAction(GLOBAL_ACTION_BACK); return "↩ Undo (back)"
        }
        if (low == "panel band karo" || low == "panel close") { closePanel(); return "✖ Panel band" }
        if (low == "orb chhupao" || low == "orb hide") {
            orb?.visibility = View.GONE; return "🫥 Orb chhupaya — app se wapas dikhao"
        }
        if (low == "orb dikhao" || low == "orb show") {
            orb?.visibility = View.VISIBLE; return "👁 Orb dikhaya"
        }
        if (low == "history saaf karo") { history.clear(); return "🧹 History saaf" }
        // --- tap jagah / coordinates / zoom ---
        when {
            low in listOf("beech me tap karo", "center tap", "beech me dabao") -> {
                tapAt(w / 2, h / 2); return "👆 Beech me tap" }
            low == "upar tap karo" -> { tapAt(w / 2, h / 4); return "👆 Upar tap" }
            low == "neeche tap karo" -> { tapAt(w / 2, h * 3 / 4); return "👆 Neeche tap" }
            low == "left tap" -> { tapAt(w / 6, h / 2); return "👆 Left tap" }
            low == "right tap" -> { tapAt(w * 5 / 6, h / 2); return "👆 Right tap" }
            low in listOf("zoom in", "bada karo") -> return pinch(true)
            low in listOf("zoom out", "chhota karo") -> return pinch(false)
        }
        Regex("^tap (\\d+) (\\d+)$").matchEntire(low)?.let { m ->
            tapAt(m.groupValues[1].toInt(), m.groupValues[2].toInt())
            return "👆 Tap (${m.groupValues[1]},${m.groupValues[2]})"
        }
        Regex("^swipe (\\d+) (\\d+) (\\d+) (\\d+)$").matchEntire(low)?.let { m ->
            gesture(listOf(m.groupValues[1].toFloat() to m.groupValues[2].toFloat(),
                m.groupValues[3].toFloat() to m.groupValues[4].toFloat()), 350)
            return "👉 Swipe kar diya"
        }
        // --- scroll bade ---
        when {
            low == "page down" -> return bigSwipe(true)
            low == "page up" -> return bigSwipe(false)
            low in listOf("sabse neeche", "bottom tak", "neeche tak") -> return bigSwipe(true, 5)
            low in listOf("sabse upar", "top tak", "upar tak") -> return bigSwipe(false, 5)
            low in listOf("refresh karo", "pull refresh") -> {
                gesture(listOf(w / 2f to h * 0.25f, w / 2f to h * 0.75f), 500)
                return "↻ Refresh" }
        }
        // --- text edit ---
        when {
            low in listOf("sab select karo", "select all") -> {
                val node = focusedEditable() ?: return "❌ Type ki jagah nahi mili."
                val len = node.text?.length ?: 0
                val args = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len) }
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
                recycle(node); return if (ok) "🔤 Sab select kar diya" else "❌ Select nahi hua" }
            low in listOf("copy selected", "selected copy karo") ->
                return editAction(AccessibilityNodeInfo.ACTION_COPY, "📋 Copy kar diya")
            low == "cut karo" ->
                return editAction(AccessibilityNodeInfo.ACTION_CUT, "✂️ Cut kar diya")
            low in listOf("enter dabao", "search enter") -> {
                if (Build.VERSION.SDK_INT >= 30) {
                    val node = focusedEditable()
                    val ok = node?.performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) ?: false
                    recycle(node)
                    if (ok) return "⏎ Enter dabaa diya"
                }
                return "⏎ Enter ke liye keyboard ka search/enter button tap karo" }
            low == "ek akshar mitao" -> return deleteFromText(false)
            low == "last word mitao" -> return deleteFromText(true)
            low == "keyboard band karo" -> {
                performGlobalAction(GLOBAL_ACTION_BACK); return "⌨️ Keyboard band" }
        }
        // --- navigation naye ---
        when {
            low == "split screen" -> {
                return if (Build.VERSION.SDK_INT >= 24) {
                    performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN); "▦ Split screen"
                } else "❌ Split screen is version par nahi" }
            low == "power menu" -> {
                performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); return "⏻ Power menu" }
            low == "notification band karo" -> {
                if (Build.VERSION.SDK_INT >= 31)
                    performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                else performGlobalAction(GLOBAL_ACTION_BACK)
                return "🔔 Notifications band" }
        }
        // --- volume streams / ringer ---
        when {
            low.contains("ring volume badhao") ->
                return streamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_RAISE, "Ring")
            low.contains("ring volume kam") ->
                return streamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_LOWER, "Ring")
            low.contains("alarm volume badhao") ->
                return streamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_RAISE, "Alarm")
            low.contains("alarm volume kam") ->
                return streamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_LOWER, "Alarm")
            low.contains("notification volume badhao") ->
                return streamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_RAISE, "Notification")
            low.contains("notification volume kam") ->
                return streamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_LOWER, "Notification")
            low == "silent mode" -> {
                audio().ringerMode = AudioManager.RINGER_MODE_SILENT; return "🔕 Silent mode" }
            low == "vibrate mode" -> {
                audio().ringerMode = AudioManager.RINGER_MODE_VIBRATE; return "📳 Vibrate mode" }
            low == "normal mode" -> {
                audio().ringerMode = AudioManager.RINGER_MODE_NORMAL; return "🔔 Normal mode" }
            low in listOf("video aage karo", "fast forward") ->
                return media(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, "⏩ Aage kiya")
            low in listOf("video peeche karo", "rewind") ->
                return media(KeyEvent.KEYCODE_MEDIA_REWIND, "⏪ Peeche kiya")
            low == "media stop" -> return media(KeyEvent.KEYCODE_MEDIA_STOP, "⏹ Media roka")
        }
        // --- settings ke saare darwaze ---
        val settingsMap = listOf(
            "battery settings" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
            "storage settings" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            "apps settings" to Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS,
            "accessibility settings" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "developer settings" to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
            "about phone" to Settings.ACTION_DEVICE_INFO_SETTINGS,
            "date time settings" to Settings.ACTION_DATE_SETTINGS,
            "language settings" to Settings.ACTION_LOCALE_SETTINGS,
            "keyboard settings" to Settings.ACTION_INPUT_METHOD_SETTINGS,
            "wallpaper settings" to Intent.ACTION_SET_WALLPAPER,
            "notification settings" to Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS,
            "privacy settings" to Settings.ACTION_PRIVACY_SETTINGS,
            "security settings" to Settings.ACTION_SECURITY_SETTINGS,
            "accounts settings" to Settings.ACTION_SYNC_SETTINGS,
            "location settings" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "hotspot settings" to "android.settings.TETHER_SETTINGS",
            "data usage" to Settings.ACTION_DATA_USAGE_SETTINGS,
            "mobile network settings" to Settings.ACTION_NETWORK_OPERATOR_SETTINGS,
            "sim settings" to Settings.ACTION_NETWORK_OPERATOR_SETTINGS,
            "default apps settings" to Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
            "backup settings" to Settings.ACTION_PRIVACY_SETTINGS,
            "system update" to "android.settings.SYSTEM_UPDATE_SETTINGS",
            "do not disturb settings" to Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
            "nfc settings" to Settings.ACTION_NFC_SETTINGS,
            "vpn settings" to Settings.ACTION_VPN_SETTINGS
        )
        for ((phrase, action) in settingsMap) {
            if (low.contains(phrase)) return settingsIntent(action, "⚙️ ${phrase.replaceFirstChar { it.uppercase() }} khola")
        }
        // --- search / rasta / paas ---
        Regex("^(.+?) ka rasta$").matchEntire(low)?.let { m ->
            return search("maps", cmd.substring(0, m.groupValues[1].length) + " directions")
        }
        if (low.startsWith("directions to ")) return search("maps", cmd.drop(14))
        if (low.startsWith("paas me ")) return search("maps", cmd.drop(8) + " near me")
        if (low.startsWith("nearby ")) return search("maps", cmd.drop(7) + " near me")
        if (low.startsWith("link kholo ")) {
            var u = cmd.drop(11).trim()
            if (!u.startsWith("http")) u = "https://$u"
            return openIntent(Intent(Intent.ACTION_VIEW, Uri.parse(u)), "🌐 Khola: $u")
        }
        // --- call/message/share/calendar (sensitive par CONFIRM pehle hi lagta hai) ---
        when {
            low == "dialer kholo" -> return openIntent(
                Intent(Intent.ACTION_DIAL), "📞 Dialer khola")
            low.startsWith("sms likho ") || low.startsWith("message likho ") -> {
                val text = cmd.substringAfter("likho ").trim()
                return openIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
                    .putExtra("sms_body", text), "💬 SMS app khola, text bhara hai — bhejna tumhare haath me")
            }
            low.startsWith("email likho ") -> {
                val text = cmd.substringAfter("likho ").trim()
                return openIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                    .putExtra(Intent.EXTRA_TEXT, text), "✉️ Email app khola")
            }
            low.startsWith("share karo ") -> {
                val text = cmd.drop(11).trim()
                return openIntent(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text), "Share karo"), "📤 Share sheet kholi")
            }
            low in listOf("contact jodo", "naya contact") -> return openIntent(
                Intent(Intent.ACTION_INSERT, Uri.parse("content://com.android.contacts/contacts")),
                "👤 Naya contact form khola")
            low == "calendar event banao" || low.startsWith("reminder lagao") -> {
                val title = if (low.startsWith("reminder lagao"))
                    cmd.substringAfter("lagao").trim().ifEmpty { "Reminder" } else "Naya event"
                return openIntent(Intent(Intent.ACTION_INSERT)
                    .setData(Uri.parse("content://com.android.calendar/events"))
                    .putExtra("title", title), "📅 Calendar event form khola: $title")
            }
        }
        Regex("^(.+?) app info$").matchEntire(low)?.let { m ->
            val hit = matchApp(cmd.substring(0, m.groupValues[1].length))
                ?: return "❌ App nahi mila"
            return openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + hit.second)), "ℹ️ ${hit.first} ki app info")
        }
        Regex("^(.+?) uninstall$").matchEntire(low)?.let { m ->
            val hit = matchApp(cmd.substring(0, m.groupValues[1].length))
                ?: return "❌ App nahi mila"
            return openIntent(Intent(Intent.ACTION_DELETE,
                Uri.parse("package:" + hit.second)), "🗑️ ${hit.first} uninstall screen kholi")
        }
        // --- time extra ---
        if (low.contains("aaj ka din"))
            return "📅 Aaj " + SimpleDateFormat("EEEE", Locale.ENGLISH).format(Date()) + " hai dost"
        if (low == "stopwatch kholo")
            return openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), "⏱ Ghadi kholi")
        if (low.contains("ghadi me alarm"))
            return openIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), "⏰ Alarm list kholi")
        // --- info ---
        when {
            low.contains("charging hai") -> {
                val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                return if (st == BatteryManager.BATTERY_STATUS_CHARGING ||
                    st == BatteryManager.BATTERY_STATUS_FULL) "🔌 Haan dost, charging ho rahi hai"
                    else "🔋 Charging nahi ho rahi" }
            low.contains("storage kitna") || low == "storage" -> {
                val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
                val freeGb = stat.availableBytes / 1_000_000_000.0
                val totalGb = stat.totalBytes / 1_000_000_000.0
                return String.format(Locale.ENGLISH,
                    "💾 Storage: %.1f GB khaali / %.1f GB kul", freeGb, totalGb) }
            low.contains("ram kitni") || low == "ram" -> {
                val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
                val info = android.app.ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                return String.format(Locale.ENGLISH, "🧠 RAM: %.1f GB khaali / %.1f GB kul",
                    info.availMem / 1_000_000_000.0, info.totalMem / 1_000_000_000.0) }
            low.contains("phone info") || low.contains("device info") ->
                return "📱 ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
            low.contains("android version") ->
                return "🤖 Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            low.contains("screen size") ->
                return "📐 Screen: ${w}×${h} pixels"
            low.contains("kaun sa app") || low == "current app" ->
                return "📱 Abhi khula app: ${currentPackage() ?: "pata nahi"}"
            low.contains("internet hai") || low.contains("network check") -> {
                val cm = getSystemService(CONNECTIVITY_SERVICE)
                    as android.net.ConnectivityManager
                val net = cm.activeNetwork
                val caps = if (net != null) cm.getNetworkCapabilities(net) else null
                return when {
                    caps == null -> "📶 Internet nahi lag raha dost"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ->
                        "📶 Internet hai — Wi-Fi par ho"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ->
                        "📶 Internet hai — mobile data par ho"
                    else -> "📶 Internet hai dost" } }
        }
        // --- camera / files ---
        when {
            low in listOf("photo kheecho", "camera photo mode") -> return openIntent(
                Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE), "📷 Camera photo mode")
            low == "video banao" -> return openIntent(
                Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE), "🎥 Camera video mode")
            low == "downloads kholo" -> return openIntent(
                Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS), "⬇ Downloads khola")
            low == "documents kholo" -> return openIntent(
                Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE), "📁 Documents khola")
            low == "tasveerein dikhao" -> return openApp("gallery")
            low == "screenshot lo" -> {
                if (Build.VERSION.SDK_INT >= 30) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                    return "📸 Screenshot liya"
                }
                return "❌ Screenshot is version par nahi" }
        }
        // --- hisaab / convert / fun ---
        if (low.startsWith("hisaab ")) return calc(cmd.drop(7))
        if (low.startsWith("calculate ")) return calc(cmd.drop(10))
        if (low.startsWith("kitna hota hai ")) return calc(cmd.drop(15))
        Regex("^(\\d+(?:\\.\\d+)?) km mile me$").matchEntire(low)?.let { m ->
            val v = m.groupValues[1].toDouble()
            return String.format(Locale.ENGLISH, "📏 %.1f km = %.2f mile", v, v * 0.621371) }
        Regex("^(\\d+(?:\\.\\d+)?) mile km me$").matchEntire(low)?.let { m ->
            val v = m.groupValues[1].toDouble()
            return String.format(Locale.ENGLISH, "📏 %.1f mile = %.2f km", v, v * 1.60934) }
        Regex("^(\\d+(?:\\.\\d+)?) dollar rupee me$").matchEntire(low)?.let { m ->
            val v = m.groupValues[1].toDouble()
            return "💱 Rate roz badalta hai dost — lagbhag ₹${(v * 88).toInt()} (andaaz, pakka rate google par dekho)" }
        Regex("^(\\d+(?:\\.\\d+)?) ghanta minute me$").matchEntire(low)?.let { m ->
            val v = m.groupValues[1].toDouble()
            return "⏰ ${m.groupValues[1]} ghanta = ${(v * 60).toInt()} minute" }
        Regex("^(\\d+(?:\\.\\d+)?) kg gram me$").matchEntire(low)?.let { m ->
            val v = m.groupValues[1].toDouble()
            return "⚖️ ${m.groupValues[1]} kg = ${(v * 1000).toInt()} gram" }
        when {
            low in listOf("sikka uchhalo", "coin toss") ->
                return if ((0..1).random() == 0) "🪙 Head aaya dost!" else "🪙 Tail aaya dost!"
            low in listOf("pasa phenko", "dice") ->
                return "🎲 Pasa: ${(1..6).random()} aaya!"
            low == "random number" -> return "🎲 Number: ${(1..100).random()}"
            low.contains("joke") || low.contains("chutkula") -> return listOf(
                "😂 Teacher: Homework kahan hai? Student: Sir, wo to phone me tha, battery khatm ho gayi!",
                "😂 Doctor: Aaram karo. Patient: Doctor sahab, aaram to main roz karta hu, kaam kab karu?",
                "😂 Pappu: Mummy, aaj school me sabne mujhe genius kaha! Mummy: Kyun? Pappu: Kyunki maine bell bajne se pehle hi bag pack kar liya tha!"
            ).random()
            low.contains("motivation") -> return listOf(
                "🔥 Dost, chhota step roz — yahi badi jeet hai. Aaj ka ek kaam abhi shuru karo.",
                "🔥 Mushkil hai isliye to maza hai. Ruko mat, dheere hi sahi, badhte raho.",
                "🔥 Tum phone se app bana rahe ho — yehi sabse badi motivation hai."
            ).random()
            low.contains("shayari") -> return listOf(
                "🌙 Raat bhar jaag kar humne khud ko banaya hai, subah ki roshni ne bas pehchana hai.",
                "🌙 Manzil unhi ko milti hai jinke sapno me jaan hoti hai, pankh se kuch nahi hota, hauslon se udaan hoti hai."
            ).random()
        }
        Regex("^1 se (\\d+) tak number$").matchEntire(low)?.let { m ->
            val n = m.groupValues[1].toInt().coerceIn(2, 100000)
            return "🎲 Number: ${(1..n).random()}"
        }
        // --- voice speed ---
        if (low == "awaaz tez bolo") {
            speechRate = (speechRate + 0.15f).coerceAtMost(1.6f)
            tts?.setSpeechRate(speechRate); return "🗣️ Bolne ki speed tez ki"
        }
        if (low == "awaaz dheere bolo") {
            speechRate = (speechRate - 0.15f).coerceAtLeast(0.6f)
            tts?.setSpeechRate(speechRate); return "🗣️ Bolne ki speed dheere ki"
        }
        return null
    }

    // Voice Hindi aksar Devanagari me aati hai ("यूट्यूब खोलो") — pehle Hinglish banao.
    private fun hinglish(s: String): String {
        var out = s
        val map = mapOf(
            "यूट्यूब" to "youtube", "युट्यूब" to "youtube", "इंस्टाग्राम" to "instagram",
            "इंस्टा" to "insta", "टेलीग्राम" to "telegram", "क्रोम" to "chrome",
            "सेटिंग" to "settings", "सेटिंग्स" to "settings", "कैमरा" to "camera",
            "गैलरी" to "gallery", "तस्वीर" to "tasveer", "घड़ी" to "ghadi",
            "हिसाब" to "hisab", "नक्शा" to "naksha", "खोलो" to "kholo", "खोल" to "kholo",
            "खोल दो" to "kholo", "चालू करो" to "chalu karo", "पीछे" to "piche",
            "वापस" to "wapas", "घर" to "ghar", "नीचे" to "neeche", "ऊपर" to "upar",
            "दबाओ" to "dabao", "लिखो" to "likho", "खोजो" to "search karo",
            "सर्च" to "search", "ढूंढो" to "dhundo", "गाना" to "gana", "रोको" to "roko",
            "चलाओ" to "chalao", "अगला" to "agla", "पिछला" to "pichla",
            "अलार्म" to "alarm", "टाइमर" to "timer", "बजे" to "baje", "मिनट" to "minute",
            "टॉर्च" to "torch", "आवाज़" to "awaaz", "आवाज" to "awaaz",
            "बंद" to "band", "चालू" to "chalu", "समय" to "time", "तारीख" to "tarikh",
            "बैटरी" to "battery", "स्क्रीन" to "screen", "पढ़ो" to "padho",
            "फिर" to "phir", "करो" to "karo", "पर" to "par", "कॉल" to "call",
            "वॉल्यूम" to "volume", "बढ़ाओ" to "badhao", "बढाओ" to "badhao",
            "कम" to "kam", "तेज़" to "tez", "तेज" to "tez", "धीरे" to "dheere",
            "लॉक" to "lock", "स्क्रीनशॉट" to "screenshot", "मदद" to "help",
            "ऐप्स" to "apps", "ऐप" to "app", "शाम" to "sham", "रात" to "raat",
            "सुबह" to "subah", "सुनो" to "suno", "बोलो" to "bolo", "सेशन" to "session",
            "लगातार" to "lagatar", "रुक" to "ruk", "जाओ" to "jao", "देखो" to "dekho",
            "साफ़" to "saaf", "साफ" to "saaf", "मिटाओ" to "mitao", "भेजो" to "bhejo",
            "हटाओ" to "hatao", "दिखाओ" to "dikhao", "छुपाओ" to "chhupao",
            "वाईफाई" to "wifi", "ब्लूटूथ" to "bluetooth", "नोटिफिकेशन" to "notifications")
        for ((k, v) in map.entries.sortedByDescending { it.key.length }) out = out.replace(k, v)
        return out
    }
    /**
     * V12 fuzzy matcher: galat suna, ulta order, extra shabd — sab chale.
     * "kholo youtube" -> "youtube kholo", "please bhai yutub khol do" -> "youtube kholo".
     */
    private fun normalizeCommand(raw: String): String {
        var c = " " + raw.lowercase().trim() + " "
        val variants = mapOf(
            " you tube " to " youtube ", " yutub " to " youtube ", " youtub " to " youtube ",
            " utube " to " youtube ", " insta gram " to " instagram ", " teligram " to " telegram ",
            " seting " to " settings ", " setings " to " settings ", " setting " to " settings ",
            " volyum " to " volume ", " awaz " to " awaaz ", " khol do " to " kholo ",
            " kholna " to " kholo ", " open kar do " to " open karo ", " dabaa do " to " dabao ",
            " scrol " to " scroll ", " skrol " to " scroll ", " nichhe " to " neeche ",
            " niche " to " neeche ", " uper " to " upar ", " pichhe " to " piche ",
            " peeche " to " piche ", " gaana " to " gana ", " ganna " to " gana ",
            " torche " to " torch ", " flash light " to " flashlight ",
            " screen shot " to " screenshot ", " whats app " to " whatsapp ",
            " playstore " to " play store ", " g mail " to " gmail ")
        for ((k, v) in variants) c = c.replace(k, v)
        // Extra shabd ignore: please/jara/bhai/yaar/dost/na/zara
        val fillers = setOf("please","plz","jara","zara","bhai","yaar","yar","dost",
            "na","kripya","muse","chutku","oye","arre","are","toh","to","hi","bhi")
        var words = c.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it !in fillers }
        if (words.isEmpty()) return raw.trim()
        // Ulta order: "kholo youtube" / "dabao search" / "chalao gana"
        val verbsFirst = setOf("kholo","dabao","chalao","roko","band","likho")
        if (words.size >= 2 && words[0] in verbsFirst) {
            words = words.drop(1) + words[0]
        }
        // "scroll karo neeche" -> "scroll down", "neeche scroll karo" -> "scroll down"
        val joined = words.joinToString(" ")
        return when {
            joined in listOf("scroll karo neeche","neeche scroll karo","scroll neeche karo") -> "scroll down"
            joined in listOf("scroll karo upar","upar scroll karo","scroll upar karo") -> "scroll up"
            joined == "awaaz upar" || joined == "awaaz upar karo" -> "volume badhao"
            joined == "awaaz neeche" || joined == "awaaz neeche karo" -> "volume kam karo"
            else -> joined
        }
    }
    private fun editDistance(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            dp[i][j] = minOf(dp[i-1][j] + 1, dp[i][j-1] + 1,
                dp[i-1][j-1] + if (a[i-1] == b[j-1]) 0 else 1)
        }
        return dp[a.length][b.length]
    }
    /** Na samjhe to sabse paas wala asli command dhundo. */
    private fun closestCommand(cmd: String): Pair<String, Double>? {
        val norm = normalizeCommand(cmd)
        val words = norm.split(" ").filter { it.length > 2 }.toSet()
        if (words.isEmpty()) return null
        var best: String? = null; var bestScore = 0.0
        for ((_, cmds) in CommandCatalog.groups) for (cand in cmds) {
            val cw = cand.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.toSet()
            if (cw.isEmpty()) continue
            val overlap = words.intersect(cw).size.toDouble()
            var score = overlap / maxOf(words.size, cw.size)
            if (score == 0.0) {
                val d = editDistance(norm.replace(" ", ""), cand.lowercase().replace(" ", ""))
                val maxLen = maxOf(norm.length, cand.length)
                if (maxLen > 0) score = 1.0 - d.toDouble() / maxLen
                if (score < 0.55) score = 0.0
            }
            if (score > bestScore) { bestScore = score; best = cand }
        }
        return best?.let { it to bestScore }
    }
    fun runCommand(rawIn: String, result: (String) -> Unit) {
        val heard = hinglish(rawIn).trim(); if (heard.isEmpty()) return
        val keepText = listOf("type ","likho ","note ","copy karo ","share ","sms ","email ","ai ","chutku ")
            .any { heard.lowercase().startsWith(it) }
        val cmd = if (keepText) heard else normalizeCommand(heard)
        history.add(cmd); if (history.size > 30) history.removeAt(0)
        if (cmd.lowercase() !in listOf("phir se karo","repeat karo","repeat")) lastCommand = cmd
        if (stopped) { result("⏸ STOP laga hai — CHALU dabao."); return }
        if(usageStart==0L) usageStart=System.currentTimeMillis()
        if(planMode && !cmd.lowercase().contains("plan mode off") && !cmd.lowercase().startsWith("haan karo") && !cmd.lowercase().startsWith("ha karo")){
            result("📋 Plan: 1) Screen inspect 2) '$cmd' ke steps 3) Safety check 4) Verify. Karne ke liye bolo: haan karo $cmd");return}
        val effective=if(cmd.lowercase().startsWith("haan karo "))cmd.drop(10).trim() else if(cmd.lowercase().startsWith("ha karo "))cmd.drop(8).trim() else cmd
        // V14 AI-FIRST: key ho to likhi hui baat bhi seedha AI dimaag ko.
        // Fixed command matcher sirf bina-key fallback. Session/mode/help
        // jaise control local rahenge taaki turant chalein.
        val elow = effective.lowercase()
        val localControl = elow.startsWith("help") || elow == "madad" ||
            elow.startsWith("apps") || elow.contains("mode") ||
            elow.contains("session") || elow.contains("mic") ||
            elow in listOf("ruk jao","ruk","roko sab","sab roko","chup","stop","chalu") ||
            elow.startsWith("awaaz") || elow.contains("action log") ||
            elow == "history" || elow.startsWith("ai ") || elow.startsWith("chutku ") ||
            elow.startsWith("haan") || elow.contains("plan mode")
        if (AiBrain.hasKey(this) && !localControl &&
            !SafetyGate.isBlockedPackage(currentPackage())) {
            aiGoal(effective, result); return
        }
        // Multi-step: "youtube kholo phir search dabao" — ek-ek karke, har ek safety se.
        val parts = effective.split(Regex("\\s+(phir|then)\\s+|;"))
            .map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size <= 1) runSingle(effective, result)
        else parts.forEachIndexed { i, p ->
            main.postDelayed({ if (!stopped) runSingle(p, result) }, i * 1600L) }
    }
    private fun isActionCommand(low: String) =
        low.startsWith("tap ") || low.startsWith("click ") || low.endsWith(" dabao") ||
        low.startsWith("type ") || low.startsWith("likho ") || low.contains("scroll") ||
        low.startsWith("swipe") || low.startsWith("open ") || low.endsWith(" kholo") ||
        low.contains("search karo") || low.startsWith("long press") ||
        low.startsWith("double tap") || low == "back" || low == "home"
    private fun isObserveCommand(low: String) =
        low.startsWith("help") || low == "madad" || low.contains("screen") ||
        low.contains("mode") || low.contains("session") || low.contains("mic") ||
        low == "history" || low.contains("action log") || low.contains("kya kiya") ||
        low.contains("battery") || low.contains("time") || low.contains("samay") ||
        low.contains("pointer") || low.contains("circle") || low.contains("highlight") ||
        low.contains("verify") || low == "ruk jao" || low == "ai roko" || low.startsWith("chutku ")
    private fun runSingle(cmd: String, result: (String) -> Unit, verifyRetry: Boolean = false) {
        val low = cmd.lowercase().trim()
        val decision = SafetyGate.check(currentPackage(),
            if (cmd.startsWith("type", true) || cmd.startsWith("likho", true)) "type" else "action", cmd)
        if (decision == SafetyGate.Decision.BLOCK) {
            logAction("⛔ BLOCKED: $cmd"); result("⛔ Blocked — ye nahi karunga."); return }
        val wrapped: (String) -> Unit = { msg ->
            if (!msg.startsWith("🎤")) speak(msg); result(msg) }
        // 👀 DEKHO mode: action nahi, sirf samjhaye + teach pointer dikhaye.
        if (agentMode == "dekho" && isActionCommand(low) && !isObserveCommand(low)) {
            val q = low.removePrefix("tap ").removePrefix("click ").removeSuffix(" dabao").trim()
            val hit = snapshotItems().second.firstOrNull { it.label.contains(q, true) }
            if (hit != null) showPointer(hit.x, hit.y, hit.label)
            logAction("👀 Dekho: '$cmd' nahi kiya, pointer dikhaya")
            wrapped("👀 Dekho mode hai dost — '$cmd' main nahi kar raha, " +
                (if (hit != null) "laal gola wahi hai jahan dabana hai: ${hit.label}. "
                 else "screen par wo cheez nahi mili. ") +
                "Karwana ho to bolo: madad mode ya khud karo mode")
            return
        }
        // 🤝 MADAD mode: action se pehle poochho. Khud mode me seedha.
        if (agentMode == "madad" && isActionCommand(low) && !verifyRetry &&
            decision != SafetyGate.Decision.CONFIRM) {
            showConfirm(cmd) { runSingle(cmd, result, verifyRetry = true) }
            wrapped("🤝 Madad mode: '$cmd' karu? Upar ALLOW dabao, ya \"khud karo mode\" bolo to bina poochhe karunga.")
            return
        }
        if (decision == SafetyGate.Decision.CONFIRM) {
            showConfirm(cmd) { executeLogged(cmd, wrapped, verifyRetry) }
            wrapped("⚠️ Confirm popup dekho"); return
        }
        executeLogged(cmd, wrapped, verifyRetry)
    }
    /** Karo -> result CHECK karo -> na hua ho to ek baar sudhaar kar phir karo. */
    private fun executeLogged(cmd: String, result: (String) -> Unit, alreadyRetried: Boolean) {
        val before = screenHash()
        logAction("▶ [$agentMode] $cmd")
        execute(cmd) { msg -> logAction("   ↳ $msg"); result(msg) }
        if (!isActionCommand(cmd.lowercase())) return
        main.postDelayed({
            if (stopped) return@postDelayed
            val changed = screenHash() != before
            logAction(if (changed) "✅ Verify: screen badli, kaam hua" else "⚠️ Verify: screen nahi badli")
            if (!changed && !alreadyRetried && agentMode != "dekho") {
                logAction("🔧 Sudhaar: ek baar phir try — $cmd")
                result("🔧 Screen nahi badli dost, ek baar phir try kar raha hu…")
                runSingle(cmd, result, verifyRetry = true)
            }
        }, 1400)
    }
    private fun closePanel() {
        panel?.let { runCatching { wm?.removeView(it) } }; panel = null; panelText = null
    }
    private fun execute(cmd: String, result: (String) -> Unit) {
        val low = cmd.lowercase().trim()
        val keepPanel = low.startsWith("help") || low == "madad" || low.startsWith("apps") ||
            low.contains("app list") || low.contains("saari apps") || low.contains("time") ||
            low.contains("samay") || low.contains("battery") || low.contains("date") ||
            low.contains("tarikh") || low.startsWith("awaaz") || low == "chup" ||
            low in listOf("mic", "suno", "bolo", "voice") || low.contains("padho") ||
            low.contains("volume") || low.contains("mute") || low.contains("gana") ||
            low.contains("torch") || low.startsWith("ai ") || low.startsWith("chutku ") || low.contains("storage") || low.contains("ram") || low.contains("phone info") || low.contains("device info") || low.contains("android version") || low.contains("screen size") || low.contains("kaun sa app") || low.contains("current app") || low.contains("internet hai") || low.contains("network check") || low.contains("hisaab") || low.contains("calculate") || low.contains("kitna hota") || low.contains("joke") || low.contains("chutkula") || low.contains("shayari") || low.contains("motivation") || low.contains("sikka") || low.contains("coin") || low.contains("pasa") || low.contains("dice") || low.contains("random") || low.contains("kaun ho") || low.contains("tumhara naam") || low in listOf("hello","hi","shukriya","thanks","bye dost","bye") || low.contains(" mile me") || low.contains(" km me") || low.contains("rupee me") || low.contains("minute me") || low.contains("gram me") || low.contains("charging hai") || low.contains("aaj ka din") || low.contains("history saaf") || low == "history" || low.endsWith("dhundo") || low.startsWith("find ")
        if (!keepPanel) closePanel()
        val reopen = Regex("^(tap |type |likho |scroll|swipe|neeche|upar|long press|double tap)")
            .containsMatchIn(low) || low.endsWith(" dabao") || low.contains("click karo")
        val extra = executeExtra(cmd, low, result)
        if (extra != null) { result(extra); return }
        val msg: String = when {
            low.startsWith("help") || low == "madad" || low == "commands" -> {
                panelText?.text = helpText(low.removePrefix("help").trim()); "❓ ${CommandCatalog.total} commands neeche list me hain" }
            low.startsWith("apps") || low.contains("app list") || low.contains("saari apps") -> {
                panelText?.text = appsText(); "📱 Saari apps neeche list me hain" }
            low in listOf("voice session chalu","lagatar suno","session shuru karo","session chalu karo","lagatar sunte raho") -> {
                startVoiceSession(result); "🎙 Voice session chalu — bolo, lagatar sun raha hu" }
            low in listOf("session band karo","sunna band karo","lagatar band karo") -> {
                stopVoiceSession(result); "⏹ Voice session band" }
            low in listOf("mic test","mic check","voice test") -> {
                startMicTest(result); "🧪 Mic test — bolo, level meter hilega" }
            low in listOf("dekho mode","dekho","observe mode") -> { agentMode = "dekho"
                "👀 Dekho mode — ab sirf samjhaunga aur pointer dikhaunga, dabaaunga nahi." }
            low in listOf("madad mode","madad karo mode","assist mode") -> { agentMode = "madad"
                "🤝 Madad mode — har action se pehle poochhunga." }
            low in listOf("khud karo mode","khud mode","autonomous mode") -> { agentMode = "khud"
                "🚀 Khud karo mode — bina poochhe karunga, bas bhejna/delete/pay par rukunga." }
            low.contains("mode kya hai") || low == "mode" ->
                "◉ Abhi ${modeLabel()} hai. Badlo: dekho mode · madad mode · khud karo mode"
            low.contains("action log") || low.contains("kya kiya") -> {
                val saved = getSharedPreferences("musedive", MODE_PRIVATE)
                    .getString("actionlog", "") ?: ""
                panelText?.text = "📜 Action log:\n" +
                    (actionLog.ifEmpty { saved.lines() }).takeLast(25).joinToString("\n")
                "📜 Jo-jo kiya, wo list panel me hai" }
            low == "session status" -> {
                if (voiceSession) "🎙 Voice session CHALU hai, mic lagatar khula hai, ${modeLabel()}. Band: session band karo"
                else "⏹ Voice session band hai. Chalu: voice session chalu" }
            low in listOf("ruk jao","ruk","roko sab","sab roko") -> {
                aiRunning = false; aiGeneration++; slowScrolling = false
                "⏸ Ruk gaya dost — session chalu hai to agla kaam bolo" }
            low.startsWith("naya kaam ") -> { aiGoal(cmd.drop(10).trim(), result); "🧠 Naya kaam shuru…" }
            low == "screen dekho" -> { aiGoal("Screen dekho aur batao kya hai, kuch dabao mat", result); "👁 Screen dekh raha hu…" }
            low in listOf("mic", "suno", "bolo", "voice", "voice command") -> {
                startVoice(result); "🎤 Sun raha hu…" }
            low == "chup" || low.startsWith("awaaz band") || low.startsWith("voice off") -> {
                voiceOn = false; tts?.stop(); "🔇 Awaaz band" }
            low.startsWith("awaaz chalu") || low.startsWith("awaaz on") || low.startsWith("voice on") -> {
                voiceOn = true; "🔊 Awaaz chalu hai dost" }
            low.contains("screen padho") || low == "padho" || low.contains("padh kar sunao") -> {
                val lines = snapshotText(); panelText?.text = lines.joinToString("\n")
                speak(lines.drop(1).take(25).joinToString(". ") { it.substringAfter('"').substringBefore('"') }, force = true)
                "🗣️ Screen padh raha hu" }
            low.contains("time") || low.contains("samay") || low.contains("baje hain") ->
                "🕐 Time: " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            low.contains("date") || low.contains("tarikh") ->
                "📅 " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(Date())
            low.contains("battery") -> {
                val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (lvl < 0) "🔋 Battery pata nahi" else "🔋 Battery: ${lvl * 100 / scale}%" }
            low == "back" || low == "piche" || low == "peechhe" || low == "wapas" -> {
                performGlobalAction(GLOBAL_ACTION_BACK); "◀ Back" }
            low == "home" || low == "ghar" -> { performGlobalAction(GLOBAL_ACTION_HOME); "⌂ Home" }
            low == "recents" || low.contains("recent apps") -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS); "▦ Recents" }
            low.contains("notification") -> {
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); "🔔 Notifications" }
            low.contains("quick settings") -> {
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); "⚙ Quick Settings" }
            low.contains("screenshot") -> {
                if (Build.VERSION.SDK_INT >= 30) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT); "📸 Screenshot liya"
                } else "❌ Screenshot is Android version par nahi" }
            low.contains("lock") || low.contains("screen band") -> {
                if (Build.VERSION.SDK_INT >= 28) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); "🔒 Screen lock"
                } else "❌ Lock is Android version par nahi" }
            low.contains("volume badhao") || low.contains("volume up") ||
                low.contains("awaaz badhao") || low.contains("awaaz tez") ->
                volume(AudioManager.ADJUST_RAISE)
            low.contains("volume kam") || low.contains("volume down") ||
                low.contains("awaaz kam") || low.contains("awaaz dhire") ->
                volume(AudioManager.ADJUST_LOWER)
            low.contains("unmute") -> volume(AudioManager.ADJUST_UNMUTE)
            low.contains("mute") -> volume(AudioManager.ADJUST_MUTE)
            low.contains("gana agla") || low.contains("next song") || low == "next" ->
                media(KeyEvent.KEYCODE_MEDIA_NEXT, "⏭ Agla gana")
            low.contains("gana pichla") || low.contains("previous song") ->
                media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "⏮ Pichla gana")
            low.contains("gana roko") || low.contains("gana band") || low == "pause" ->
                media(KeyEvent.KEYCODE_MEDIA_PAUSE, "⏸ Gana roka")
            low.contains("gana chalao") || low == "play" ->
                media(KeyEvent.KEYCODE_MEDIA_PLAY, "▶ Gana chalaya")
            low.startsWith("alarm") -> {
                val m = Regex("(\\d{1,2})(?::(\\d{2}))?").find(low)
                if (m == null) "❌ Alarm ka time bolo: alarm 7 baje"
                else {
                    var h = m.groupValues[1].toInt()
                    val min = m.groupValues[2].toIntOrNull() ?: 0
                    if ((low.contains("sham") || low.contains("raat") || low.contains("pm")) && h < 12) h += 12
                    openIntent(Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, h % 24)
                        .putExtra(AlarmClock.EXTRA_MINUTES, min)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "MuseDive alarm")
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, false),
                        "⏰ Alarm: ${h % 24}:${min.toString().padStart(2, '0')}")
                } }
            low.startsWith("timer") -> {
                val n = Regex("(\\d+)").find(low)?.groupValues?.get(1)?.toIntOrNull()
                if (n == null) "❌ Timer bolo: timer 5 minute"
                else {
                    val secs = when {
                        low.contains("ghanta") || low.contains("hour") -> n * 3600
                        low.contains("second") -> n; else -> n * 60 }
                    openIntent(Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, secs)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "MuseDive timer")
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, false), "⏳ Timer: $n")
                } }
            low.startsWith("call ") || low.startsWith("phone karo ") -> {
                val num = cmd.filter { it.isDigit() || it == '+' }
                if (num.filter { it.isDigit() }.length < 5) "❌ Number sahi bolo"
                else openIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num")),
                    "📞 Dialer khola: $num") }
            Regex("^(youtube|google|maps?|play ?store) (par|pe|me|mein) (.+)$")
                .matchEntire(low) != null -> {
                val m = Regex("^(youtube|google|maps?|play ?store) (par|pe|me|mein) (.+)$")
                    .matchEntire(low)!!
                search(m.groupValues[1], cmd.substring(m.groupValues[1].length +
                    m.groupValues[2].length + 2)) }
            Regex("^(.+?) (youtube|google|maps) par search.*$").matchEntire(low) != null -> {
                val m = Regex("^(.+?) (youtube|google|maps) par search.*$").matchEntire(low)!!
                search(m.groupValues[2], cmd.substring(0, m.groupValues[1].length)) }
            low.startsWith("search ") -> search("google", cmd.drop(7))
            low.contains("wifi") && (low.contains("settings") || low.contains("kholo") ||
                low.contains("on") || low.contains("band")) ->
                if (Build.VERSION.SDK_INT >= 29)
                    openIntent(Intent(Settings.Panel.ACTION_WIFI), "📶 Wi-Fi panel khola")
                else openIntent(Intent(Settings.ACTION_WIFI_SETTINGS), "📶 Wi-Fi settings")
            low.contains("bluetooth") ->
                openIntent(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "🔵 Bluetooth settings")
            low.contains("airplane") || low.contains("flight mode") ->
                openIntent(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), "✈️ Airplane mode settings")
            low.contains("display settings") || low.contains("brightness") ->
                openIntent(Intent(Settings.ACTION_DISPLAY_SETTINGS), "☀️ Display settings")
            low.contains("sound settings") ->
                openIntent(Intent(Settings.ACTION_SOUND_SETTINGS), "🔊 Sound settings")
            low.contains("scroll down") || low == "neeche" || low == "scroll" -> {
                swipe(true); "⬇ Scroll down" }
            low.contains("scroll up") || low == "upar" -> { swipe(false); "⬆ Scroll up" }
            low.contains("swipe left") || low.contains("left swipe") -> {
                swipeH(true); "⬅ Swipe left" }
            low.contains("swipe right") || low.contains("right swipe") -> {
                swipeH(false); "➡ Swipe right" }
            low.startsWith("long press ") -> tapByQuery(cmd.drop(11), "long")
            low.startsWith("double tap ") -> tapByQuery(cmd.drop(11), "double")
            low.startsWith("tap ") -> tapByQuery(cmd.drop(4), "tap")
            low.startsWith("click ") -> tapByQuery(cmd.drop(6), "tap")
            low.endsWith(" dabao") -> tapByQuery(cmd.dropLast(6), "tap")
            low.contains(" par tap karo") -> tapByQuery(cmd.substringBefore(" par tap karo"), "tap")
            low.contains(" click karo") -> tapByQuery(cmd.substringBefore(" click karo"), "tap")
            low.startsWith("type ") -> typeText(cmd.drop(5))
            low.startsWith("likho ") -> typeText(cmd.drop(6))
            low == "saaf karo" || low.startsWith("clear text") -> typeText("")
            low == "chipkao" || low == "paste" -> {
                val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
                if (clip.isEmpty()) "❌ Clipboard khaali hai" else typeText(clip) }
            low.endsWith(" dhundo") || low.startsWith("find ") -> {
                val q = if (low.startsWith("find ")) cmd.drop(5) else cmd.dropLast(7)
                val hit = snapshotItems().second.firstOrNull {
                    it.label.contains(q.trim(), true) }
                if (hit == null) "❌ \"$q\" screen par nahi mila"
                else "🔍 Mila: [${hit.index}] ${hit.label} — \"tap ${hit.index}\" bolo" }
            low.contains("torch on") || low.contains("flashlight on") -> setTorch(true)
            low.contains("torch off") || low.contains("flashlight off") -> setTorch(false)
            low.contains("torch") || low.contains("flashlight") -> setTorch(!torchOn)
            low.startsWith("open ") -> openApp(cmd.drop(5))
            Regex("^(.+?) (app )?(kholo|open karo|chalu karo|start karo|launch karo)$")
                .matchEntire(low) != null -> {
                val m = Regex("^(.+?) (app )?(kholo|open karo|chalu karo|start karo|launch karo)$")
                    .matchEntire(low)!!
                openApp(cmd.substring(0, m.groupValues[1].length)) }
            low.endsWith(" search karo") -> search("google", cmd.dropLast(12))
            low == "ai roko" || low == "stop ai" -> { aiRunning = false; aiGeneration++; slowScrolling = false; "⏸ AI/scroll roka" }
            low.startsWith("ai ") || low.startsWith("ai:") -> { val g = cmd.drop(3).trim(); if (g.isEmpty()) "🧠 AI ko kaam bolo: ai youtube me lofi search karo" else { aiGoal(g, result); "🧠 AI shuru…" } }
            low.startsWith("chutku ") -> { aiChat(cmd.drop(7).trim(), result); "🧠 …" }
            low.contains("dheere scroll") || low.contains("slow scroll") ||
                low.contains("scroll karte jao") || low.contains("scroll karte raho") -> {
                slowScroll(result); "🐢 Dheere scroll…" }
            low == "scroll roko" || low == "scroll band" || low == "scroll stop" -> {
                slowScrolling = false; "⏸ Scroll roka" }
            Regex("^(.+?) tak scroll karo$").matchEntire(low) != null -> {
                val m = Regex("^(.+?) tak scroll karo$").matchEntire(low)!!
                scrollUntil(cmd.substring(0, m.groupValues[1].length), false, result); "🔍 Dhundh raha hu…" }
            Regex("^(.+?) dhundh kar (tap|dabao).*$").matchEntire(low) != null -> {
                val m = Regex("^(.+?) dhundh kar (tap|dabao).*$").matchEntire(low)!!
                scrollUntil(cmd.substring(0, m.groupValues[1].length), true, result); "🔍 Dhundh raha hu…" }
            Regex("^(youtube|instagram|insta|chrome|telegram) (me|mein|par) (.+?) search karo$").matchEntire(low) != null -> {
                val m = Regex("^(youtube|instagram|insta|chrome|telegram) (me|mein|par) (.+?) search karo$").matchEntire(low)!!
                searchInApp(m.groupValues[1], cmd.substring(m.range.first).substringAfter(m.groupValues[2] + " ").removeSuffix(" search karo").trim(), result); "🔎 Search kar raha hu…" }
            low.startsWith("wait ") || low.startsWith("ruko ") -> {
                val n = Regex("(\\d+)").find(low)?.groupValues?.get(1)?.toLongOrNull() ?: 2
                "⏳ ${n}s ruka" }
            low == "history" || low == "pichle commands" -> {
                panelText?.text = "🕘 Pichle commands:\n" + history.takeLast(15).joinToString("\n") { "• $it" }
                "🕘 History neeche hai" }
            low.startsWith("copy karo ") -> {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("MuseDive", cmd.drop(10))); "📋 Copy kar diya" }
            low == "clipboard padho" -> {
                val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
                if (clip.isEmpty()) "📋 Clipboard khaali hai" else { speak(clip, force = true); "📋 $clip" } }
            low.startsWith("volume ") && low.any { it.isDigit() } -> {
                val pct = Regex("(\\d+)").find(low)?.groupValues?.get(1)?.toIntOrNull() ?: 50
                val max = audio().getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio().setStreamVolume(AudioManager.STREAM_MUSIC, (max * pct.coerceIn(0,100) / 100), AudioManager.FLAG_SHOW_UI)
                "🔊 Volume $pct%" }
            low.startsWith("url ") || low.startsWith("website ") -> {
                var u = cmd.substringAfter(" ").trim()
                if (!u.startsWith("http")) u = "https://$u"
                openIntent(Intent(Intent.ACTION_VIEW, Uri.parse(u)), "🌐 Khola: $u") }
            low.contains("speed slow")||low.contains("deliberate")->{actionSpeed=0;"🐢 Speed Deliberate"}
            low.contains("speed fast")||low.contains("speed tez")->{actionSpeed=2;"⚡ Speed Fast"}
            low.contains("speed normal")||low.contains("balanced")->{actionSpeed=1;"⚖ Speed Balanced"}
            low.contains("plan mode on")->{planMode=true;"📋 Plan mode ON - pehle plan, phir haan par action"}
            low.contains("plan mode off")->{planMode=false;"📋 Plan mode OFF"}
            low.startsWith("custom rules:")||low.startsWith("mere rules:")->{customRules=cmd.substringAfter(":").trim();getSharedPreferences("musedive",MODE_PRIVATE).edit().putString("rules",customRules).apply();"📌 Rules save: $customRules"}
            low.contains("rules dikhao")->{val r=getSharedPreferences("musedive",MODE_PRIVATE).getString("rules","")?:"";if(r.isEmpty())"📌 Rules nahi hain. Bolo: custom rules: pehle poochho" else "📌 Rules: $r"}
            low=="usage"||low.contains("kitna use")->{val mins=if(usageStart==0L)0 else (System.currentTimeMillis()-usageStart)/60000;"⏱ Session usage lagbhag $mins minute. Local commands free, AI key ka kharcha provider par."}
            low.contains("overlay saaf")||low.contains("pointer hatao")||low.contains("note hatao")->{clearOverlay();"🧹 Overlay saaf"}
            low.startsWith("note likho ")||low.startsWith("note ")->{showNote(cmd.substringAfter(" ").trim());"📝 Note screen par"}
            low.startsWith("pointer dikhao ")||low.startsWith("circle karo ")||low.startsWith("highlight karo ")->{val q=cmd.substringAfter("karo ").substringAfter("dikhao ").trim();val hit=snapshotItems().second.firstOrNull{it.label.contains(q,true)};if(hit==null)"❌ $q nahi mila" else {showPointer(hit.x,hit.y,hit.label);"👉 Pointer: ${hit.label}"}}
            low.contains("verify karo")||low.contains("check karo ho gaya")->{val lines=snapshotText();panelText?.text=lines.joinToString("\n");"✅ Verify: ab screen ${currentPackage()} par hai, list panel me"}
            low.contains("screen me kya hai")||low.contains("screenshot samjhao")->{aiChat("Screen par ye hai: "+snapshotText().joinToString("\n").take(2500)+"\nSimple Hinglish me samjhao kya hai aur agla step kya ho sakta hai.",result);"🧠 Screen samjha raha hu"}
            else -> {
                // Sirf app ka naam bola to bhi kholo: "youtube", "insta", "termux"
                val hit = if (low.split(" ").size <= 3) matchApp(cmd) else null
                if (hit != null && hit.third >= 80) openApp(cmd)
                else {
                    val near = closestCommand(cmd)
                    showHeard("🎤 Suna: \"$cmd\"")
                    when {
                        near != null && near.second >= 0.6 -> {
                            main.postDelayed({ runSingle(near.first, result) }, 400)
                            "🤔 Suna: \"$cmd\" — sabse paas wala chala raha hu: \"${near.first}\""
                        }
                        near != null -> {
                            showConfirm(near.first) { runSingle(near.first, result) }
                            "🤔 Suna: \"$cmd\" — kya matlab tha: \"${near.first}\"? Upar ALLOW dabao, ya phir se bolo."
                        }
                        else -> "🤔 Suna: \"$cmd\" — ye command list me nahi mila. \"help\" bolo, saare commands dikhenge, ya app ka naam bolo jaise \"youtube kholo\"."
                    }
                }
            }
        }
        result(msg)
        if (reopen) main.postDelayed({ if (panel == null && !stopped) togglePanel() }, 900)
    }
    private fun clearOverlay(){overlayView?.let{runCatching{wm?.removeView(it)}};overlayView=null;pointerView?.let{runCatching{wm?.removeView(it)}};pointerView=null}
    private fun showNote(text:String){clearOverlay();val w=getSystemService(WINDOW_SERVICE) as WindowManager;wm=w;val tv=TextView(this).apply{this.text="📝 "+text;setTextColor(Color.WHITE);textSize=16f;setPadding(dp(14),dp(10),dp(14),dp(10));background=glass(18,Color.argb(220,10,20,40),Color.rgb(0,229,255))};val lp=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL;y=dp(70)};w.addView(tv,lp);overlayView=tv;main.postDelayed({clearOverlay()},8000)}
    private fun showPointer(x:Int,y:Int,label:String){clearOverlay();val w=getSystemService(WINDOW_SERVICE) as WindowManager;wm=w;val v=View(this).apply{background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setStroke(dp(4),Color.rgb(255,60,60));setColor(Color.TRANSPARENT)}};val size=dp(90);val lp=WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.START;this.x=x-size/2;this.y=y-size/2};w.addView(v,lp);pointerView=v;showNoteKeep(label);main.postDelayed({clearOverlay()},6000)}
    private fun showNoteKeep(text:String){val w=getSystemService(WINDOW_SERVICE) as WindowManager;val tv=TextView(this).apply{this.text="👉 "+text;setTextColor(Color.WHITE);textSize=15f;setPadding(dp(12),dp(8),dp(12),dp(8));background=glass(16,Color.argb(220,40,0,0),Color.rgb(255,60,60))};val lp=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL;y=dp(70)};w.addView(tv,lp);overlayView=tv}
    private fun setTorch(on: Boolean): String = try {
        val cm = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it)
                .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) "❌ Torch nahi mili."
        else { torchOn = on; cm.setTorchMode(id, on); if (on) "🔦 Torch ON" else "🔦 Torch OFF" }
    } catch (e: Exception) { "❌ Torch error: ${e.message}" }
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
                MotionEvent.ACTION_UP -> {
                    if (!moved && e.eventTime - downTime >= 600) {
                        stopped = false; view.active = true
                        if (panel == null) togglePanel()
                        startVoiceSession { msg -> panelText?.text = msg }
                    } else if (!moved && e.eventTime - downTime < 600) {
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
            text = if (stopped) "◉ V14 · STOP — CHALU dabao" else "◉ V14 · Online — likho ya 🎤 bolo"
            setTextColor(Color.rgb(0, 229, 255)); textSize = 13f; setPadding(dp(16), dp(8), dp(16), 0)
        }
        val title = TextView(this).apply {
            text = "M U S E D I V E  ·  V14"; setTextColor(Color.WHITE); textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.25f; setPadding(dp(16), dp(14), dp(16), 0)
        }
        val input = EditText(this).apply {
            hint = "ai youtube me lofi search karo · dheere scroll · help…"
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
            addView(chip("📸 Insta", "open instagram", status))
            addView(chip("🌐 Chrome", "open chrome", status))
            addView(chip("🔦 Torch", "torch", status))
        }
        val chips3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0)
            addView(chip("🎙 Session", "voice session chalu", status))
            addView(chip("🧪 Mic Test", "mic test", status))
            addView(chip("🎤 Bolo", "mic", status))
            addView(chip("📱 Apps", "apps", status))
            addView(chip("❓ Help", "help", status))
            addView(chip("📸 Shot", "screenshot", status))
        }
        val chips4 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0)
            addView(chip("🧠 AI", "ai ", status))
            addView(chip("🐢 Slow Scroll", "dheere scroll", status))
            addView(chip("⏸ Ruk Jao", "ruk jao", status))
            addView(chip("🕘 History", "history", status))
            addView(chip("👀 Dekho", "dekho mode", status))
            addView(chip("🤝 Madad", "madad mode", status))
            addView(chip("🚀 Khud", "khud karo mode", status))
            addView(chip("📜 Log", "action log", status))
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
                stopped = !stopped; orb?.active = !stopped; if (stopped) stopVoiceSession()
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
            addView(title); addView(status); addView(inputRow); addView(chips1); addView(chips2); addView(chips3); addView(chips4)
            addView(ScrollView(this@MuseDiveService).apply { addView(tv) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(footer)
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            (resources.displayMetrics.heightPixels * 0.78).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 0, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.CENTER }
        runCatching { w.addView(rootLayout, params); panel = rootLayout
            rootLayout.alpha = 0f; rootLayout.scaleX = 0.92f; rootLayout.scaleY = 0.92f
            rootLayout.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start() }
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
