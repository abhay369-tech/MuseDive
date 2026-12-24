package com.abhay.musedive

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** V11 optional AI brain: OpenAI-compatible (OpenAI/OpenRouter/nabh). Key sirf phone ke private prefs me. */
object AiBrain {
    fun prefs(c: Context) = c.getSharedPreferences("musedive_ai", Context.MODE_PRIVATE)
    fun hasKey(c: Context) = prefs(c).getString("key", "").orEmpty().isNotBlank()
    fun save(c: Context, endpoint: String, model: String, key: String) {
        prefs(c).edit().putString("endpoint", endpoint.trim())
            .putString("model", model.trim()).putString("key", key.trim()).apply()
    }
    fun clear(c: Context) { prefs(c).edit().clear().apply() }
    fun endpoint(c: Context) = prefs(c).getString("endpoint", "https://api.openai.com/v1/chat/completions").orEmpty()
    fun model(c: Context) = prefs(c).getString("model", "gpt-4o-mini").orEmpty()

    /** Blocking call — hamesha background thread se chalao. */
    fun ask(c: Context, system: String, user: String): String {
        val key = prefs(c).getString("key", "").orEmpty()
        if (key.isBlank()) throw IllegalStateException("AI key nahi hai")
        val body = JSONObject()
            .put("model", model(c).ifBlank { "gpt-4o-mini" })
            .put("temperature", 0.2)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
        val conn = URL(endpoint(c)).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.connectTimeout = 20000; conn.readTimeout = 45000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("AI error $code: ${text.take(160)}")
        return JSONObject(text).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content").trim()
    }
}
