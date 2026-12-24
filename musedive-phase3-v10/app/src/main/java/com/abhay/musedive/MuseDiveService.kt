package com.abhay.musedive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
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

/** MuseDive Phase 2 V10 — Jarvis/Ultron orb + action engine + confirm gate. Skydive-style: local commands + optional AI brain loop. */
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
    override fun onDestroy() { recognizer?.destroy(); tts?.shutdown(); hideBubble(); instance = null; stopped = true; onStateChanged?.invoke(); super.onDestroy() }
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
    // ---------- V10: saari apps, Hindi naam, voice, zyada commands ----------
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
        val hit = matchApp(name) ?: return "❌ V10 \"$name\" app nahi mila. \"apps\" likho, saari list dikhegi."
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
            startActivity(launch); "🚀 V10 Khola: $label"
        } catch (e: Exception) {
            "❌ V10 App nahi khula ($label): ${e.javaClass.simpleName} ${e.message}"
        }
    }
    private fun appsText(): String {
        val apps = launcherApps()
        return "📱 Saari apps (${apps.size}) — naam bolo/likho, khul jayegi:\n" +
            apps.joinToString("\n") { (label, pkg) ->
                (if (SafetyGate.isBlockedPackage(pkg)) "⛔ " else "• ") + label }
    }
    private fun helpText() = """
        ❓ V10 COMMANDS (likho ya 🎤 bolo)
        • App: youtube / insta kholo / termux kholo (koi bhi app naam se)
        • apps = saari apps list · help = ye list
        • tap Search · Search dabao · tap 5 · long press X · double tap X
        • type/likho <text> · saaf karo · chipkao (paste)
        • scroll down/up · swipe left/right · neeche/upar
        • back/piche · home/ghar · recents · notifications · quick settings
        • screenshot · lock karo · torch on/off
        • volume badhao/kam · mute · gana chalao/roko/agla/pichla gana
        • alarm 7 baje · alarm 7:30 sham · timer 5 minute
        • google par <cheez> · youtube par <cheez> search karo
        • maps par <jagah> · play store par <app>
        • call <number> (pehle CONFIRM, dialer khulega)
        • wifi/bluetooth/display/sound settings kholo
        • time kya hai · date · battery kitni hai · screen padho
        • awaaz band/chalu · X dhundo (screen par)
        • Multi-step: youtube kholo phir search dabao
        • 🧠 ai <kaam> = Skydive-style AI khud step-by-step karega (key chahiye)
        • chutku <sawal> = AI chat · ai roko = band
        • dheere scroll / scroll karte jao · scroll roko
        • <cheez> tak scroll karo · <cheez> dhundh kar tap karo
        • youtube me <cheez> search karo (app khol+search+type khud)
        • volume 50 · copy karo <text> · clipboard padho · history
        • Orb long-press = seedha voice
        • V10 Skydive: plan mode on/off · speed slow/normal/fast
        • pointer dikhao X · circle karo X · note likho X · overlay saaf
        • custom rules: X · rules dikhao · usage · verify karo
        • screenshot samjhao · screen me kya hai (AI key se)
        Safety: bank/UPI/WhatsApp blocked, send/delete/pay/call CONFIRM. AI ko blocked screen kabhi nahi bhejte.
    """.trimIndent()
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
    private fun speak(text: String, force: Boolean = false) {
        if ((!voiceOn && !force) || !ttsReady) return
        val clean = text.replace(Regex("[^\\p{L}\\p{N} .,!?\\-:]"), " ")
            .replace(Regex("\\s+"), " ").trim().take(220)
        if (clean.isNotEmpty())
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "musedive")
    }
    private fun startVoice(result: (String) -> Unit) {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            result("🎤 Mic permission nahi hai — MuseDive app kholo, Mic Permission button dabao."); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            result("❌ Is phone par voice recognition nahi mila."); return
        }
        recognizer?.destroy()
        val rec = SpeechRecognizer.createSpeechRecognizer(this); recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { result("🎤 Bolo dost… Hindi me command bolo") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(code: Int) {
                result(when (code) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "🎤 Samjha nahi, phir bolo."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "🎤 Kuch suna nahi, phir try karo."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "🎤 Mic permission chahiye."
                    else -> "🎤 Voice error ($code), phir try karo." })
            }
            override fun onResults(b: Bundle?) {
                val said = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (said.isEmpty()) result("🎤 Samjha nahi, phir bolo.")
                else { result("🎤 Suna: \"$said\""); runCommand(said, result) }
            }
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo dost…")
        }
        tts?.stop(); rec.startListening(intent)
    }
    // ----- V10: slow scroll, AI loop, auto-search -----
    @Volatile private var slowScrolling = false
    @Volatile private var aiRunning = false
    private val history = mutableListOf<String>()
    @Volatile private var actionSpeed = 1 // 0 deliberate 1 balanced 2 fast
    @Volatile private var planMode=false
    private var customRules=""
    private var overlayView: TextView?=null
    private var pointerView: View?=null
    private var lastScreenHash=""
    private var usageStart=0L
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
    /** Skydive-style AI loop: goal -> screen -> AI ek command -> safety -> execute -> phir screen. */
    private fun aiGoal(goal: String, result: (String) -> Unit) {
        if (!AiBrain.hasKey(this)) {
            result("🧠 AI key nahi hai dost. MuseDive app me AI Brain section me apni key dalo (OpenAI/OpenRouter/nabh). Bina key ke local commands chalte rahenge."); return
        }
        if (SafetyGate.isBlockedPackage(currentPackage())) { result("⛔ Blocked app par AI nahi chalega."); return }
        if (aiRunning) { result("🧠 AI pehle se kaam kar raha hai — 'ai roko' bolo"); return }
        aiRunning = true; closePanel(); result("🧠 Samajh gaya dost, kar raha hu: $goal"); speak("Samajh gaya dost, kar raha hu")
        var stepNo = 0; var lastCmd = ""; var repeats = 0
        fun loop() {
            if (!aiRunning || stopped) { aiRunning = false; result("⏸ AI roka"); return }
            if (SafetyGate.isBlockedPackage(currentPackage())) { aiRunning = false; result("⛔ Blocked app aa gaya, AI ruk gaya."); return }
            if (++stepNo > 10) { aiRunning = false; result("🧠 10 step ho gaye, ruk raha hu. Phir bolo to aage karunga."); return }
            val screen = snapshotText().joinToString("\n").take(3500)
            val system = "Tum MuseDive ho, Android phone agent. Har baar SIRF ek command do, kuch aur nahi. " +
                "Allowed: open <app> | tap <label> | tap <number> | type <text> | scroll down | scroll up | back | home | wait | DONE <jawab> | ASK <sawal>. " +
                "User rules: "+(getSharedPreferences("musedive",MODE_PRIVATE).getString("rules","")?:"")+". Bank/UPI/WhatsApp/password/OTP kabhi mat chhuo. Send/delete/pay par DONE se pehle ASK karo. Hinglish samjho."
            val user = "Goal: $goal\nStep: $stepNo/10\nScreen:\n$screen"
            Thread {
                val reply = runCatching { AiBrain.ask(this, system, user) }
                    .getOrElse { "ASK AI se jawab nahi aaya: ${it.message}" }
                main.post {
                    val cmd = reply.lines().firstOrNull()?.trim().orEmpty()
                    when {
                        cmd.startsWith("DONE", true) -> { aiRunning = false
                            val ans = cmd.drop(4).trim().ifEmpty { "Ho gaya dost" }
                            result("✅ $ans"); speak(ans) }
                        cmd.startsWith("ASK", true) -> { aiRunning = false
                            result("❓ ${cmd.drop(3).trim()}"); speak(cmd.drop(3).trim()) }
                        cmd.equals("wait", true) -> main.postDelayed({ loop() }, 1800)
                        cmd.isEmpty() -> { aiRunning = false; result("🧠 AI khaali jawab diya, ruk gaya") }
                        else -> {
                            if (cmd == lastCmd) repeats++ else { repeats = 0; lastCmd = cmd }
                            if (repeats >= 2) { aiRunning = false; result("🧠 Ek hi step baar-baar ho raha tha, ruk gaya: $cmd"); return@post }
                            result("🧠 Step $stepNo: $cmd")
                            runSingle(cmd) { /* status */ }
                            main.postDelayed({ loop() }, 2000)
                        }
                    }
                }
            }.start()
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

    // Voice Hindi aksar Devanagari me aati hai ("यूट्यूब खोलो") — pehle Hinglish banao.
    private fun hinglish(s: String): String {
        var out = s
        val map = mapOf(
            "यूट्यूब" to "youtube", "इंस्टाग्राम" to "instagram", "टेलीग्राम" to "telegram",
            "क्रोम" to "chrome", "सेटिंग" to "settings", "कैमरा" to "camera",
            "गैलरी" to "gallery", "खोलो" to "kholo", "खोल" to "kholo",
            "पीछे" to "piche", "घर" to "ghar", "नीचे" to "neeche", "ऊपर" to "upar",
            "दबाओ" to "dabao", "लिखो" to "likho", "खोजो" to "search karo",
            "सर्च" to "search", "गाना" to "gana", "रोको" to "roko", "चलाओ" to "chalao",
            "अगला" to "agla", "पिछला" to "pichla", "अलार्म" to "alarm",
            "टाइमर" to "timer", "बजे" to "baje", "मिनट" to "minute",
            "टॉर्च" to "torch", "आवाज़" to "awaaz", "आवाज" to "awaaz",
            "बंद" to "band", "चालू" to "chalu", "समय" to "time",
            "बैटरी" to "battery", "स्क्रीन" to "screen", "पढ़ो" to "padho",
            "फिर" to "phir", "करो" to "karo", "पर" to "par", "कॉल" to "call",
            "वॉल्यूम" to "volume", "बढ़ाओ" to "badhao", "कम" to "kam",
            "लॉक" to "lock", "स्क्रीनशॉट" to "screenshot", "मदद" to "help",
            "ऐप्स" to "apps", "शाम" to "sham", "रात" to "raat", "सुबह" to "subah")
        for ((k, v) in map) out = out.replace(k, v)
        return out
    }
    fun runCommand(rawIn: String, result: (String) -> Unit) {
        val cmd = hinglish(rawIn).trim(); if (cmd.isEmpty()) return
        history.add(cmd); if (history.size > 30) history.removeAt(0)
        if (stopped) { result("⏸ STOP laga hai — CHALU dabao."); return }
        if(usageStart==0L) usageStart=System.currentTimeMillis()
        if(planMode && !cmd.lowercase().contains("plan mode off") && !cmd.lowercase().startsWith("haan karo") && !cmd.lowercase().startsWith("ha karo")){
            result("📋 Plan: 1) Screen inspect 2) '$cmd' ke steps 3) Safety check 4) Verify. Karne ke liye bolo: haan karo $cmd");return}
        val effective=if(cmd.lowercase().startsWith("haan karo "))cmd.drop(10).trim() else if(cmd.lowercase().startsWith("ha karo "))cmd.drop(8).trim() else cmd
        // Multi-step: "youtube kholo phir search dabao" — ek-ek karke, har ek safety se.
        val parts = effective.split(Regex("\\s+(phir|then)\\s+|;"))
            .map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size <= 1) runSingle(cmd, result)
        else parts.forEachIndexed { i, p ->
            main.postDelayed({ if (!stopped) runSingle(p, result) }, i * 1600L) }
    }
    private fun runSingle(cmd: String, result: (String) -> Unit) {
        val decision = SafetyGate.check(currentPackage(),
            if (cmd.startsWith("type", true) || cmd.startsWith("likho", true)) "type" else "action", cmd)
        if (decision == SafetyGate.Decision.BLOCK) { result("⛔ Blocked — ye nahi karunga."); return }
        val wrapped: (String) -> Unit = { msg ->
            if (!msg.startsWith("🎤")) speak(msg); result(msg) }
        if (decision == SafetyGate.Decision.CONFIRM) {
            showConfirm(cmd) { execute(cmd, wrapped) }; wrapped("⚠️ Confirm popup dekho"); return
        }
        execute(cmd, wrapped)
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
            low.contains("torch") || low.startsWith("ai ") || low.startsWith("chutku ") || low == "history" || low.endsWith("dhundo") || low.startsWith("find ")
        if (!keepPanel) closePanel()
        val reopen = Regex("^(tap |type |likho |scroll|swipe|neeche|upar|long press|double tap)")
            .containsMatchIn(low) || low.endsWith(" dabao") || low.contains("click karo")
        val msg: String = when {
            low.startsWith("help") || low == "madad" || low == "commands" -> {
                panelText?.text = helpText(); "❓ Saare commands neeche list me hain" }
            low.startsWith("apps") || low.contains("app list") || low.contains("saari apps") -> {
                panelText?.text = appsText(); "📱 Saari apps neeche list me hain" }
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
            low == "ai roko" || low == "stop ai" -> { aiRunning = false; slowScrolling = false; "⏸ AI/scroll roka" }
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
                else "🤔 Samjha nahi. \"help\" likho ya 🎤 bolo — saare commands milenge."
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
                        startVoice { msg -> panelText?.text = msg }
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
            text = if (stopped) "◉ V10 · STOP — CHALU dabao" else "◉ V10 · Online — likho ya 🎤 bolo"
            setTextColor(Color.rgb(0, 229, 255)); textSize = 13f; setPadding(dp(16), dp(8), dp(16), 0)
        }
        val title = TextView(this).apply {
            text = "M U S E D I V E  ·  V10"; setTextColor(Color.WHITE); textSize = 18f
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
            addView(chip("🎤 Bolo", "mic", status))
            addView(chip("📱 Apps", "apps", status))
            addView(chip("❓ Help", "help", status))
            addView(chip("📸 Shot", "screenshot", status))
        }
        val chips4 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0)
            addView(chip("🧠 AI", "ai ", status))
            addView(chip("🐢 Slow Scroll", "dheere scroll", status))
            addView(chip("⏸ Roko", "ai roko", status))
            addView(chip("🕘 History", "history", status))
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
            addView(title); addView(status); addView(inputRow); addView(chips1); addView(chips2); addView(chips3); addView(chips4)
            addView(ScrollView(this@MuseDiveService).apply { addView(tv) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(footer)
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.104).toInt(),
            (resources.displayMetrics.heightPixels * 0.78).toInt(),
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
