package com.abhay.musedive

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * V13 AI brain — Skydive-same loop ka dimag.
 * OpenAI-compatible providers: Gemini (free tier), OpenRouter (free models),
 * OpenAI, nabh. Key SIRF phone ke private prefs me rehti hai — chat me kabhi nahi.
 * Screenshot (JPEG base64) sirf tab jata hai jab user AI kaam bole,
 * aur blocked app (bank/UPI/WhatsApp) ki screen kabhi nahi bhejte.
 */
object AiBrain {
    // Free preset 1: Google AI Studio ki free Gemini key.
    const val GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    const val GEMINI_MODEL = "gemini-2.5-flash"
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
    fun model(c: Context) = prefs(c).getString("model", GEMINI_MODEL).orEmpty()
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
     * V13: awaaz (WAV) seedha AI ko — transcription + intent EK saath.
     * Jawab JSON: {"heard":"...","command":"youtube kholo"}
     * Gemini free key par native audio API, baaki par OpenAI-style input_audio.
     * Blocking call — background thread se chalao.
     */
    fun askAudio(c: Context, wav: ByteArray): String {
        val key = prefs(c).getString("key", "").orEmpty()
        if (key.isBlank()) throw IllegalStateException("AI key nahi hai")
        val prompt = "Ye Hindi/Hinglish/English voice command hai, Android phone ke liye. " +
            "SIRF JSON do, kuch aur nahi: {\"heard\":\"jo suna wo\",\"command\":\"Hinglish command jaise youtube kholo / scroll down / volume badhao / ai youtube me lofi search karo\"}. " +
            "Agar baat-cheet hai, command nahi, to command me \"chutku <baat>\" likho. " +
            "Session band karne ko kaha ho to command \"session band karo\" rakho."
        val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
        return if (endpoint(c).contains("generativelanguage")) {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject()
                .put("parts", JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(JSONObject().put("inline_data", JSONObject()
                        .put("mime_type", "audio/wav").put("data", b64))))))
                .put("generationConfig", JSONObject().put("temperature", 0.1))
            val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
                model(c).ifBlank { GEMINI_MODEL } + ":generateContent"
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
            JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                .optString("text").trim()
        } else {
            val parts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
                .put(JSONObject().put("type", "input_audio").put("input_audio",
                    JSONObject().put("data", b64).put("format", "wav")))
            call(c, "Tum voice command samajhne wale ho. Sirf JSON do.", parts)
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
