package com.abhay.musedive

/**
 * V14 command catalog — har line ek asli chalne wala command example hai
 * (Hindi/Hinglish + English dono). help isi list se banta hai, isliye
 * jo help me dikhta hai wahi app samajhta hai. Count help ke upar dikhta hai.
 */
object CommandCatalog {
    val groups: List<Pair<String, List<String>>> = listOf(
        "📱 APP KHOLNA (koi bhi app naam se)" to listOf(
            "youtube kholo", "open youtube", "insta kholo", "instagram open karo",
            "telegram kholo", "chrome kholo", "camera kholo", "gallery kholo",
            "tasveer kholo", "ghadi kholo", "hisab kholo", "calculator kholo",
            "naksha kholo", "maps kholo", "gmail kholo", "mail kholo",
            "termux kholo", "github kholo", "chatgpt kholo", "spotify kholo",
            "gana app kholo", "files kholo", "contacts kholo", "sampark kholo",
            "calendar kholo", "play store kholo", "youtube", "insta",
            "apps", "saari apps dikhao", "app list"
        ),
        "👆 TAP / TOUCH" to listOf(
            "tap Search", "Search dabao", "tap 5", "click Play", "Play par tap karo",
            "Play click karo", "long press Photo", "double tap Video",
            "beech me tap karo", "center tap", "tap 500 800",
            "upar tap karo", "neeche tap karo", "left tap", "right tap",
            "zoom in", "zoom out", "bada karo", "chhota karo",
            "X dhundo", "find Settings", "Search dhundh kar tap karo",
            "pointer dikhao Search", "circle karo Search", "highlight karo Search"
        ),
        "⬇ SCROLL / SWIPE" to listOf(
            "scroll down", "scroll up", "neeche", "upar", "page down", "page up",
            "sabse neeche", "sabse upar", "bottom tak", "top tak",
            "dheere scroll", "scroll karte jao", "scroll roko", "slow scroll",
            "swipe left", "swipe right", "left swipe", "right swipe",
            "refresh karo", "pull refresh", "Comments tak scroll karo",
            "swipe 200 900 200 300"
        ),
        "⌨️ TYPE / TEXT" to listOf(
            "type hello dost", "likho hello dost", "saaf karo", "clear text",
            "chipkao", "paste", "sab select karo", "select all",
            "copy selected", "cut karo", "enter dabao", "search enter",
            "ek akshar mitao", "last word mitao", "keyboard band karo",
            "copy karo hello", "clipboard padho", "note likho yaad rakho",
            "overlay saaf", "note hatao"
        ),
        "🧭 NAVIGATION / SYSTEM" to listOf(
            "back", "piche", "wapas", "home", "ghar", "recents", "recent apps",
            "notifications kholo", "quick settings", "screenshot", "lock karo",
            "screen band karo", "split screen", "power menu",
            "notification band karo", "phir se karo", "repeat karo",
            "undo karo", "panel band karo", "orb chhupao", "orb dikhao"
        ),
        "🔊 VOLUME / GANA / MEDIA" to listOf(
            "volume badhao", "volume up", "volume kam karo", "volume down",
            "volume 50", "awaaz badhao", "awaaz tez karo", "awaaz kam karo",
            "mute", "unmute", "ring volume badhao", "ring volume kam karo",
            "alarm volume badhao", "notification volume kam karo",
            "silent mode", "vibrate mode", "normal mode",
            "gana chalao", "play", "gana roko", "pause", "gana band karo",
            "agla gana", "next song", "pichla gana", "previous song",
            "video aage karo", "video peeche karo", "media stop"
        ),
        "⚙️ SETTINGS KHOLNA" to listOf(
            "settings kholo", "wifi settings", "wifi kholo", "bluetooth settings",
            "airplane mode settings", "flight mode settings", "display settings",
            "brightness settings", "sound settings", "battery settings",
            "storage settings", "apps settings", "accessibility settings",
            "developer settings", "about phone", "date time settings",
            "language settings", "keyboard settings", "wallpaper settings",
            "notification settings", "privacy settings", "security settings",
            "accounts settings", "location settings", "hotspot settings",
            "data usage", "mobile network settings", "sim settings",
            "default apps settings", "backup settings", "system update",
            "do not disturb settings", "nfc settings", "vpn settings"
        ),
        "🔎 SEARCH / INTERNET" to listOf(
            "google par cricket", "youtube par lofi", "maps par Delhi",
            "play store par whatsapp", "search mausam", "cricket search karo",
            "youtube me lofi search karo", "instagram me dost search karo",
            "chrome me news search karo", "telegram me channel search karo",
            "Delhi ka rasta", "directions to Delhi", "paas me chai",
            "nearby petrol pump", "url example.com", "website wikipedia.org",
            "link kholo example.com"
        ),
        "📞 CALL / MESSAGE / SHARE (bhejna tumhare haath me)" to listOf(
            "call 9876543210", "phone karo 9876543210", "dialer kholo",
            "sms likho hello", "message likho hello", "email likho hello",
            "share karo hello dost", "contact jodo", "naya contact",
            "calendar event banao", "reminder lagao kal 7 baje",
            "youtube app info", "youtube uninstall"
        ),
        "⏰ TIME / ALARM / TIMER" to listOf(
            "time kya hai", "samay batao", "date batao", "tarikh batao",
            "aaj ka din", "alarm 7 baje", "alarm 7:30 sham", "alarm 6 subah",
            "timer 5 minute", "timer 30 second", "timer 1 ghanta",
            "stopwatch kholo", "ghadi me alarm dikhao", "wait 3", "ruko 2"
        ),
        "ℹ️ INFO / BATTERY / PHONE" to listOf(
            "battery kitni hai", "battery charging hai kya", "storage kitna bacha",
            "ram kitni hai", "phone info", "device info", "android version",
            "screen size", "kaun sa app khula hai", "current app",
            "internet hai kya", "network check karo", "usage",
            "kitna use hua", "verify karo", "screen padho", "padh kar sunao",
            "screen me kya hai", "screenshot samjhao", "history",
            "pichle commands", "history saaf karo"
        ),
        "📷 CAMERA / TORCH / FILES" to listOf(
            "torch", "torch on", "torch off", "flashlight on", "flashlight off",
            "photo kheecho", "camera photo mode", "video banao",
            "downloads kholo", "documents kholo", "tasveerein dikhao",
            "screenshot lo"
        ),
        "🧠 AI / SKYDIVE (key lage to)" to listOf(
            "ai youtube me lofi search karo", "ai settings me battery dhundo",
            "ai roko", "stop ai", "chutku cricket kya hai", "plan mode on",
            "plan mode off", "haan karo youtube kholo", "speed slow",
            "speed normal", "speed fast", "custom rules: pehle poochho",
            "rules dikhao", "youtube kholo phir search dabao",
            "chrome kholo phir scroll down"
        ),
        "🎲 HISAAB / CONVERT / FUN" to listOf(
            "hisaab 5+3", "calculate 12*8", "kitna hota hai 100/4",
            "5 km mile me", "10 mile km me", "100 dollar rupee me",
            "1 ghanta minute me", "2 kg gram me", "sikka uchhalo",
            "coin toss", "pasa phenko", "dice", "random number",
            "1 se 100 tak number", "joke sunao", "chutkula sunao",
            "motivation do", "shayari sunao", "hello", "kaun ho tum",
            "tumhara naam kya hai", "shukriya", "bye dost"
        ),
        "🎤 VOICE / PANEL / SAFETY" to listOf(
            "mic", "bolo", "suno", "voice command", "awaaz band karo",
            "awaaz chalu karo", "voice off", "voice on", "chup",
            "awaaz tez bolo", "awaaz dheere bolo", "help", "madad",
            "commands", "help scroll", "help settings", "help volume",
            "help ai", "help app"
        ),
        "◉ V12 SKYDIVE SESSION (lagatar voice + AI aankh)" to listOf(
            "voice session chalu", "lagatar suno", "session shuru karo",
            "session band karo", "sunna band karo", "ruk jao",
            "ai youtube me lofi search karo", "naya kaam settings kholo",
            "screen dekho", "session status"
        ),
        "◉ V14 AI-FIRST (kuch bhi bolo, command yaad nahi karna)" to listOf(
            "arre youtube par lofi wala gana laga do",
            "screen par jo dikh raha hai samjhao",
            "settings me jaakar wifi wala kholo",
            "thoda neeche karo, aur neeche",
            "ye wala video band karke dusra chalao",
            "mujhe kal subah saat baje uthana hai",
            "dekho mode", "madad mode", "khud karo mode",
            "ruk jao", "session band karo"
        ),
        "◉ MODE / LOG (mic fix + 3 mode + log)" to listOf(
            "dekho mode", "madad mode", "khud karo mode", "mode kya hai",
            "action log", "kya kiya", "mic test", "voice session chalu",
            "session band karo", "pointer dikhao Search"
        )
    )
    val total: Int get() = groups.sumOf { it.second.size }
    fun helpText(filter: String = ""): String {
        val f = filter.lowercase().trim()
        val chosen = if (f.isEmpty()) groups
            else groups.filter { (name, cmds) ->
                name.lowercase().contains(f) || cmds.any { it.lowercase().contains(f) }
            }
        if (chosen.isEmpty())
            return "❓ \"$filter\" wala group nahi mila. Sirf \"help\" likho, saare $total commands milenge."
        val sb = StringBuilder()
        sb.append("❓ MUSEDIVE V14 AI-FIRST — kuch bhi bolo, AI samjhega\n")
        sb.append("Neeche wale $total sirf bina-key fallback examples hain.\n")
        sb.append("Key lagi ho to command yaad karne ki zaroorat nahi.\n")
        for ((name, cmds) in chosen) {
            sb.append("\n").append(name).append(" (").append(cmds.size).append(")\n")
            for (c in cmds) sb.append("• ").append(c).append("\n")
        }
        sb.append("\nSafety: bank/UPI/WhatsApp blocked, send/delete/pay/call/uninstall par CONFIRM, OTP/PIN/password BLOCK.")
        return sb.toString()
    }
}
