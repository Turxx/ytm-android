package com.ytmrs.android.lyrics

/**
 * Apple-style TTML parser (Better Lyrics / BiniLyrics / Unison). Reads timed
 * lines, word and syllable timing (parts), background vocals, language,
 * translations and transliterations.
 */
object TtmlParser {
    data class Result(
        val lines: List<LyricLine>,
        val language: String?,
        val wordSynced: Boolean
    )

    private val P_LINE = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG = Regex("""<[^>]+>""")
    private val SPAN_OPEN = Regex("""<span\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val SPAN_CLOSE = Regex("""</span\s*>""", RegexOption.IGNORE_CASE)
    private val ATTR_CACHE = HashMap<String, Regex>()

    private fun attr(tag: String, name: String): String? {
        val re = ATTR_CACHE.getOrPut(name) {
            Regex("""(?:^|\s)${Regex.escape(name)}\s*=\s*"([^"]*)"""")
        }
        return re.find(tag)?.groupValues?.get(1)?.let { LyricText.decodeEntities(it) }
    }

    private fun isBg(attrs: String): Boolean {
        val role = attr(attrs, "ttm:role") ?: attr(attrs, "role")
        return role == "x-bg"
    }

    /** `1.5s`, `2m`, `250ms`, `1h` or `h:m:s.fff` to milliseconds. */
    fun time(raw: String?): Long {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return 0L
        val unit = Regex("""^([0-9]*\.?[0-9]+)(ms|h|m|s)$""").matchEntire(t)
        if (unit != null) {
            val n = unit.groupValues[1].toDoubleOrNull() ?: 0.0
            val mul = when (unit.groupValues[2]) {
                "ms" -> 1.0
                "s" -> 1000.0
                "m" -> 60_000.0
                else -> 3_600_000.0
            }
            return (n * mul).toLong()
        }
        val parts = t.split(':').map { p ->
            p.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: 0.0
        }
        return when (parts.size) {
            1 -> (parts[0] * 1000.0).toLong()
            2 -> ((parts[0].toLong() * 60_000L) + (parts[1] * 1000.0).toLong())
            3 -> ((parts[0].toLong() * 3_600_000L) + (parts[1].toLong() * 60_000L) + (parts[2] * 1000.0).toLong())
            else -> 0L
        }
    }

    private data class OpenSpan(
        val partIndex: Int?,
        val bg: Boolean
    )

    /**
     * Reads the words of a `<p>` body: every text run with its timed `<span>`
     * becomes part of a part list, so syllable and word lyrics light up as
     * they are sung. Background vocals (`ttm:role="x-bg"`) are marked.
     */
    private fun parseParts(
        body: String,
        lineStart: Long,
        lineEnd: Long
    ): Triple<List<LyricPart>, String, Boolean> {
        val parts = mutableListOf<LyricPart>()
        val textBuf = StringBuilder()
        val stack = ArrayDeque<OpenSpan>()
        var sawTimedSpan = false
        var pos = 0
        val token = Regex("""<[^>]+>""")

        fun currentPart(): Int? {
            for (i in stack.indices.reversed()) {
                stack[i].partIndex?.let { return it }
            }
            return null
        }

        fun inBg(): Boolean = stack.any { it.bg }

        fun addText(raw: String) {
            if (raw.isEmpty()) return
            val decoded = LyricText.decodeEntities(raw)
            textBuf.append(decoded)
            val idx = currentPart()
            if (idx != null) {
                val p = parts[idx]
                parts[idx] = p.copy(text = p.text + decoded)
            } else {
                // Text outside a span (the space between two spans, or a line with
                // no timed spans). Keep it as a part, like ytm-rs, so words keep
                // their spaces when the line is split into karaoke tokens.
                val start = parts.lastOrNull()?.let { it.startMs + it.durMs } ?: lineStart
                parts.add(LyricPart(start, 0, decoded, bg = inBg()))
            }
        }

        while (pos < body.length) {
            val m = token.find(body, pos)
            if (m == null) {
                addText(body.substring(pos))
                break
            }
            if (m.range.first > pos) addText(body.substring(pos, m.range.first))
            val tag = m.value
            when {
                SPAN_OPEN.matches(tag) -> {
                    val attrs = SPAN_OPEN.matchEntire(tag)?.groupValues?.get(1).orEmpty()
                    val begin = attr(attrs, "begin")?.let { time(it) }
                    val end = attr(attrs, "end")?.let { time(it) }
                    val bg = isBg(attrs) || inBg()
                    if (begin != null) {
                        sawTimedSpan = true
                        val dur = if (end != null && end > begin) end - begin else 0L
                        val idx = parts.size
                        parts.add(LyricPart(begin, dur, "", bg = bg))
                        stack.addLast(OpenSpan(idx, bg))
                    } else {
                        stack.addLast(OpenSpan(null, bg))
                    }
                }
                SPAN_CLOSE.matches(tag) -> {
                    if (stack.isNotEmpty()) stack.removeLast()
                }
                tag.startsWith("<br", ignoreCase = true) -> addText(" ")
                else -> Unit // other tags are ignored
            }
            pos = m.range.last + 1
        }

        // Keep boundary spaces in part text so words join correctly; fix untimed parts below.
        // A line with no timed span has no word parts (ytm-rs clears them too).
        val cleaned = if (!sawTimedSpan) emptyList() else parts.map {
            it.copy(text = LyricText.cleanPart(it.text))
        }.filter { it.text.isNotEmpty() }
        val fixed = cleaned.mapIndexed { i, p ->
            if (p.durMs > 0) p
            else {
                val next = cleaned.subList(i + 1, cleaned.size).firstOrNull { !it.bg && it.startMs > p.startMs }
                val end = next?.startMs ?: lineEnd.takeIf { it > p.startMs }
                if (end != null) p.copy(durMs = end - p.startMs) else p
            }
        }
        val lineText = cleaned.joinToString("") { it.text }.replace(Regex("\\s+"), " ").trim()
            .ifEmpty { textBuf.toString().replace(Regex("\\s+"), " ").trim() }
        val wordTimed = sawTimedSpan
        return Triple(fixed, lineText, wordTimed)
    }

    fun parse(xml: String, durationMs: Long): Result {
        val text = xml.replace("\\\"", "\"").trim()
        if (text.isEmpty()) return Result(emptyList(), null, false)
        val ttMatch = Regex("""<tt\b([^>]*)>""", RegexOption.IGNORE_CASE).find(text)
        val language = ttMatch?.let { attr(it.groupValues[1], "xml:lang") ?: attr(it.groupValues[1], "lang") }

        val keys = HashMap<String, Int>()
        val rawLines = mutableListOf<RawLine>()
        var wordSynced = false

        val pMatches = P_LINE.findAll(text).toList()
        for ((pi, m) in pMatches.withIndex()) {
            val attrs = m.groupValues[1]
            val body = m.groupValues[2]
            val begin = attr(attrs, "begin") ?: continue
            val start = time(begin)
            val endAttr = attr(attrs, "end")?.let { time(it) } ?: 0L
            // Apple TTML may leave out `end`: run to the next line.
            val nextStart = pMatches.getOrNull(pi + 1)?.let { attr(it.groupValues[1], "begin")?.let { b -> time(b) } }
            val end = when {
                endAttr > start -> endAttr
                nextStart != null && nextStart > start -> nextStart
                durationMs > start -> durationMs
                else -> start
            }
            val key = attr(attrs, "lrc:key") ?: attr(attrs, "key") ?: attr(attrs, "xml:id")
            val (parts, lineText, timed) = parseParts(body, start, end)
            if (timed) wordSynced = true
            if (lineText.isEmpty()) continue
            if (key != null) keys[key] = rawLines.size
            rawLines.add(RawLine(start, end, lineText, parts))
        }
        if (rawLines.isEmpty()) return Result(emptyList(), language, false)

        val translations = HashMap<Int, Pair<String, String>>()
        val transliterations = HashMap<Int, String>()

        // <translation lang="en"> ... <text for="L1">...</text> ... </translation>
        val trBlock = Regex(
            """<(?:[A-Za-z0-9_.-]+:)?translation\b([^>]*)>(.*?)</(?:[A-Za-z0-9_.-]+:)?translation>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val forItem = Regex(
            """<([A-Za-z0-9_.-]+)\b([^>]*\bfor\s*=\s*"[^"]*"[^>]*)>(.*?)</\1>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        for (block in trBlock.findAll(text)) {
            val blockAttrs = block.groupValues[1]
            val blockBody = block.groupValues[2]
            val blockLang = attr(blockAttrs, "lang")
            val items = forItem.findAll(blockBody).toList()
            if (items.isNotEmpty()) {
                for (item in items) {
                    val key = attr(item.groupValues[2], "for") ?: continue
                    val idx = keys[key] ?: continue
                    val value = LyricText.clean(item.groupValues[3])
                    if (value.isEmpty()) continue
                    val lang = attr(item.groupValues[2], "lang") ?: blockLang ?: "und"
                    // Prefer English when several translations are shipped, else the first.
                    val existing = translations[idx]
                    if (existing == null || (!existing.first.startsWith("en", true) && lang.startsWith("en", true))) {
                        translations[idx] = lang to value
                    }
                }
            } else {
                val key = attr(blockAttrs, "for") ?: continue
                val idx = keys[key] ?: continue
                val value = LyricText.clean(blockBody)
                if (value.isNotEmpty() && idx !in translations) translations[idx] = (blockLang ?: "und") to value
            }
        }

        val tlBlock = Regex(
            """<(?:[A-Za-z0-9_.-]+:)?transliteration\b([^>]*)>(.*?)</(?:[A-Za-z0-9_.-]+:)?transliteration>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        for (block in tlBlock.findAll(text)) {
            val items = forItem.findAll(block.groupValues[2]).toList()
            if (items.isNotEmpty()) {
                for (item in items) {
                    val key = attr(item.groupValues[2], "for") ?: continue
                    val idx = keys[key] ?: continue
                    val value = LyricText.clean(item.groupValues[3])
                    if (value.isNotEmpty() && idx !in transliterations) transliterations[idx] = value
                }
            } else {
                val key = attr(block.groupValues[1], "for") ?: continue
                val idx = keys[key] ?: continue
                val value = LyricText.clean(block.groupValues[2])
                if (value.isNotEmpty() && idx !in transliterations) transliterations[idx] = value
            }
        }

        val lines = rawLines.mapIndexed { i, raw ->
            LyricLine(
                timeMs = raw.start,
                text = raw.text,
                translation = translations[i]?.second,
                romanization = transliterations[i],
                endMs = raw.end,
                parts = raw.parts
            )
        }.sortedBy { it.timeMs }

        return Result(LrcParser.fillEnds(lines, durationMs), language, wordSynced)
    }

    private data class RawLine(
        val start: Long,
        val end: Long,
        val text: String,
        val parts: List<LyricPart>
    )
}
