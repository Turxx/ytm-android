package com.ytmrs.android

/**
 * Turns browser cookie data into the Cookie header the core needs.
 * Accepts a raw "name=value; ..." header or the text of a Netscape cookies.txt file.
 * Returns null when the data has no YouTube sign-in cookie. Never logs the value.
 */
object CookieImport {
    private val SIGN_IN_COOKIES = listOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID")

    fun toHeader(raw: String): String? {
        val text = raw.trim().trim('"', '\'')
        if (text.isEmpty()) return null
        val cookies = LinkedHashMap<String, String>()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val tabbed = lines.any { line -> line.count { it == '\t' } >= 6 }
        if (tabbed) {
            for (line in lines) {
                if (line.startsWith("#")) continue
                val parts = line.split('\t')
                if (parts.size < 7) continue
                val domain = parts[0].trim().trimStart('.').lowercase()
                if (domain != "youtube.com" && !domain.endsWith(".youtube.com")) continue
                val name = parts[5].trim()
                val value = parts.drop(6).joinToString("\t").trim()
                if (name.isNotEmpty()) cookies[name] = value
            }
        } else {
            val body = lines.joinToString("; ").replace(Regex("""(?i)(^|;\s*)cookie\s*:"""), ";")
            for (part in body.split(';')) {
                val item = part.trim()
                val eq = item.indexOf('=')
                if (eq <= 0) continue
                val name = item.substring(0, eq).trim()
                val value = item.substring(eq + 1).trim()
                if (name.isEmpty() || name.startsWith("$")) continue
                cookies[name] = value
            }
        }
        if (SIGN_IN_COOKIES.none { !cookies[it].orEmpty().isBlank() }) return null
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
