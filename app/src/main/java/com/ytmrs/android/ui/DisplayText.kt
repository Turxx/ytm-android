package com.ytmrs.android.ui

private val FROM_SUFFIX = Regex("""\s*\(\s*from\s+"?([^")]+?)"?\s*\)\s*$""", RegexOption.IGNORE_CASE)

private val EDITION_SUFFIX = Regex("""\s+-\s+(Single|EP)\s*$""", RegexOption.IGNORE_CASE)

private val EP_WORD = Regex("""\bEP\b""", RegexOption.IGNORE_CASE)

/**
 * Clean a title for display only. A trailing "(From "X")" or "(From X)" is
 * removed only when [context] (album name, subtitle or page heading) names X.
 * A trailing " - Single" / " - EP" is removed only when [context] says the
 * same kind. Otherwise the title is returned unchanged.
 */
fun displayTitle(title: String, context: String?): String {
    var result = title
    val ctx = context.orEmpty()

    val from = FROM_SUFFIX.find(result)
    if (from != null) {
        val name = from.groupValues[1].trim()
        if (name.isNotEmpty() && ctx.contains(name, ignoreCase = true)) {
            result = result.substring(0, from.range.first)
        }
    }

    val edition = EDITION_SUFFIX.find(result)
    if (edition != null) {
        val kind = edition.groupValues[1]
        val sameKind = if (kind.equals("EP", ignoreCase = true)) {
            EP_WORD.containsMatchIn(ctx)
        } else {
            ctx.contains("single", ignoreCase = true)
        }
        if (sameKind) {
            result = result.substring(0, edition.range.first)
        }
    }
    return result.trimEnd()
}

/** Total time like "1h 23m" or "4m", or null when there is no usable time. */
fun formatTotalDurationOrNull(seconds: Long): String? {
    if (seconds <= 0L) return null
    val total = seconds
    val h = total / 3600
    val m = (total % 3600) / 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

/** Formatted count, or null when the count is missing or zero. */
fun formatStatOrNull(count: ULong?): String? {
    if (count == null || count == 0UL) return null
    return formatCount(count)
}

/**
 * Join non-blank parts with " · ". Drop a part that equals [title] (ignoring
 * case and quotes) or that repeats a part already kept.
 */
fun cleanSubtitle(parts: List<String?>, title: String? = null): String {
    fun normalize(value: String): String =
        value.trim().trim('"', '\'', '“', '”', '‘', '’').trim().lowercase()

    val titleNorm = title?.let(::normalize).orEmpty()
    val kept = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    for (raw in parts) {
        val part = raw?.trim().orEmpty()
        if (part.isEmpty()) continue
        val norm = normalize(part)
        if (norm.isNotEmpty() && norm == titleNorm) continue
        if (norm.isNotEmpty() && !seen.add(norm)) continue
        kept.add(part)
    }
    return kept.joinToString(" · ")
}
