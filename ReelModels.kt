package com.ahmed.reelscutterstudio

data class CaptionChunk(
    val text: String,
    val isQuran: Boolean,
    val startMs: Long,
    val endMs: Long
)

data class ReelCandidate(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val score: Int,
    val reason: String,
    val captionText: String,
    val chunks: List<CaptionChunk>,
    val selected: Boolean = true
)

data class RenderedClipResult(
    val clipId: String,
    val label: String,
    val outputPath: String,
    val durationSec: Long
)

object ReelTextFormatter {

    private val quranPattern = Regex("(«[^»]+»|﴿[^﴾]+﴾)")

    fun buildChunks(rawText: String, startMs: Long, endMs: Long): List<CaptionChunk> {
        val cleaned = rawText.trim().replace(Regex("\\s+"), " ")
        val sourceText = if (cleaned.isNotEmpty()) {
            cleaned
        } else {
            "تأمل هادئ ومختصر بأسلوب النور الهادي"
        }

        val tokens = mutableListOf<Pair<String, Boolean>>()
        var lastIndex = 0

        for (match in quranPattern.findAll(sourceText)) {
            if (match.range.first > lastIndex) {
                val plainPart = sourceText.substring(lastIndex, match.range.first).trim()
                splitIntoShortGroups(plainPart).forEach { grp ->
                    tokens.add(grp to false)
                }
            }
            val quranPart = match.value.trim()
            splitIntoShortGroups(quranPart).forEach { grp ->
                tokens.add(grp to true)
            }
            lastIndex = match.range.last + 1
        }

        if (lastIndex < sourceText.length) {
            val tailPart = sourceText.substring(lastIndex).trim()
            splitIntoShortGroups(tailPart).forEach { grp ->
                tokens.add(grp to false)
            }
        }

        val finalGroups = if (tokens.isEmpty()) {
            listOf("نقطة مركزة قصيرة" to false)
        } else {
            tokens
        }

        val safeDuration = (endMs - startMs).coerceAtLeast(1500L)
        val stepMs = safeDuration / finalGroups.size

        return finalGroups.mapIndexed { idx, (phrase, isQuran) ->
            val cStart = startMs + (idx * stepMs)
            val cEnd = if (idx == finalGroups.lastIndex) endMs else (cStart + stepMs).coerceAtMost(endMs)
            CaptionChunk(
                text = phrase,
                isQuran = isQuran,
                startMs = cStart,
                endMs = cEnd.coerceAtLeast(cStart + 400L)
            )
        }
    }

    private fun splitIntoShortGroups(text: String): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val remaining = words.size - i
            val take = when {
                remaining <= 4 -> remaining
                remaining == 5 -> 3
                else -> 3
            }
            result.add(words.subList(i, i + take).joinToString(" "))
            i += take
        }
        return result
    }

    fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format("%02d:%02d", mins, secs)
    }

    fun buildCandidatesFromGemini(
        suggestions: List<Triple<Int, String, String>>,
        durationMs: Long
    ): List<ReelCandidate> {
        if (suggestions.isEmpty()) return emptyList()
        val safeDuration = durationMs.coerceAtLeast(20_000L)
        val count = suggestions.size.coerceAtMost(4)
        val sliceMs = (safeDuration / count).coerceIn(15_000L, 60_000L)

        return suggestions.take(count).mapIndexed { idx, (_, reason, captionText) ->
            val start = (idx * sliceMs).coerceAtMost((safeDuration - 10_000L).coerceAtLeast(0L))
            val end = (start + sliceMs).coerceAtMost(safeDuration)
            val cleanReason = reason.ifBlank { "مقطع مرشح عبر Gemini بأسلوب النور الهادي" }
            val cleanCaption = captionText.ifBlank { "مقطع مختار عبر Gemini" }
            ReelCandidate(
                id = "REEL_${idx + 1}",
                startMs = start,
                endMs = end,
                score = (95 - idx * 3).coerceIn(78, 97),
                reason = cleanReason,
                captionText = cleanCaption,
                chunks = buildChunks(cleanCaption, start, end),
                selected = idx == 0
            )
        }
    }
}
