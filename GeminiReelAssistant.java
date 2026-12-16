package com.ahmed.reelscutterstudio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class GeminiReelAssistant {

    private static final String MODEL_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent";

    public static List<ReelModels.GeminiSuggestion> suggestReelSegments(
            String apiKey,
            String transcriptOrNotes,
            long durationMs
    ) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String cleanKey = apiKey.trim();
        long durationSec = Math.max(15L, durationMs / 1000L);
        String notes = (transcriptOrNotes == null) ? "" : transcriptOrNotes.trim();

        String prompt = "أنت مساعد لتحرير مقاطع Reels قصيرة بأسلوب النور الهادي (Warm Editorial).\n"
                + "مدة الفيديو الكلية: " + durationSec + " ثانية.\n"
                + "النص أو الملاحظات المدخلة:\n" + notes + "\n\n"
                + "أعد JSON فقط بصيغة مصفوفة من 3 عناصر كحد أقصى، كل عنصر يحتوي على:\n"
                + "- \"index\": رقم المقطع (1 إلى 3)\n"
                + "- \"reason\": سبب قصير باللغة العربية لاختيار المقطع كـ Reel\n"
                + "- \"captionText\": نص قصير مترابط مناسب للتقسيم إلى مجموعات 2 إلى 4 كلمات (واحفظ الآيات بين «...» أو ﴿...﴾ إن وجدت)";

        try {
            JSONObject payload = new JSONObject();
            JSONArray parts = new JSONArray().put(new JSONObject().put("text", prompt));
            JSONArray contents = new JSONArray().put(new JSONObject().put("parts", parts));
            payload.put("contents", contents);
            payload.put("generationConfig", new JSONObject().put("responseMimeType", "application/json"));
            String payloadJson = payload.toString();

            Map<String, String> h1 = new LinkedHashMap<>();
            h1.put("x-goog-api-key", cleanKey);

            Map<String, String> h2 = new LinkedHashMap<>();
            h2.put("Authorization", "Bearer " + cleanKey);

            List<ReelModels.GeminiSuggestion> res = executeRequest(MODEL_ENDPOINT + "?key=" + cleanKey, h1, payloadJson);
            if (!res.isEmpty()) return res;

            res = executeRequest(MODEL_ENDPOINT, h1, payloadJson);
            if (!res.isEmpty()) return res;

            res = executeRequest(MODEL_ENDPOINT, h2, payloadJson);
            if (!res.isEmpty()) return res;
        } catch (Throwable ignored) {
        }
        return new ArrayList<>();
    }

    private static List<ReelModels.GeminiSuggestion> executeRequest(
            String endpoint,
            Map<String, String> headers,
            String payloadJson
    ) throws Exception {
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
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
        if (code < 200 || code > 299) {
            conn.disconnect();
            return new ArrayList<>();
        }

        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        conn.disconnect();

        JSONObject root = new JSONObject(sb.toString());
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) return new ArrayList<>();

        JSONObject content = candidates.optJSONObject(0).optJSONObject("content");
        if (content == null) return new ArrayList<>();

        JSONArray parts = content.optJSONArray("parts");
        if (parts == null || parts.length() == 0) return new ArrayList<>();

        String rawJson = parts.optJSONObject(0).optString("text", "").trim();
        if (rawJson.isEmpty()) return new ArrayList<>();

        JSONArray arr = new JSONArray(rawJson);
        List<ReelModels.GeminiSuggestion> parsed = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;
            int idx = obj.optInt("index", i + 1);
            String reason = obj.optString("reason", "مقطع مرشح بواسطة Gemini").trim();
            String captionText = obj.optString("captionText", "").trim();
            if (!captionText.isEmpty()) {
                parsed.add(new ReelModels.GeminiSuggestion(idx, reason, captionText));
            }
        }
        return parsed;
    }
}
