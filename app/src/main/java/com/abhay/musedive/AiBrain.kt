package com.abhay.musedive

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * V15 AI-FIRST brain — har baat seedha yahan, fixed command baad me.
 * OpenAI-compatible providers: Gemini (free tier), OpenRouter (free models),
 * OpenAI, nabh. Key SIRF phone ke private prefs me rehti hai — chat me kabhi nahi.
 * Screenshot (JPEG base64) sirf tab jata hai jab user AI kaam bole,
 * aur blocked app (bank/UPI/WhatsApp) ki screen kabhi nahi bhejte.
 */
object AiBrain {
    // Free preset 1: Google AI Studio ki free Gemini key.
    const val GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    const val GEMINI_MODEL = "gemini-3.5-flash-lite" // V15: fast free-tier model (purana 2.5 naye users ke liye band)
    const val GEMINI_FALLBACK_MODEL = "gemini-3.8-flash" // V15: primary fail ho to ye
    // Free preset 2: OpenRouter free router (free vision model khud chunta hai).
    const val OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
    const val OPENROUTER_MODEL = "openrouter/free"

    fun prefs(c: Context) = c.getSharedPreferences("musedive_ai", Context.MODE_PRIVATE)
    fun hasKey(c: Context) = prefs(c).getString("key", "").orEmpty().isNotBlank()
    fun save(c: Context, endpoint: String, model: String, key: String) {
        prefs(c).edit().putString("endpoint", endpoint.trim())
            .putString("model", model.trim()).putString("key", key.trim()).apply()
    }
    fun clear(c: Context) { prefs(c).edit().clear().apply() }
    fun endpoint(c: Context) = prefs(c).getString("endpoint", GEMINI_ENDPOINT).orEmpty()
    fun model(c: Context): String {
        val saved = prefs(c).getString("model", GEMINI_MODEL).orEmpty().trim()
        // V15 migration: purana saved 2.5 model (404 deta tha) apne aap naye par le jao,
        // warna V14 se upgrade karne par wahi error phir aayega.
        return if (endpoint(c).contains("generativelanguage") &&
            (saved.isBlank() || saved.startsWith("gemini-2.5"))) GEMINI_MODEL else saved
    }
    fun providerName(c: Context): String {
        val e = endpoint(c)
        return when {
            e.contains("generativelanguage") -> "Gemini (free)"
            e.contains("openrouter") -> "OpenRouter (free)"
            e.contains("openai.com") -> "OpenAI"
            e.contains("nabh") -> "nabh"
            else -> "Custom AI"
        }
    }

    /** Blocking call — hamesha background thread se chalao. */
    fun ask(c: Context, system: String, user: String): String =
        call(c, system, JSONArray().put(JSONObject().put("type", "text").put("text", user)))

    /** Screenshot ke saath sawal — AI screen dekh kar jawab deta hai. Blocking. */
    fun askVision(c: Context, system: String, user: String, jpeg: ByteArray?): String {
        if (jpeg == null || jpeg.isEmpty()) return ask(c, system, user)
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        val parts = JSONArray()
            .put(JSONObject().put("type", "text").put("text", user))
            .put(JSONObject().put("type", "image_url").put("image_url",
                JSONObject().put("url", "data:image/jpeg;base64,$b64")))
        return try { call(c, system, parts) }
        catch (e: Exception) {
            // Kuch free model image nahi lete — text-only par gir jao, kaam na ruke.
            if ((e.message ?: "").contains("image", true)) ask(c, system, user) else throw e
        }
    }

    /**
     * V15 AI-FIRST: boli hui baat + screen screenshot + accessibility list
     * EK saath AI dimaag ko. Fixed command me badalna band — user kuch bhi
     * bole, AI uska matlab (goal) khud samjhe, jaise chutku samajhta hai.
     * Jawab JSON: {"heard":"jo suna","goal":"kya karna hai, apne shabdon me",
     *              "reply":"sirf baat-cheet ho to chhota Hinglish jawab, warna khaali"}
     * Gemini free key par native audio+image API, baaki par OpenAI-style.
     * Blocked app par screenshot/list null bhejte hain — screen kabhi nahi jati.
     * Blocking call — background thread se chalao.
     */
    fun askAudioScreen(c: Context, wav: ByteArray, screenText: String?, jpeg: ByteArray?,
                       mode: String, recent: String): String {
        val key = prefs(c).getString("key", "").orEmpty()
        if (key.isBlank()) throw IllegalStateException("AI key nahi hai")
        val prompt = "Tum MuseDive ho, Abhay ke phone ka AI agent, Skydive jaisa. " +
            "User ne kuch bola hai (audio), saath me uski phone screen ka screenshot aur screen list hai. " +
            "User fixed command nahi dega — wo kuch bhi, kisi bhi bhasha me (Hindi, English, Hinglish, Urdu, Bengali, koi bhi), tedha-medha, aadha-adhura bol sakta hai. Tum matlab samjho, bhasha par mat atko. Goal hamesha saaf Hinglish me likho. " +
            "SIRF JSON do, kuch aur nahi: " +
            "{\"heard\":\"jo suna wo, saaf shabdon me\"," +
            "\"goal\":\"phone par kya karna hai, poora kaam apne shabdon me; sirf baat-cheet/sawal ho to khaali\"," +
            "\"reply\":\"sirf baat-cheet ho to EK chhota Hinglish vakya jawab; kaam ho to khaali\"}. " +
            "Mode: $mode (dekho=sirf samjhao, madad=poochh kar karo, khud=khud karo). " +
            "Pichli baatein: $recent. " +
            "Session/sunna band karne ko kaha ho to goal me exactly 'session band karo' likho. " +
            "Rukne ko kaha ho to goal me exactly 'ruk jao' likho. " +
            "Bank/UPI/WhatsApp/password/OTP wala kaam goal me mat rakho, reply me mana karo." +
            if (screenText.isNullOrBlank()) " Screen blocked hai, screen nahi bheji gayi."
            else "\nScreen list:\n" + screenText.take(3000)
        val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
        val img64 = jpeg?.takeIf { it.isNotEmpty() }
            ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        return if (endpoint(c).contains("generativelanguage")) {
            val parts = JSONArray()
                .put(JSONObject().put("text", prompt))
                .put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", "audio/wav").put("data", b64)))
            if (img64 != null) parts.put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", "image/jpeg").put("data", img64)))
            val body = JSONObject().put("contents", JSONArray().put(JSONObject()
                .put("parts", parts)))
                .put("generationConfig", JSONObject().put("temperature", 0.2))
            fun attempt(m: String): String {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
                m + ":generateContent"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("AI audio error $code: ${text.take(160)}")
            return JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                .optString("text").trim()
            }
            val chosen = model(c).ifBlank { GEMINI_MODEL }
            try { attempt(chosen) }
            catch (e: Exception) {
                // Primary model fail ho (404/audio na le) to fallback model, kaam rukna nahi chahiye.
                if (chosen != GEMINI_FALLBACK_MODEL) attempt(GEMINI_FALLBACK_MODEL) else throw e
            }
        } else {
            val parts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
                .put(JSONObject().put("type", "input_audio").put("input_audio",
                    JSONObject().put("data", b64).put("format", "wav")))
            if (img64 != null) parts.put(JSONObject().put("type", "image_url")
                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$img64")))
            try { call(c, "Tum phone agent ho. Sirf JSON do.", parts) }
            catch (e: Exception) {
                // Kuch provider audio+image ek saath nahi lete — bina image phir try.
                if (img64 == null) throw e
                val p2 = JSONArray()
                    .put(JSONObject().put("type", "text").put("text", prompt))
                    .put(JSONObject().put("type", "input_audio").put("input_audio",
                        JSONObject().put("data", b64).put("format", "wav")))
                call(c, "Tum phone agent ho. Sirf JSON do.", p2)
            }
        }
    }

    private fun call(c: Context, system: String, userParts: JSONArray): String {
        val key = prefs(c).getString("key", "").orEmpty()
        if (key.isBlank()) throw IllegalStateException("AI key nahi hai")
        val body = JSONObject()
            .put("model", model(c).ifBlank { GEMINI_MODEL })
            .put("temperature", 0.2)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", userParts)))
        val conn = URL(endpoint(c)).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 60000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("AI error $code: ${text.take(160)}")
        val content = JSONObject(text).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").get("content")
        return when (content) {
            is String -> content.trim()
            is JSONArray -> buildString {
                for (i in 0 until content.length()) {
                    val p = content.optJSONObject(i) ?: continue
                    if (p.optString("type") == "text") append(p.optString("text"))
                }
            }.trim()
            else -> content.toString().trim()
        }
    }
}
