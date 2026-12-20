package com.ytmrs.android.lyrics

import org.json.JSONObject

/**
 * QQ Music's QRC format (Portato in Better Lyrics) and NetEase's word-timed
 * `yrc`: `[start,dur]` lines with `(start,dur)` per-syllable timing. Also
 * accepts LRC text.
 */
object QrcParser {
    private val LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val LRC_LINE = Regex("""^\[\d{1,3}:\d{2}""")
    private val SYLLABLE = Regex("""\((\d+),(\d+)(?:,\d+)?\)""")
    private val MULTI_STAMP = Regex("""^(?:\[\d+,\d+])+""")

    fun parse(raw: String?, durationMs: Long): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        var text = raw.trim()

        // Some providers wrap the QRC XML in a JSON object string.
        if (text.startsWith("{")) {
            text = try {
                val obj = JSONObject(text)
                if (obj.isNull("lyrics")) text
                else obj.optString("lyrics", text).takeIf { it.isNotBlank() && it != "null" } ?: text
            } catch (_: Exception) {
                text
            }
        }
        // QrcInfos XML: the content lives in LyricContent="...".
        val contentMatch = Regex("""LyricContent\s*=\s*"(.*?)"""", RegexOption.DOT_MATCHES_ALL).find(text)
        if (contentMatch != null) text = contentMatch.groupValues[1]
        text = LyricText.decodeEntities(text)

        val rawLines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // LRC-style QRC (some providers use `[mm:ss.xx]` lines inside the same XML).
        val timedLrc = rawLines.filter { LRC_LINE.containsMatchIn(it) }
        if (timedLrc.isNotEmpty() && rawLines.none { LINE.matches(it) }) {
            return LrcParser.parse(timedLrc.joinToString("\n"))
        }

        val out = mutableListOf<LyricLine>()
        for (line in rawLines) {
            if (line.startsWith("[") && !LINE.matches(line)) continue
            val stamps = MULTI_STAMP.findAll(line).toList()
            if (stamps.isEmpty()) continue
            val after = line.substring(stamps.last().range.last + 1)
            val first = Regex("""\[(\d+),(\d+)]""").matchEntire(stamps.first().value) ?: continue
            val start = first.groupValues[1].toLongOrNull() ?: continue
            val dur = first.groupValues[2].toLongOrNull() ?: 0L
            val (parts, songText) = parseSyllables(after)
            if (songText.isEmpty() || songText.startsWith("[")) continue
            out.add(
                LyricLine(
                    timeMs = start,
                    text = songText,
                    endMs = if (dur > 0) start + dur else 0L,
                    parts = parts.map { it.copy(text = it.text) }
                )
            )
            for (extra in stamps.drop(1)) {
                val m = Regex("""\[(\d+),(\d+)]""").matchEntire(extra.value) ?: continue
                val s = m.groupValues[1].toLongOrNull() ?: continue
                val d = m.groupValues[2].toLongOrNull() ?: 0L
                out.add(
                    LyricLine(
                        timeMs = s,
                        text = songText,
                        endMs = if (d > 0) s + d else 0L,
                        parts = parts
                    )
                )
            }
        }
        return LrcParser.fillEnds(out.sortedBy { it.timeMs }, durationMs)
    }

    /**
     * Handles both word formats: NetEase yrc puts the tag before the word
     * `(start,dur)word`, QQ QRC puts it after `word(start,dur)`.
     */
    private fun parseSyllables(body: String): Pair<List<LyricPart>, String> {
        val matches = SYLLABLE.findAll(body).toList()
        val lineText = LyricText.clean(body.replace(SYLLABLE, ""))
        if (matches.isEmpty()) return emptyList<LyricPart>() to lineText
        val parts = mutableListOf<LyricPart>()
        if (matches.first().range.first == 0) {
            // NetEase yrc: (start,dur)word(start,dur)word
            var prevEnd = 0
            var current: LyricPart? = null
            for (m in matches) {
                if (m.range.first > prevEnd) {
                    val extra = LyricText.decodeEntities(body.substring(prevEnd, m.range.first))
                    current?.let { parts[parts.lastIndex] = it.copy(text = it.text + extra) }
                }
                val s = m.groupValues[1].toLongOrNull() ?: 0L
                val d = m.groupValues[2].toLongOrNull() ?: 0L
                val part = LyricPart(s, d, "")
                parts.add(part)
                current = part
                prevEnd = m.range.last + 1
            }
            if (prevEnd < body.length) {
                val extra = LyricText.decodeEntities(body.substring(prevEnd))
                current?.let { parts[parts.lastIndex] = it.copy(text = it.text + extra) }
            }
        } else {
            // QQ QRC: word(start,dur)word(start,dur)
            var prevEnd = 0
            for (m in matches) {
                val seg = LyricText.decodeEntities(body.substring(prevEnd, m.range.first))
                val s = m.groupValues[1].toLongOrNull() ?: 0L
                val d = m.groupValues[2].toLongOrNull() ?: 0L
                parts.add(LyricPart(s, d, seg))
                prevEnd = m.range.last + 1
            }
            if (prevEnd < body.length) {
                val extra = LyricText.decodeEntities(body.substring(prevEnd))
                if (parts.isNotEmpty()) {
                    parts[parts.lastIndex] = parts.last().copy(text = parts.last().text + extra)
                } else {
                    parts.add(LyricPart(0, 0, extra))
                }
            }
        }
        val cleanedParts = parts.map { it.copy(text = LyricText.cleanPart(it.text)) }
            .filter { it.text.isNotEmpty() }
        return cleanedParts to lineText
    }
}
