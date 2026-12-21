package com.ytmrs.android.lyrics

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

enum class LyricsStatus { IDLE, LOADING, READY, NOT_FOUND }

/** What sits behind the lyrics on the full-screen and lock screen views. */
enum class LyricsBackdrop(val id: String, val label: String) {
    DYNAMIC("dynamic", "Dynamic"),
    COVER("cover", "Album cover"),
    NOTHING("nothing", "Nothing");

    companion object {
        fun from(id: String?): LyricsBackdrop =
            values().firstOrNull { it.id == id } ?: DYNAMIC
    }
}

/**
 * Follows the app player, loads lyrics for the current song and keeps the
 * active lyric line for the lock screen and the home screen widget.
 * Holds the listener's lyrics settings: lock screen lyrics, translation,
 * translation language, timing offset, backgrounds and per-song source picks.
 */
object LyricsCoordinator {
    private const val PREFS = "ytm_prefs"
    private const val KEY_AUTO_LOCK = "auto_lock_lyrics"
    private const val KEY_TRANSLATE = "translate_lyrics"
    private const val KEY_TRANSLATE_LANG = "translate_lang"
    private const val KEY_OFFSET = "lyric_offset_ms"
    private const val KEY_BG_FULL = "lyrics_bg_full"
    private const val KEY_BG_LOCK = "lyrics_bg_lock"
    private const val KEY_PINS = "lyric_pins"
    private const val KEY_PREFERRED_SOURCE = "lyrics_preferred_source"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var fetcher: LyricsFetcher? = null
    private var attached = false
    private var fetchJob: Job? = null
    private var translateJob: Job? = null
    private var trackKey: String? = null
    private var trackId: String = ""
    /** Original sources from the fetcher/cache; display sources may add translations. */
    private var fetchedSources: List<LyricsSource> = emptyList()
    private var pins: MutableMap<String, String> = mutableMapOf()
    private var positionMs = 0L
    private var lastWidgetKey: String? = null
    private var shownLine = "♪ Play music to see lyrics here"
    private var shownTrack = ""

    private val _status = MutableStateFlow(LyricsStatus.IDLE)
    val status: StateFlow<LyricsStatus> = _status.asStateFlow()

    private val _lines = MutableStateFlow<List<LyricLine>>(emptyList())
    val lines: StateFlow<List<LyricLine>> = _lines.asStateFlow()

    private val _plain = MutableStateFlow<String?>(null)
    val plain: StateFlow<String?> = _plain.asStateFlow()

    private val _activeIndex = MutableStateFlow(-1)
    val activeIndex: StateFlow<Int> = _activeIndex.asStateFlow()

    private val _sources = MutableStateFlow<List<LyricsSource>>(emptyList())
    val sources: StateFlow<List<LyricsSource>> = _sources.asStateFlow()

    private val _selectedSource = MutableStateFlow(0)
    val selectedSource: StateFlow<Int> = _selectedSource.asStateFlow()

    private val _translating = MutableStateFlow(false)
    val translating: StateFlow<Boolean> = _translating.asStateFlow()

    private val _autoLock = MutableStateFlow(false)
    val autoLock: StateFlow<Boolean> = _autoLock.asStateFlow()

    private val _translateEnabled = MutableStateFlow(true)
    val translateEnabled: StateFlow<Boolean> = _translateEnabled.asStateFlow()

    private val _translateLanguage = MutableStateFlow("en")
    val translateLanguage: StateFlow<String> = _translateLanguage.asStateFlow()

    private val _offsetMs = MutableStateFlow(0)
    val offsetMs: StateFlow<Int> = _offsetMs.asStateFlow()

    private val _preferredSource = MutableStateFlow<String?>(null)
    val preferredSource: StateFlow<String?> = _preferredSource.asStateFlow()

    private val _fullBackground = MutableStateFlow(LyricsBackdrop.DYNAMIC)
    val fullBackground: StateFlow<LyricsBackdrop> = _fullBackground.asStateFlow()

    private val _lockBackground = MutableStateFlow(LyricsBackdrop.DYNAMIC)
    val lockBackground: StateFlow<LyricsBackdrop> = _lockBackground.asStateFlow()

    fun attach(context: Context, playback: PlaybackManager) {
        val app = context.applicationContext
        appContext = app
        if (fetcher == null) fetcher = LyricsFetcher(app)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _autoLock.value = prefs.getBoolean(KEY_AUTO_LOCK, false)
        _translateEnabled.value = prefs.getBoolean(KEY_TRANSLATE, true)
        _translateLanguage.value = prefs.getString(KEY_TRANSLATE_LANG, null)
            ?.takeIf { it.isNotBlank() }
            ?: defaultTranslateLanguage()
        _offsetMs.value = prefs.getInt(KEY_OFFSET, 0).coerceIn(-3000, 3000)
        _fullBackground.value = LyricsBackdrop.from(prefs.getString(KEY_BG_FULL, null))
        _lockBackground.value = LyricsBackdrop.from(prefs.getString(KEY_BG_LOCK, null))
        loadPins(prefs.getString(KEY_PINS, null))
        _preferredSource.value = prefs.getString(KEY_PREFERRED_SOURCE, null)
            ?.takeIf { it.isNotBlank() }
        if (attached) return
        attached = true
        scope.launch {
            snapshotFlow { playback.state }.collect { onState(it) }
        }
    }

    private fun defaultTranslateLanguage(): String {
        val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
        return if (lang in TRANSLATION_LANGUAGES.map { it.first }) lang else "en"
    }

    fun setAutoLock(context: Context, enabled: Boolean) {
        _autoLock.value = enabled
        prefs(context).edit().putBoolean(KEY_AUTO_LOCK, enabled).apply()
    }

    fun setTranslateEnabled(context: Context, enabled: Boolean) {
        _translateEnabled.value = enabled
        prefs(context).edit().putBoolean(KEY_TRANSLATE, enabled).apply()
        if (fetchedSources.isNotEmpty()) publishSource()
    }

    fun setTranslateLanguage(context: Context, code: String) {
        if (code.isBlank()) return
        _translateLanguage.value = code
        prefs(context).edit().putString(KEY_TRANSLATE_LANG, code).apply()
        if (fetchedSources.isNotEmpty()) publishSource()
    }

    /** Positive values show lyrics later; the value is in milliseconds. */
    fun setOffsetMs(context: Context, ms: Int) {
        val v = ms.coerceIn(-3000, 3000)
        _offsetMs.value = v
        prefs(context).edit().putInt(KEY_OFFSET, v).apply()
    }

    fun setFullBackground(context: Context, backdrop: LyricsBackdrop) {
        _fullBackground.value = backdrop
        prefs(context).edit().putString(KEY_BG_FULL, backdrop.id).apply()
    }

    fun setLockBackground(context: Context, backdrop: LyricsBackdrop) {
        _lockBackground.value = backdrop
        prefs(context).edit().putString(KEY_BG_LOCK, backdrop.id).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True when the current song has lyrics to show. */
    fun hasLyricsNow(): Boolean =
        _status.value == LyricsStatus.READY &&
            (_lines.value.isNotEmpty() || !_plain.value.isNullOrBlank())

    fun widgetLine(): String = shownLine

    fun widgetTrack(): String = shownTrack

    /** Saves the preferred source for future songs and selects it for the current song if found. */
    fun setPreferredSource(context: Context, key: String) {
        if (key.isBlank()) return
        _preferredSource.value = key
        prefs(context).edit().putString(KEY_PREFERRED_SOURCE, key).apply()
        val index = fetchedSources.indexOfFirst { it.id == key }
        if (index >= 0) selectSource(index)
    }

    /** Switches the source for this song; the choice is remembered per song, as in ytm-rs. */
    fun selectSource(index: Int) {
        val list = fetchedSources
        if (index !in list.indices || index == _selectedSource.value) return
        _selectedSource.value = index
        if (trackId.isNotBlank()) {
            pins[trackId] = list[index].id
            savePins()
        }
        publishSource()
    }

    private fun loadPins(raw: String?) {
        pins = mutableMapOf()
        if (raw.isNullOrBlank()) return
        try {
            val obj = JSONObject(raw)
            for (key in obj.keys()) {
                val value = obj.optString(key, "")
                if (key.isNotBlank() && value.isNotBlank()) pins[key] = value
            }
        } catch (_: Exception) {
            pins = mutableMapOf()
        }
    }

    private fun savePins() {
        val ctx = appContext ?: return
        val obj = JSONObject()
        for ((k, v) in pins) obj.put(k, v)
        prefs(ctx).edit().putString(KEY_PINS, obj.toString()).apply()
    }

    private fun onState(state: PlaybackState) {
        val track = state.current
        if (track == null) {
            if (trackKey != null) {
                trackKey = null
                trackId = ""
                fetchJob?.cancel()
                translateJob?.cancel()
                fetchedSources = emptyList()
                _status.value = LyricsStatus.IDLE
                _lines.value = emptyList()
                _plain.value = null
                _sources.value = emptyList()
                _selectedSource.value = 0
                _translating.value = false
                _activeIndex.value = -1
            }
            updateWidget("♪ Play music to see lyrics here", "")
            return
        }
        val artist = track.artists.joinToString(", ") { it.name }
        val album = track.album?.name
        if (state.durationMs > 0) positionMs = positionMs.coerceAtMost(state.durationMs)
        if (track.id != trackKey) {
            trackKey = track.id
            trackId = track.id
            fetchedSources = emptyList()
            _lines.value = emptyList()
            _plain.value = null
            _sources.value = emptyList()
            _selectedSource.value = 0
            _translating.value = false
            _activeIndex.value = -1
            _status.value = LyricsStatus.LOADING
            updateWidget("♪ Searching lyrics…", track.title)
            loadLyrics(track.id, track.title, artist, album, state.durationMs)
        }
        positionMs = state.positionMs
        if (fetchedSources.isNotEmpty()) {
            applyActive(track.title)
        } else {
            val line = when (_status.value) {
                LyricsStatus.NOT_FOUND -> "♪ No lyrics found"
                LyricsStatus.LOADING -> "♪ Searching lyrics…"
                else -> "♪"
            }
            updateWidget(line, track.title)
        }
    }

    private fun loadLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ) {
        fetchJob?.cancel()
        translateJob?.cancel()
        val loader = fetcher ?: return
        fetchJob = scope.launch {
            val saved = appContext?.let {
                com.ytmrs.android.downloads.DownloadManager.savedSource(it, id)
            }
            if (saved != null && !saved.isEmpty) {
                if (trackKey != id) return@launch
                _status.value = LyricsStatus.READY
                fetchedSources = listOf(saved)
                _sources.value = fetchedSources
                _selectedSource.value = 0
                publishSource()
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching { loader.get(id, artist, title, durationMs, album) }.getOrNull()
            }
            if (trackKey != id) return@launch
            if (result == null || result.isEmpty) {
                _status.value = LyricsStatus.NOT_FOUND
                _lines.value = emptyList()
                _plain.value = null
                _sources.value = emptyList()
                updateWidget("♪ No lyrics found", title)
            } else {
                _status.value = LyricsStatus.READY
                fetchedSources = result.sources
                _sources.value = result.sources
                val pinnedKey = pins[id]
                val pinnedIndex = fetchedSources.indexOfFirst { it.id == pinnedKey }
                val preferredKey = _preferredSource.value
                val preferredIndex = fetchedSources.indexOfFirst { it.id == preferredKey }
                _selectedSource.value = when {
                    pinnedIndex >= 0 -> pinnedIndex
                    preferredIndex >= 0 -> preferredIndex
                    else -> 0
                }
                publishSource()
            }
        }
    }

    /** Finds lyrics for any song now, for saving with a download. */
    suspend fun fetchSourceFor(
        videoId: String,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): LyricsSource? {
        val loader = fetcher ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { loader.get(videoId, artist, title, durationMs, album)?.source }.getOrNull()
        }
    }

    private fun publishSource() {
        translateJob?.cancel()
        val sources = fetchedSources
        val index = _selectedSource.value.coerceIn(0, (sources.size - 1).coerceAtLeast(0))
        val source = sources.getOrNull(index) ?: run {
            _translating.value = false
            return
        }
        _lines.value = source.synced
        _plain.value = source.plain
        _activeIndex.value = if (source.hasSynced) {
            LrcParser.findActiveLineIndex(source.synced, positionMs)
        } else -1
        applyActive(shownTrack)
        startTranslation(source)
    }

    /** True when a line's script is not Latin-based and can use a romanization. */
    private fun needsRomanization(text: String): Boolean =
        text.any { it.code >= 0x0370 }

    /**
     * Fetches machine translation and romanization for the selected source when
     * it has none. Shipped translations always stay; machine ones are rebuilt
     * when the language changes.
     */
    private fun startTranslation(source: LyricsSource) {
        translateJob?.cancel()
        if (!source.hasSynced) {
            _translating.value = false
            return
        }
        val missingTranslation = !source.hasTranslation
        val missingRoman = source.synced.any { it.isSung && it.romanization == null && needsRomanization(it.text) }
        if (!_translateEnabled.value || (!missingTranslation && !missingRoman)) {
            _translating.value = false
            return
        }
        val loader = fetcher ?: return
        if (appContext == null) return
        val target = _translateLanguage.value
        val id = trackId
        val index = _selectedSource.value
        val base = source
        _translating.value = true
        translateJob = scope.launch {
            val extras = withContext(Dispatchers.IO) {
                runCatching {
                    loader.translateLines(id, base.id, target, base.synced.map { it.text }, base.language)
                }.getOrNull()
            }
            if (trackKey != id || _selectedSource.value != index) {
                _translating.value = false
                return@launch
            }
            if (!extras.isNullOrEmpty()) {
                val merged = base.synced.mapIndexed { i, line ->
                    val extra = extras.getOrNull(i)
                    if (extra == null) line
                    else {
                        val tr = if (line.translation == null && !extra.translation.isNullOrBlank() &&
                            !extra.translation.equals(line.text, ignoreCase = true)
                        ) extra.translation else line.translation
                        val ro = if (line.romanization == null && !extra.romanization.isNullOrBlank() &&
                            !extra.romanization.equals(line.text, ignoreCase = true)
                        ) extra.romanization else line.romanization
                        line.copy(translation = tr, romanization = ro)
                    }
                }
                if (merged != base.synced) {
                    _lines.value = merged
                    _sources.value = _sources.value.mapIndexed { i, s ->
                        if (i == index) s.copy(synced = merged) else s
                    }
                    applyActive(shownTrack)
                }
            }
            _translating.value = false
        }
    }

    private fun applyActive(title: String) {
        val lines = _lines.value
        val hasSynced = lines.isNotEmpty()
        val idx = if (hasSynced) LrcParser.findActiveLineIndex(lines, positionMs) else -1
        if (_activeIndex.value != idx) _activeIndex.value = idx
        val plainText = _plain.value
        val line = when {
            hasSynced -> lines.getOrNull(idx)?.text
                ?: lines.firstOrNull()?.text ?: "♪"
            !plainText.isNullOrBlank() -> plainText.lineSequence()
                .firstOrNull { it.isNotBlank() }?.trim() ?: "♪"
            else -> "♪"
        }
        updateWidget(line, title.takeIf { it.isNotBlank() } ?: shownTrack)
    }

    private fun updateWidget(line: String, title: String) {
        val ctx = appContext ?: return
        val key = "$line|$title"
        if (key != lastWidgetKey) {
            lastWidgetKey = key
            shownLine = line.ifBlank { "♪" }
            shownTrack = title
        }
        LyricsWidget.updateAll(ctx, shownLine, shownTrack)
        com.ytmrs.android.playback.NowPlayingWidget.updateAll(ctx)
    }

    /** Language choices for translation, with codes Google and Unison accept. */
    val TRANSLATION_LANGUAGES: List<Pair<String, String>> = listOf(
        "en" to "English",
        "hi" to "हिन्दी",
        "ta" to "தமிழ்",
        "te" to "తెలుగు",
        "ml" to "മലയാളം",
        "kn" to "ಕನ್ನಡ",
        "bn" to "বাংলা",
        "mr" to "मराठी",
        "gu" to "ગુજરાતી",
        "pa" to "ਪੰਜਾਬੀ",
        "ur" to "اردو",
        "es" to "Español",
        "fr" to "Français",
        "de" to "Deutsch",
        "pt" to "Português",
        "ru" to "Русский",
        "ja" to "日本語",
        "ko" to "한국어",
        "zh-CN" to "中文"
    )
}
