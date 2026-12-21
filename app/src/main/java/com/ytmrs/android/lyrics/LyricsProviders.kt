package com.ytmrs.android.lyrics

/** How finely a source's lyrics are timed. */
enum class SyncKind { SYLLABLE, WORD, LINE, UNSYNCED }

/**
 * Every lyrics source ytm-rs uses, in its default priority order
 * (Better Lyrics' PROVIDER_CONFIGS, with YouTube Music's plain lyrics last).
 */
enum class LyricsProvider(val key: String, val displayName: String, val sync: SyncKind) {
    BLYRICS_RICH("bLyrics-richsynced", "Better Lyrics", SyncKind.SYLLABLE),
    UNISON_RICH("unison-richsynced", "Unison", SyncKind.SYLLABLE),
    BINIMUM_RICH("binimum-richsynced", "BiniLyrics", SyncKind.SYLLABLE),
    UNISON_WORD("unison-wordsynced", "Unison", SyncKind.WORD),
    PORTATO_RICH("portato-richsynced", "QQ Music (Portato)", SyncKind.WORD),
    LRCRED_RICH("lrcred-richsynced", "lrc.red", SyncKind.SYLLABLE),
    NETEASE_WORD("netease-wordsynced", "NetEase Cloud Music", SyncKind.WORD),
    BLYRICS_SYNCED("bLyrics-synced", "Better Lyrics", SyncKind.LINE),
    UNISON_SYNCED("unison-synced", "Unison", SyncKind.LINE),
    BINIMUM_SYNCED("binimum-synced", "BiniLyrics", SyncKind.LINE),
    LRCLIB_SYNCED("lrclib-synced", "LRCLib", SyncKind.LINE),
    LRCRED_SYNCED("lrcred-synced", "lrc.red", SyncKind.LINE),
    LEGATO_SYNCED("legato-synced", "KuGou (Legato)", SyncKind.LINE),
    NETEASE_SYNCED("netease-synced", "NetEase Cloud Music", SyncKind.LINE),
    ORIGINAL_RETIMED("original-retimed", "Original (retimed)", SyncKind.LINE),
    UNISON_PLAIN("unison-plain", "Unison", SyncKind.UNSYNCED),
    LRCLIB_PLAIN("lrclib-plain", "LRCLib", SyncKind.UNSYNCED),
    LRCRED_PLAIN("lrcred-plain", "lrc.red", SyncKind.UNSYNCED),
    NETEASE_PLAIN("netease-plain", "NetEase Cloud Music", SyncKind.UNSYNCED),
    YOUTUBE_PLAIN("yt-lyrics", "YouTube Music", SyncKind.UNSYNCED);

    val priority: Int get() = ordinal

    /** Short word for the source list, like "Syllable" or "Line". */
    val syncLabel: String
        get() = when (sync) {
            SyncKind.SYLLABLE -> "Syllable"
            SyncKind.WORD -> "Word"
            SyncKind.LINE -> "Line"
            SyncKind.UNSYNCED -> "Plain"
        }

    companion object {
        fun byKey(key: String): LyricsProvider? = values().firstOrNull { it.key == key }
    }
}

/** A translation and romanization returned for one lyric line. */
data class LineExtras(
    val translation: String? = null,
    val romanization: String? = null
)
