package com.abhay.musedive

/**
 * SafetyGate — har kaam pehle yahan se guzrega.
 * ALLOW = kar sakte ho, CONFIRM = user se poochho, BLOCK = kabhi nahi.
 * Fix (AntiGem review 24 Dec 2026): plain contains() hata — "pin" ab
 * shopping/opinion/pincode ko, "pay" ab display/autoplay ko block nahi
 * karega (word-boundary regex). Blocklist badi: banks, CRED, trading,
 * DigiLocker, authenticator, password managers.
 */
object SafetyGate {
    enum class Decision { ALLOW, CONFIRM, BLOCK }

    private val blockedPackages = setOf(
        "com.phonepe.app", "net.one97.paytm",
        "com.google.android.apps.nbu.paisa.user", "in.org.npci.upiapp",
        "com.dreamplug.androidapp", "club.cred.android",
        "com.mobikwik_new", "com.freecharge.android",
        "com.snapwork.hdfc", "com.csam.icici.bank.imobile",
        "com.axis.mobile", "com.msf.kbank.mobile",
        "com.sbi.lotus.intouch", "com.onlinesbi.mbanking",
        "com.baroda.mconnect", "com.pnb.one", "com.canarabank.mobility",
        "com.zerodha.kite3", "com.nextbillion.groww",
        "in.gov.digilocker.android",
        "com.google.android.apps.authenticator2", "com.azure.authenticator",
        "com.authy.authy", "com.lastpass.lpandroid", "com.x8bit.bitwarden",
        "com.agilebits.onepassword", "com.dashlane",
        "com.whatsapp", "com.whatsapp.w4b"
    )
    // Dot-segment exact match (v3 fix): "upi" ab stupid/cupid/groupie
    // jaise naamon ko block nahi karega — sirf poora segment mile tabhi.
    // e.g. com.example.upi.app -> BLOCK, com.stupid.game -> ALLOW.
    private val blockedSegments = setOf("bank", "upi", "paytm", "phonepe", "wallet")

    private fun wordRegex(words: List<String>) =
        Regex("""\b(${words.joinToString("|") { Regex.escape(it) }})\b""")

    private val confirmRegex = wordRegex(listOf(
        "send", "bhejo", "delete", "hatao", "pay", "payment", "install",
        "uninstall", "allow", "permit", "confirm", "order", "buy",
        "transfer", "withdraw", "call"))
    private val blockRegex = wordRegex(listOf(
        "otp", "pin", "password", "cvv", "upi pin", "mpin", "passcode"))

    fun isBlockedPackage(packageName: String?): Boolean {
        val pkg = packageName.orEmpty().lowercase()
        if (pkg.isEmpty()) return false
        if (blockedPackages.any { pkg == it || pkg.startsWith("$it.") }) return true
        return pkg.split('.').any { it in blockedSegments }
    }

    fun check(packageName: String?, action: String, targetText: String?): Decision {
        if (isBlockedPackage(packageName)) return Decision.BLOCK
        val t = targetText.orEmpty().lowercase()
        if (blockRegex.containsMatchIn(t)) return Decision.BLOCK
        if (confirmRegex.containsMatchIn(t)) return Decision.CONFIRM
        if (action == "type" && t.length > 200) return Decision.CONFIRM
        return Decision.ALLOW
    }
}
