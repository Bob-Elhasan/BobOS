package com.bobos.shell.assistant

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gemini through Google's public Generative Language REST API with the
 * user's own key from Google AI Studio. Works without Google Play services.
 */
class GeminiBackend(private val context: Context, private val apiKey: String, private val model: String) : AssistantBackend {

    @Volatile
    private var connection: HttpURLConnection? = null

    @Volatile
    private var cancelled = false

    override fun cancel() {
        cancelled = true
        runCatching { connection?.disconnect() }
    }

    private fun toJson(v: Any?): Any? = when (v) {
        is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put(k.toString(), toJson(x)) } }
        is List<*> -> JSONArray().also { a -> v.forEach { a.put(toJson(it)) } }
        else -> v
    }

    private fun fromJson(o: JSONObject): Map<String, Any?> = o.keys().asSequence().associateWith { k ->
        when (val v = o.get(k)) {
            is JSONObject -> fromJson(v)
            JSONObject.NULL -> null
            else -> v
        }
    }

    private fun tools(): JSONArray = JSONArray().put(
        JSONObject().put(
            "functionDeclarations",
            JSONArray().also { list ->
                AssistantTools.specs.forEach { s ->
                    val fn = JSONObject().put("name", s.name).put("description", s.description)
                    if (s.properties.isNotEmpty()) {
                        fn.put(
                            "parameters",
                            JSONObject().put("type", "object").put("properties", toJson(s.properties)).put("required", JSONArray(s.required)),
                        )
                    }
                    list.put(fn)
                }
            },
        ),
    )

    override fun reply(history: List<ChatMessage>, onText: (String) -> Unit, onTool: (String) -> Unit): String {
        cancelled = false
        val control = AssistantStore.allowControl(context)
        val contents = JSONArray()
        history.forEach { m ->
            val parts = JSONArray()
            m.imageJpeg?.let {
                parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", Base64.encodeToString(it, Base64.NO_WRAP))))
            }
            parts.put(JSONObject().put("text", m.text.ifBlank { "…" }))
            contents.put(JSONObject().put("role", if (m.fromUser) "user" else "model").put("parts", parts))
        }
        val full = StringBuilder()
        repeat(12) {
            if (cancelled) return full.toString()
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", AssistantTools.systemPrompt(context, control)))))
                .put("contents", contents)
            if (control) body.put("tools", tools())

            // Every part the model sends is kept as-is (including thought signatures) and sent back with the tool results.
            val modelParts = JSONArray()
            val calls = ArrayList<JSONObject>()
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse").openConnection() as HttpURLConnection)
            connection = conn
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 15_000
                conn.readTimeout = 120_000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", apiKey)
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                if (conn.responseCode !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    val msg = runCatching { JSONObject(err).getJSONObject("error").getString("message") }.getOrDefault("HTTP ${conn.responseCode}")
                    throw IllegalStateException("Gemini: $msg")
                }
                conn.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (cancelled) break
                        if (!line.startsWith("data:")) continue
                        val chunk = runCatching { JSONObject(line.removePrefix("data:").trim()) }.getOrNull() ?: continue
                        val parts = chunk.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                        for (i in 0 until parts.length()) {
                            val p = parts.getJSONObject(i)
                            modelParts.put(p)
                            p.optJSONObject("functionCall")?.let { calls += it }
                            if (p.has("text") && !p.optBoolean("thought")) {
                                val t = p.getString("text")
                                full.append(t)
                                onText(t)
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (calls.isEmpty() || cancelled) return full.toString()

            contents.put(JSONObject().put("role", "model").put("parts", modelParts))
            val responses = JSONArray()
            calls.forEach { call ->
                val name = call.optString("name")
                val args = call.optJSONObject("args")?.let { fromJson(it) } ?: emptyMap()
                onTool(describeTool(name, args))
                val out = AssistantTools.run(context, name, args)
                responses.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", JSONObject().put("result", out))))
            }
            contents.put(JSONObject().put("role", "user").put("parts", responses))
            if (full.isNotEmpty() && !full.endsWith("\n")) {
                full.append("\n\n")
                onText("\n\n")
            }
        }
        return full.toString()
    }
}
