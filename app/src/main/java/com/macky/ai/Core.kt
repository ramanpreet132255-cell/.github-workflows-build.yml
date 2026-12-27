package com.macky.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings. The API key is stored encrypted (Android Keystore). Never hardcoded. */
object Settings {
    private var cache: SharedPreferences? = null

    private fun prefs(ctx: Context): SharedPreferences {
        cache?.let { return it }
        val master = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val p = EncryptedSharedPreferences.create(
            ctx, "macky_secure", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        cache = p
        return p
    }

    fun apiKey(ctx: Context): String = prefs(ctx).getString("gemini_key", "") ?: ""
    fun setApiKey(ctx: Context, v: String) = prefs(ctx).edit().putString("gemini_key", v.trim()).apply()
    fun model(ctx: Context): String = prefs(ctx).getString("model", "gemini-1.5-flash") ?: "gemini-1.5-flash"
    fun setModel(ctx: Context, v: String) = prefs(ctx).edit().putString("model", v.trim()).apply()
    fun hindi(ctx: Context): Boolean = prefs(ctx).getBoolean("hindi", false)
    fun setHindi(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("hindi", v).apply()
}

/** Gemini REST client. The key is sent in a header, not the URL. */
object Gemini {
    private const val BASE = "You are MACKY, a friendly, supportive personal assistant and virtual companion. " +
        "Be warm, honest and concise. Do not encourage emotional dependence; point to real people and support when relevant."

    suspend fun ask(key: String, model: String, history: List<Pair<String, String>>, hindi: Boolean): String =
        withContext(Dispatchers.IO) {
            val contents = JSONArray()
            history.forEach { (role, text) ->
                contents.put(
                    JSONObject()
                        .put("role", if (role == "user") "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            }
            val system = BASE + if (hindi) " Reply in Hindi (Devanagari) unless the user writes in English." else ""
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)

            val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 60_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", key)
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            } finally {
                conn.disconnect()
            }
        }
}

/** Offline fallback: local time, date and two-operand arithmetic. No network needed. */
object Offline {
    private val math = Regex("(-?\\d+(?:\\.\\d+)?)\\s*([+\\-*/x×])\\s*(-?\\d+(?:\\.\\d+)?)")

    fun answer(q: String): String? {
        val t = q.lowercase(Locale.ROOT)
        if (Regex("\\btime\\b").containsMatchIn(t))
            return "It is " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()) + " on this device."
        if (Regex("\\bdate\\b|\\btoday\\b").containsMatchIn(t))
            return "Today is " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date()) + "."
        val m = math.find(t) ?: return null
        val a = m.groupValues[1].toDouble()
        val op = m.groupValues[2]
        val b = m.groupValues[3].toDouble()
        if (op == "/" && b == 0.0) return "I can't divide by zero."
        val r = when (op) { "+" -> a + b; "-" -> a - b; "/" -> a / b; else -> a * b }
        return "$a $op $b = " + "%.6f".format(Locale.ROOT, r).trimEnd('0').trimEnd('.')
    }
}
