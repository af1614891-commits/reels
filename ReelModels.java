package com.ahmed.reelscutterstudio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ReelModels {

    public static class CaptionChunk {
        public final String text;
        public final boolean isQuran;
        public final long startMs;
        public final long endMs;

        public CaptionChunk(String text, boolean isQuran, long startMs, long endMs) {
            this.text = text;
            this.isQuran = isQuran;
            this.startMs = startMs;
            this.endMs = endMs;
        }
    }

    public static class GeminiSuggestion {
        public final int index;
        public final String reason;
        public final String captionText;

        public GeminiSuggestion(int index, String reason, String captionText) {
            this.index = index;
            this.reason = reason;
            this.captionText = captionText;
        }
    }

    public static class ReelCandidate {
        public final String id;
        public final long startMs;
        public final long endMs;
        public final int score;
        public final String reason;
        public final String captionText;
        public final List<CaptionChunk> chunks;
        public boolean selected;

        public ReelCandidate(
                String id,
                long startMs,
                long endMs,
                int score,
                String reason,
                String captionText,
                List<CaptionChunk> chunks,
                boolean selected
        ) {
            this.id = id;
            this.startMs = startMs;
            this.endMs = endMs;
            this.score = score;
            this.reason = reason;
            this.captionText = captionText;
            this.chunks = chunks;
            this.selected = selected;
        }
    }

    public static class RenderedClipResult {
        public final String clipId;
        public final String label;
        public final String outputPath;
        public final long durationSec;

        public RenderedClipResult(String clipId, String label, String outputPath, long durationSec) {
            this.clipId = clipId;
            this.label = label;
            this.outputPath = outputPath;
            this.durationSec = durationSec;
        }
    }

    private static final Pattern QURAN_PATTERN = Pattern.compile("(«[^»]+»|﴿[^﴾]+﴾)");

    public static List<CaptionChunk> buildChunks(String rawText, long startMs, long endMs) {
        String cleaned = rawText == null ? "" : rawText.trim().replaceAll("\\s+", " ");
        String sourceText = cleaned.isEmpty() ? "تأمل هادئ ومختصر بأسلوب النور الهادي" : cleaned;

        List<String> phrases = new ArrayList<>();
        List<Boolean> flags = new ArrayList<>();

        Matcher matcher = QURAN_PATTERN.matcher(sourceText);
        int lastIndex = 0;
        while (matcher.find()) {
            if (matcher.start() > lastIndex) {
                String plain = sourceText.substring(lastIndex, matcher.start()).trim();
                for (String grp : splitIntoShortGroups(plain)) {
                    phrases.add(grp);
                    flags.add(false);
                }
            }
            String quran = matcher.group().trim();
            for (String grp : splitIntoShortGroups(quran)) {
                phrases.add(grp);
                flags.add(true);
            }
            lastIndex = matcher.end();
        }
        if (lastIndex < sourceText.length()) {
            String tail = sourceText.substring(lastIndex).trim();
            for (String grp : splitIntoShortGroups(tail)) {
                phrases.add(grp);
                flags.add(false);
            }
        }
        if (phrases.isEmpty()) {
            phrases.add("نقطة مركزة قصيرة");
            flags.add(false);
        }

        long safeDuration = Math.max(1500L, endMs - startMs);
        long stepMs = safeDuration / phrases.size();
        List<CaptionChunk> result = new ArrayList<>();

        for (int i = 0; i < phrases.size(); i++) {
            long cStart = startMs + (i * stepMs);
            long cEnd = (i == phrases.size() - 1) ? endMs : Math.min(endMs, cStart + stepMs);
            result.add(new CaptionChunk(
                    phrases.get(i),
                    flags.get(i),
                    cStart,
                    Math.max(cStart + 400L, cEnd)
            ));
        }
        return result;
    }

    private static List<String> splitIntoShortGroups(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        String[] rawWords = text.trim().split("\\s+");
        List<String> words = new ArrayList<>();
        for (String w : rawWords) {
            if (!w.trim().isEmpty()) words.add(w.trim());
        }
        int i = 0;
        while (i < words.size()) {
            int remaining = words.size() - i;
            int take = (remaining <= 4) ? remaining : 3;
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < take; j++) {
                if (j > 0) sb.append(' ');
                sb.append(words.get(i + j));
            }
            out.add(sb.toString());
            i += take;
        }
        return out;
    }

    public static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long mins = totalSec / 60L;
        long secs = totalSec % 60L;
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    public static List<ReelCandidate> buildCandidatesFromGemini(
            List<GeminiSuggestion> suggestions,
            long durationMs
    ) {
        List<ReelCandidate> list = new ArrayList<>();
        if (suggestions == null || suggestions.isEmpty()) return list;

        long safeDuration = Math.max(20_000L, durationMs);
        int count = Math.min(4, suggestions.size());
        long sliceMs = Math.max(15_000L, Math.min(60_000L, safeDuration / count));

        for (int i = 0; i < count; i++) {
            GeminiSuggestion s = suggestions.get(i);
            long maxStart = Math.max(0L, safeDuration - 10_000L);
            long start = Math.min(maxStart, i * sliceMs);
            long end = Math.min(safeDuration, start + sliceMs);
            String reason = (s.reason == null || s.reason.trim().isEmpty())
                    ? "مقطع مرشح عبر Gemini بأسلوب النور الهادي"
                    : s.reason.trim();
            String caption = (s.captionText == null || s.captionText.trim().isEmpty())
                    ? "مقطع مختار عبر Gemini"
                    : s.captionText.trim();
            int score = Math.max(78, Math.min(97, 95 - i * 3));
            list.add(new ReelCandidate(
                    "REEL_" + (i + 1),
                    start,
                    end,
                    score,
                    reason,
                    caption,
                    buildChunks(caption, start, end),
                    i == 0
            ));
        }
        return list;
    }
}
