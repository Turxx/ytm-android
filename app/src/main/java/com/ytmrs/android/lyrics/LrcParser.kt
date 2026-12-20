package com.ytmrs.android.lyrics

/** A timed piece of a lyric line: a syllable, a word or several words. */
data class LyricPart(
    val startMs: Long,
    val durMs: Long,
    val text: String,
    val bg: Boolean = false
)

/** One timed lyric line, with optional translation and romanization. */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String? = null,
    val romanization: String? = null,
    val endMs: Long = 0L,
    val parts: List<LyricPart> = emptyList(),
    val instrumental: Boolean = false
) {
    /** True when the words or syllables have their own timing. */
    val hasWordTiming: Boolean get() = parts.any { !it.bg && it.durMs > 0 }

    /** True when there is text to sing or read. */
    val isSung: Boolean get() = !instrumental && text.isNotBlank()
}

/** Parses LRC text and finds the active line for a playback position. Ported from LyricsMan. */
object LrcParser {
    private val TIMESTAMP = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parse(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        var offsetMs = 0L
        val out = mutableListOf<LyricLine>()
        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val offsetMatch = OFFSET.find(line)
            if (offsetMatch != null && TIMESTAMP.find(line) == null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            val times = TIMESTAMP.findAll(line).toList()
            if (times.isEmpty()) continue
            val text = line.substring(times.last().range.last + 1)
                .replace(Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>"""), "")
                .trim()
            for (match in times) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val frac = match.groupValues[3]
                val millis = when (frac.length) {
                    0 -> 0L
                    1 -> (frac.toLongOrNull() ?: 0L) * 100L
                    2 -> (frac.toLongOrNull() ?: 0L) * 10L
                    else -> frac.take(3).toLongOrNull() ?: 0L
                }
                val totalMs = ((minutes * 60L + seconds) * 1000L + millis - offsetMs).coerceAtLeast(0L)
                out.add(LyricLine(totalMs, text.ifEmpty { "♪" }))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Gives every line without an end time the start of the next line. */
    fun fillEnds(lines: List<LyricLine>, durationMs: Long): List<LyricLine> {
        if (lines.isEmpty()) return lines
        return lines.mapIndexed { i, line ->
            if (line.endMs > line.timeMs) line
            else {
                val next = lines.getOrNull(i + 1)?.timeMs
                val end = when {
                    next != null && next > line.timeMs -> next
                    durationMs > line.timeMs -> durationMs
                    else -> 0L
                }
                line.copy(endMs = end)
            }
        }
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        if (positionMs < lines.first().timeMs) return -1
        var low = 0
        var high = lines.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}

/** Shared helpers for lyric text. */
internal object LyricText {
    fun decodeEntities(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '&') {
                val semi = text.indexOf(';', i + 1)
                if (semi in (i + 1)..(i + 10)) {
                    val entity = text.substring(i + 1, semi)
                    val rep = when {
                        entity == "amp" -> "&"
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity == "quot" -> "\""
                        entity == "apos" -> "'"
                        entity == "nbsp" -> " "
                        entity.startsWith("#x") || entity.startsWith("#X") ->
                            entity.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                        entity.startsWith("#") ->
                            entity.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                        else -> null
                    }
                    if (rep != null) {
                        out.append(rep)
                        i = semi + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    fun stripTags(text: String): String = text.replace(Regex("<[^>]+>"), "")

    fun clean(raw: String): String = decodeEntities(stripTags(raw)).replace(Regex("\\s+"), " ").trim()

    /** Like [clean], but keeps leading/trailing spaces so word parts join correctly. */
    fun cleanPart(raw: String): String = decodeEntities(stripTags(raw))
        .replace(Regex("[\\r\\n\\t]+"), " ")

    fun cleanKeepLines(raw: String): String = decodeEntities(stripTags(raw))
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace(Regex("\\s+"), " ")
}
