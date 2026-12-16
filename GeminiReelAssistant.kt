package com.ahmed.reelscutterstudio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiReelAssistant {

    private const val MODEL_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"

    suspend fun suggestReelSegments(
        apiKey: String,
        transcriptOrNotes: String,
        durationMs: Long
    ): List<Triple<Int, String, String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return@withContext emptyList()

        val durationSec = (durationMs / 1000L).coerceAtLeast(15L)
        val prompt = """
أنت مساعد لتحرير مقاطع Reels قصيرة بأسلوب النور الهادي (Warm Editorial).
مدة الفيديو الكلية: $durationSec ثانية.
النص أو الملاحظات المدخلة:
$transcriptOrNotes

أعد JSON فقط بصيغة مصفوفة من 3 عناصر كحد أقصى، كل عنصر يحتوي على:
- "index": رقم المقطع (1 إلى 3)
- "reason": سبب قصير باللغة العربية لاختيار المقطع كـ Reel
- "captionText": نص قصير مترابط مناسب للتقسيم إلى مجموعات 2 إلى 4 كلمات (واحفظ الآيات بين «...» أو ﴿...﴾ إن وجدت)
        """.trimIndent()

        val payloadJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json")
            )
        }.toString()

        val attempts = listOf(
            Pair("$MODEL_ENDPOINT?key=$cleanKey", mapOf("x-goog-api-key" to cleanKey)),
            Pair(MODEL_ENDPOINT, mapOf("x-goog-api-key" to cleanKey)),
            Pair(MODEL_ENDPOINT, mapOf("Authorization" to "Bearer $cleanKey"))
        )

        for ((endpoint, headers) in attempts) {
            try {
                val parsed = executeRequest(endpoint, headers, payloadJson)
                if (parsed.isNotEmpty()) return@withContext parsed
            } catch (_: Throwable) {
            }
        }

        emptyList()
    }

    private fun executeRequest(
        endpoint: String,
        headers: Map<String, String>,
        payloadJson: String
    ): List<Triple<Int, String, String>> {
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payloadJson)
            writer.flush()
        }

        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return emptyList()
        }

        val responseText = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()

        val root = JSONObject(responseText)
        val candidates = root.optJSONArray("candidates") ?: return emptyList()
        val firstContent = candidates.optJSONObject(0)?.optJSONObject("content") ?: return emptyList()
        val parts = firstContent.optJSONArray("parts") ?: return emptyList()
        val rawJson = parts.optJSONObject(0)?.optString("text", "")?.trim().orEmpty()
        if (rawJson.isEmpty()) return emptyList()

        val arr = JSONArray(rawJson)
        val parsed = mutableListOf<Triple<Int, String, String>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val idx = obj.optInt("index", i + 1)
            val reason = obj.optString("reason", "مقطع مرشح بواسطة Gemini").trim()
            val captionText = obj.optString("captionText", "").trim()
            if (captionText.isNotEmpty()) {
                parsed.add(Triple(idx, reason, captionText))
            }
        }
        return parsed
    }
}
