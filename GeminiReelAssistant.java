package com.ahmed.reelscutterstudio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class GeminiReelAssistant {

    private static final String[] MODEL_ENDPOINTS = new String[]{
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"
    };

    public static ReelModels.GeminiExtractionResult suggestReelSegments(
            String apiKey,
            String transcriptOrNotes,
            long durationMs
    ) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return new ReelModels.GeminiExtractionResult(new ArrayList<>(), "يرجى لصق مفتاح Gemini API أولاً.");
        }
        String cleanKey = apiKey.replaceAll("\\s+", "").trim();
        long durationSec = Math.max(15L, durationMs / 1000L);
        String notes = (transcriptOrNotes == null) ? "" : transcriptOrNotes.trim();
        if (notes.isEmpty()) {
            return new ReelModels.GeminiExtractionResult(new ArrayList<>(), "يرجى إدخال نص تفريغ أو نقاط الفيديو أولاً.");
        }

        String trimmedNotes = notes.length() > 14000 ? notes.substring(0, 14000) : notes;

        String prompt = "أنت مساعد لتحرير مقاطع Reels قصيرة بأسلوب النور الهادي (Warm Editorial).\n"
                + "مدة الفيديو الكلية: " + durationSec + " ثانية.\n"
                + "النص أو التفريغ الزمني المدخل:\n" + trimmedNotes + "\n\n"
                + "اختر أفضل 1 إلى 3 مقاطع مكتملة المعنى تصلح كـ Reel قصير (مدة كل مقطع من 15 إلى 60 ثانية).\n"
                + "أعد JSON فقط بصيغة كائن يحتوي على مصفوفة \"reels\" أو مصفوفة مباشرة، وكل عنصر يحتوي على:\n"
                + "- \"index\": رقم المقطع (1 إلى 3)\n"
                + "- \"startSec\": وقت البداية بالثواني (رقم صحيح مستخرج من التوقيت [mm:ss] في النص إن وجد، وإلا 0)\n"
                + "- \"endSec\": وقت النهاية بالثواني (رقم صحيح مستخرج من التوقيت [mm:ss] في النص إن وجد، وإلا startSec + 30)\n"
                + "- \"reason\": سبب قصير باللغة العربية لاختيار المقطع\n"
                + "- \"captionText\": نص عربي واضح ومضبوط مناسب للتقسيم إلى مجموعات 2 إلى 4 كلمات (واحفظ الآيات القرآنية بين «...» أو ﴿...﴾ إن وجدت)";

        String lastError = "تعذر الاتصال بخدمة Gemini API.";

        try {
            JSONObject payload = new JSONObject();
            JSONArray parts = new JSONArray().put(new JSONObject().put("text", prompt));
            JSONArray contents = new JSONArray().put(new JSONObject().put("parts", parts));
            payload.put("contents", contents);
            payload.put("generationConfig", new JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.3));
            String payloadJson = payload.toString();

            for (String baseEndpoint : MODEL_ENDPOINTS) {
                Map<String, String> hQuery = new LinkedHashMap<>();
                AttemptOutcome o1 = executeRequest(baseEndpoint + "?key=" + cleanKey, hQuery, payloadJson);
                if (o1.suggestions != null && !o1.suggestions.isEmpty()) {
                    return new ReelModels.GeminiExtractionResult(o1.suggestions, "");
                }
                if (o1.error != null && !o1.error.isEmpty()) {
                    lastError = o1.error;
                }

                if (o1.httpCode == 400 || o1.httpCode == 403) {
                    if (o1.error != null && o1.error.toLowerCase().contains("api key")) {
                        return new ReelModels.GeminiExtractionResult(new ArrayList<>(), o1.error);
                    }
                }

                Map<String, String> hBearer = new LinkedHashMap<>();
                hBearer.put("Authorization", "Bearer " + cleanKey);
                AttemptOutcome o2 = executeRequest(baseEndpoint, hBearer, payloadJson);
                if (o2.suggestions != null && !o2.suggestions.isEmpty()) {
                    return new ReelModels.GeminiExtractionResult(o2.suggestions, "");
                }
            }
        } catch (Throwable err) {
            lastError = "خطأ في الاتصال: " + err.getMessage();
        }

        return new ReelModels.GeminiExtractionResult(new ArrayList<>(), lastError);
    }

    private static class AttemptOutcome {
        final int httpCode;
        final List<ReelModels.GeminiSuggestion> suggestions;
        final String error;

        AttemptOutcome(int httpCode, List<ReelModels.GeminiSuggestion> suggestions, String error) {
            this.httpCode = httpCode;
            this.suggestions = suggestions;
            this.error = error;
        }
    }

    private static AttemptOutcome executeRequest(
            String endpoint,
            Map<String, String> headers,
            String payloadJson
    ) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                conn.setRequestProperty(entry.getKey(), entry.getValue());
            }

            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(payloadJson);
                writer.flush();
            }

            int code = conn.getResponseCode();
            InputStream stream = (code >= 200 && code <= 299) ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }
            }
            String responseBody = sb.toString();

            if (code < 200 || code > 299) {
                String apiMsg = extractGoogleApiError(responseBody);
                String arabicHint = formatHttpErrorArabic(code, apiMsg);
                return new AttemptOutcome(code, new ArrayList<>(), arabicHint);
            }

            JSONObject root = new JSONObject(responseBody);
            JSONArray candidates = root.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                return new AttemptOutcome(code, new ArrayList<>(), "لم يُرجع Gemini مرشحين للنص المدخل (HTTP " + code + ").");
            }

            JSONObject content = candidates.optJSONObject(0).optJSONObject("content");
            if (content == null) {
                return new AttemptOutcome(code, new ArrayList<>(), "استجابة Gemini فارغة من المحتوى.");
            }

            JSONArray parts = content.optJSONArray("parts");
            if (parts == null || parts.length() == 0) {
                return new AttemptOutcome(code, new ArrayList<>(), "استجابة Gemini لا تحتوي على أجزاء نصية.");
            }

            String rawText = parts.optJSONObject(0).optString("text", "").trim();
            if (rawText.isEmpty()) {
                return new AttemptOutcome(code, new ArrayList<>(), "النص المُرجع من Gemini فارغ.");
            }

            List<ReelModels.GeminiSuggestion> parsed = parseFlexibleJson(rawText);
            if (parsed.isEmpty()) {
                return new AttemptOutcome(code, new ArrayList<>(), "تعذر تحليل رد Gemini كـ JSON مقاطع.");
            }
            return new AttemptOutcome(code, parsed, "");
        } catch (Throwable e) {
            return new AttemptOutcome(-1, new ArrayList<>(), "فشل الاتصال بالشبكة: " + e.getMessage());
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    private static List<ReelModels.GeminiSuggestion> parseFlexibleJson(String rawText) throws Exception {
        String cleaned = rawText.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceFirst("^```[a-zA-Z]*\\s*", "");
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.substring(0, cleaned.length() - 3).trim();
            }
        }

        JSONArray arr = null;
        if (cleaned.startsWith("[")) {
            arr = new JSONArray(cleaned);
        } else if (cleaned.startsWith("{")) {
            JSONObject obj = new JSONObject(cleaned);
            String[] knownKeys = new String[]{"reels", "segments", "clips", "items", "candidates"};
            for (String k : knownKeys) {
                if (obj.has(k) && obj.optJSONArray(k) != null) {
                    arr = obj.optJSONArray(k);
                    break;
                }
            }
            if (arr == null) {
                Iterator<String> keys = obj.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    JSONArray candidateArr = obj.optJSONArray(k);
                    if (candidateArr != null) {
                        arr = candidateArr;
                        break;
                    }
                }
            }
            if (arr == null && obj.has("captionText")) {
                arr = new JSONArray().put(obj);
            }
        } else {
            int firstBracket = cleaned.indexOf('[');
            int lastBracket = cleaned.lastIndexOf(']');
            if (firstBracket >= 0 && lastBracket > firstBracket) {
                arr = new JSONArray(cleaned.substring(firstBracket, lastBracket + 1));
            }
        }

        List<ReelModels.GeminiSuggestion> parsed = new ArrayList<>();
        if (arr == null) return parsed;

        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            int idx = item.optInt("index", i + 1);
            long startMs = parseFlexibleTimeMs(item, "startSec", "startTime", -1L);
            long endMs = parseFlexibleTimeMs(item, "endSec", "endTime", -1L);
            String reason = item.optString("reason", "مقطع مرشح بواسطة Gemini").trim();
            String captionText = item.optString("captionText", "").trim();
            if (captionText.isEmpty()) {
                captionText = item.optString("text", "").trim();
            }
            if (!captionText.isEmpty()) {
                parsed.add(new ReelModels.GeminiSuggestion(idx, startMs, endMs, reason, captionText));
            }
        }
        return parsed;
    }

    private static long parseFlexibleTimeMs(JSONObject item, String secKey, String strKey, long fallbackMs) {
        if (item.has(secKey)) {
            Object raw = item.opt(secKey);
            if (raw instanceof Number) {
                long sec = ((Number) raw).longValue();
                if (sec >= 0L) return sec * 1000L;
            } else if (raw instanceof String) {
                return ReelModels.parseTimestampToMs((String) raw, fallbackMs);
            }
        }
        if (item.has(strKey)) {
            return ReelModels.parseTimestampToMs(item.optString(strKey, ""), fallbackMs);
        }
        return fallbackMs;
    }

    private static String extractGoogleApiError(String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONObject err = root.optJSONObject("error");
            if (err != null) {
                String msg = err.optString("message", "").trim();
                String status = err.optString("status", "").trim();
                if (!status.isEmpty() && !msg.isEmpty()) return status + ": " + msg;
                if (!msg.isEmpty()) return msg;
            }
        } catch (Throwable ignored) {
        }
        return responseBody.length() > 160 ? responseBody.substring(0, 160) : responseBody;
    }

    private static String formatHttpErrorArabic(int code, String apiMsg) {
        String detail = (apiMsg == null || apiMsg.isEmpty()) ? "" : (" (" + apiMsg + ")");
        if (code == 400) {
            return "مفتاح Gemini API غير صالح أو الطلب مرفوض (HTTP 400)" + detail;
        } else if (code == 403) {
            return "مفتاح Gemini API غير مصرح له أو محظور (HTTP 403)" + detail;
        } else if (code == 404) {
            return "نموذج Gemini غير متاح لهذا المفتاح (HTTP 404)" + detail;
        } else if (code == 429) {
            return "تم تجاوز حد الاستخدام المجاني/المتاح لمفتاح Gemini (HTTP 429)" + detail;
        }
        return "خطأ من خادم Gemini (HTTP " + code + ")" + detail;
    }
}
