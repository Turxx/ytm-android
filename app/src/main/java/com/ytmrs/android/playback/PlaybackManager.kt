package com.ytmrs.android.playback

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.ytmrs.android.CoreClient
import com.ytmrs.android.RecentStore
import com.ytmrs.android.PandaSignals
import com.ytmrs.android.downloads.DownloadManager
import java.io.File
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.jellyfin.JellyfinStore
import com.ytmrs.android.local.HistoryStore
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.core.StreamInfo
import com.ytmrs.core.Track
import com.ytmrs.core.VideoHls
import com.ytmrs.core.VideoStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatMode { OFF, ALL, ONE }

/** Counts user or headset/notification skips, so the UI can play the skip animation. */
data class SkipSignal(val next: Int = 0, val prev: Int = 0)

/** What the player UI shows. Updated on the main thread only. */
data class PlaybackState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    /** Resolving the stream URL for the current song. */
    val loading: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Float = 1f,
    val error: String? = null,
    /** Autoplay adds similar songs near the end of the queue. */
    val autoplay: Boolean = true,
    /** First queue index added by autoplay, or -1. */
    val autoplayIndex: Int = -1,
    /** Video mode is on for remote songs. */
    val videoMode: Boolean = false,
    /** Video picture height when the video is showing; 0 when only audio plays. */
    val videoHeight: Int = 0,
    /** Video picture width when known; 0 when unknown. */
    val videoWidth: Int = 0,
    /** Largest video height the current video offers; 0 when none. */
    val videoMaxHeight: Int = 0,
    /** Buffered position in ms. */
    val bufferedMs: Long = 0,
    /** Where the queue started, for "Playing from ...". */
    val source: String = "Your queue",
    /** Real audio format from the current stream, for the output sheet. */
    val audioInfo: String = "",
    /** Short codec and bitrate badge shown on Now Playing. */
    val audioBadge: String = "",
    /** Connected headphones or headset, if any. */
    val headphones: HeadphoneInfo = HeadphoneInfo(),
    /** Skip counters for the next/previous animation. */
    val skipSignal: SkipSignal = SkipSignal()
) {
    val current: Track? get() = queue.getOrNull(index)
}

/**
 * Owns the ExoPlayer instance, the play queue, shuffle and repeat for the app.
 * The same instance is used by [PlaybackService] for the media session.
 */
@OptIn(UnstableApi::class)
private const val MAX_RETRIES = 2
private const val DIRECT_COOLDOWN_MS = 10 * 60_000L
private const val PRELOAD_COUNT = 2

class PlaybackManager private constructor(app: Context) {
    private val context = app.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val trackSelector = DefaultTrackSelector(context)

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(
            DefaultRenderersFactory(context).setEnableAudioFloatOutput(true)
        )
        .setTrackSelector(trackSelector)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        // Start fast and keep a large read-ahead buffer so songs do not stall.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, 60_000, 1_000, 2_000)
                .build()
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            // Keep music playing when a game or a video (reels) takes audio focus.
            false
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    var state by mutableStateOf(PlaybackState())
        private set

    /** The order the list was played in, before shuffle. */
    private var baseQueue: List<Track> = emptyList()
    /** The current play order (shuffled when shuffle is on). */
    private var playQueue: List<Track> = emptyList()
    private var index = -1
    private var shuffle = false
    private var repeat = RepeatMode.OFF

    private var generation = 0
    private var resolveJob: Job? = null
    private var tickerJob: Job? = null
    /** HLS was already tried for the current song. */
    private var hlsTried = false
    /** The HLS video was already tried for the current song. */
    private var videoHlsTried = false
    /** Resume state for the track restored after a process restart. */
    private var resumeMs = 0L
    private var resumeTrackId: String? = null
    private var lastPersistAt = 0L
    /** Autoplay runs near the end of the queue. */
    private var autoplay = true
    private var autoStartIndex = -1
    private var autoplayJob: Job? = null
    private var currentPlayId = -1L
    /** A Listen Together seek/pause to apply when the remote song is ready. */
    private var remoteSeekMs: Long? = null
    private var remotePause: Boolean? = null
    /** Video mode: play the picture of remote songs. */
    private var videoMode = false
    private var videoHeight = 0
    private var videoWidth = 0
    private var videoMaxHeight = 0
    /** Stream URLs resolved early for the next song. */
    private var prefetchJob: Job? = null
    private val streamCache = HashMap<String, CachedStream>()
    private val videoHlsCache = HashMap<String, CachedVideoHls>()
    /** True when the current song plays from an HLS playlist. */
    private var currentHls = false
    /** Time of the last panda song-end signal, to avoid double waves. */
    private var lastPandaEndAt = 0L
    /** Label for "Playing from ...". */
    private var queueSource = "Your queue"
    /** Human readable audio format of the current stream. */
    private var audioLabel = ""
    /** Compact codec and bitrate label shown on Now Playing. */
    private var audioBadgeLabel = ""
    /** Metadata from the currently playing stream, download or ExoPlayer track. */
    private var currentStream: StreamInfo? = null
    private var currentStreamFromCache = false
    private var currentDownloadMeta: Pair<String, Int>? = null
    private var currentFormat: Format? = null
    /** Temporary HLS preference in Auto mode after a direct stream fails with HTTP 403/410. */
    private var directBlockedUntilMs = 0L
    private var directBlockedNetwork: String? = null
    /** Current headphone state and its output change watcher. */
    private var headphones = HeadphoneInfo()
    /** True when the headphone optimisation is active (connected and switched on). */
    private var headphoneBoostApplied = false
    private var headphoneListener: AutoCloseable? = null

    private fun emitPandaSongEnded(queueEnded: Boolean) {
        val now = System.currentTimeMillis()
        if (!queueEnded && now - lastPandaEndAt < 1200L) return
        lastPandaEndAt = now
        PandaSignals.songEnded(queueEnded)
    }

    /** Switch stream at once on 403/404; retry a network blip a couple of times. */
    private val quickErrors = object : LoadErrorHandlingPolicy {
        override fun getRetryDelayMsFor(
            loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
        ): Long {
            val code = AudioStreamSupport.httpResponseCode(loadErrorInfo.exception)
            if (code == 403 || code == 404 || code == 410) return C.TIME_UNSET
            if (loadErrorInfo.errorCount >= MAX_RETRIES) return C.TIME_UNSET
            return 250L * loadErrorInfo.errorCount
        }

        override fun getMinimumLoadableRetryCount(dataType: Int): Int = MAX_RETRIES

        override fun getFallbackSelectionFor(
            fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
            loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
        ): LoadErrorHandlingPolicy.FallbackSelection? = null
    }

    init {
        SongCache.init(context)
        autoplay = AutoplayPrefs.enabled(context)
        state = state.copy(autoplay = autoplay)
        LyricsCoordinator.attach(context, this)
        JamManager.attach(context, this)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                publish()
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    advance(auto = true)
                } else {
                    publish()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    emitPandaSongEnded(queueEnded = false)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                var fmt: Format? = null
                for (group in tracks.groups) {
                    if (group.type != C.TRACK_TYPE_AUDIO) continue
                    for (i in 0 until group.length) {
                        if (group.isTrackSelected(i)) {
                            fmt = group.getTrackFormat(i)
                            break
                        }
                    }
                    if (fmt != null) break
                }
                currentFormat = fmt
                refreshAudioLabels()
                publish()
            }

            override fun onPlayerError(error: PlaybackException) {
                onError(error)
            }
        })
        restoreSaved()
        headphoneListener = HeadphoneMonitor.listen(context) { info ->
            onHeadphonesChanged(info)
        }
    }

    /**
     * Watches headphone connection changes. With headphone boost on, the
     * player forces the highest bitrate track and, in Auto quality, moves an
     * HLS stream back to the best direct stream unless the network blocked it.
     */
    private fun onHeadphonesChanged(info: HeadphoneInfo) {
        val quality = AudioPrefs.get(context)
        val active = info.connected && AudioPrefs.headphoneBoost(context)
        val wasActive = headphoneBoostApplied
        val wasConnected = headphones.connected
        headphones = info
        headphoneBoostApplied = active
        state = state.copy(headphones = info)
        applyHeadphoneParameters(active)
        if (active && !wasActive) {
            val mode = if (quality == AudioQuality.DATA_SAVER) "low bitrate (Data saver)" else "highest bitrate"
            if (wasConnected) {
                android.util.Log.d("YtmAudio", "headphone optimisation on ($mode)")
            } else {
                android.util.Log.d("YtmAudio", "headphones connected: ${info.label()} ($mode)")
            }
            val wantsDirect = (quality == AudioQuality.AUTO || quality == AudioQuality.HIGHEST) &&
                !preferHlsInAuto()
            val canReload = wantsDirect && currentHls && playQueue.getOrNull(index) != null
            if (canReload) reapplyAudioQuality()
        } else if (!active && wasActive) {
            if (info.connected) {
                android.util.Log.d("YtmAudio", "headphone optimisation off")
            } else {
                android.util.Log.d("YtmAudio", "headphones disconnected: back to normal output")
            }
        }
        publish()
    }

    /** Re-reads the headphone preference after the user changes it in Settings. */
    fun refreshHeadphoneAudio() {
        onHeadphonesChanged(HeadphoneMonitor.current(context))
    }

    /** Force the highest bitrate track while headphones play (lowest in Data saver). */
    private fun applyHeadphoneParameters(active: Boolean) {
        val quality = AudioPrefs.get(context)
        val forceHigh = active && quality != AudioQuality.DATA_SAVER
        val forceLow = quality == AudioQuality.DATA_SAVER
        runCatching {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .setForceHighestSupportedBitrate(forceHigh)
                    .setForceLowestBitrate(forceLow)
            )
        }
    }

    /** Reload the last queue and playhead after a process restart. */
    private fun restoreSaved() {
        val saved = PlaybackStore.load(context) ?: return
        baseQueue = saved.queue
        playQueue = saved.queue
        index = saved.index
        shuffle = saved.shuffle
        repeat = runCatching { RepeatMode.valueOf(saved.repeat) }.getOrDefault(RepeatMode.OFF)
        val track = playQueue.getOrNull(index) ?: return
        resumeMs = saved.positionMs
        resumeTrackId = track.id
        val duration = (track.duration?.toLong() ?: 0L) * 1000
        state = state.copy(
            queue = playQueue,
            index = index,
            shuffle = shuffle,
            repeat = repeat,
            positionMs = saved.positionMs,
            durationMs = duration
        )
    }

    /** Play [tracks] from [startIndex], replacing the queue. */
    fun play(tracks: List<Track>, startIndex: Int, source: String = "") {
        if (tracks.isEmpty()) return
        queueSource = source.ifBlank { "Your queue" }
        val start = startIndex.coerceIn(0, tracks.lastIndex)
        autoplayJob?.cancel()
        autoStartIndex = -1
        baseQueue = tracks
        if (shuffle) {
            val current = tracks[start]
            val rest = tracks.toMutableList().also { it.removeAt(start) }.shuffled()
            playQueue = listOf(current) + rest
            index = 0
        } else {
            playQueue = tracks
            index = start
        }
        startService()
        resolveAndPlay()
    }

    fun setVolume(value: Float) {
        val v = value.coerceIn(0f, 1f)
        player.volume = v
        state = state.copy(volume = v)
    }

    fun togglePlayPause() {
        if (JamManager.onGuestCommand("toggle")) return
        if (playQueue.getOrNull(index) == null) return
        when (player.playbackState) {
            Player.STATE_IDLE -> resolveAndPlay()
            Player.STATE_ENDED -> {
                player.seekTo(0)
                player.play()
                publish()
            }
            else -> {
                if (player.isPlaying) player.pause() else player.play()
                publish()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        if (JamManager.onGuestCommand("seek", pos = positionMs)) return
        if (player.mediaItemCount == 0) return
        val max = state.durationMs
        val target = if (max > 0) positionMs.coerceIn(0, max) else positionMs.coerceAtLeast(0)
        player.seekTo(target)
        state = state.copy(positionMs = target)
    }

    fun skipNext() {
        if (JamManager.onGuestCommand("skip")) return
        markSkipped()
        val sig = state.skipSignal
        state = state.copy(skipSignal = sig.copy(next = sig.next + 1))
        advance(auto = false)
    }

    fun skipPrevious() {
        if (JamManager.onGuestCommand("prev")) return
        if (playQueue.isEmpty()) return
        val sig = state.skipSignal
        state = state.copy(skipSignal = sig.copy(prev = sig.prev + 1))
        if (player.currentPosition > 3_000) {
            seekTo(0)
            return
        }
        val prev = index - 1
        if (prev >= 0) markSkipped()
        when {
            prev >= 0 -> {
                index = prev
                resolveAndPlay()
            }
            repeat == RepeatMode.ALL -> {
                index = playQueue.lastIndex
                resolveAndPlay()
            }
            else -> seekTo(0)
        }
    }

    /** Turn autoplay (infinity badge) on or off. */
    fun toggleAutoplay() {
        autoplay = !autoplay
        AutoplayPrefs.setEnabled(context, autoplay)
        state = state.copy(autoplay = autoplay)
        if (autoplay) {
            val track = playQueue.getOrNull(index)
            if (track != null) maybeAutoplay(track)
        }
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        val current = playQueue.getOrNull(index)
        if (shuffle) {
            if (current != null) {
                val rest = playQueue.toMutableList().also { it.removeAt(index) }.shuffled()
                playQueue = listOf(current) + rest
                index = 0
            }
        } else if (current != null) {
            playQueue = baseQueue
            val at = playQueue.indexOfFirst { it.id == current.id }
            index = if (at >= 0) at else 0
        }
        publish()
    }

    fun cycleRepeat() {
        repeat = when (repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        state = state.copy(repeat = repeat)
    }

    /** Play the queue entry at [i]. */
    fun jumpTo(i: Int) {
        if (JamManager.onGuestCommand("jump", index = i)) return
        if (i !in playQueue.indices) return
        if (i != index) markSkipped()
        index = i
        resolveAndPlay()
    }

    /** Drop the queue entry at [i]. */
    fun removeAt(i: Int) {
        if (i !in playQueue.indices) return
        val track = playQueue[i]
        val removingCurrent = i == index
        playQueue = playQueue.toMutableList().also { it.removeAt(i) }
        if (autoStartIndex >= 0) {
            autoStartIndex = if (i < autoStartIndex) autoStartIndex - 1 else if (i == autoStartIndex) -1 else autoStartIndex
            if (autoStartIndex >= playQueue.size) autoStartIndex = -1
        }
        val base = baseQueue.toMutableList()
        val atBase = base.indexOfFirst { it.id == track.id }
        if (atBase >= 0) base.removeAt(atBase)
        baseQueue = base
        if (playQueue.isEmpty()) {
            clearQueue()
            return
        }
        when {
            i < index -> {
                index -= 1
                publish()
            }
            removingCurrent -> {
                if (i < playQueue.size) {
                    // The next song moved into this slot: keep playing it.
                    index = i
                    resolveAndPlay()
                } else {
                    index = playQueue.lastIndex
                    generation++
                    resolveJob?.cancel()
                    player.stop()
                    state = state.copy(
                        queue = playQueue,
                        index = index,
                        playing = false,
                        buffering = false,
                        loading = false,
                        positionMs = 0
                    )
                }
            }
            else -> publish()
        }
    }

    /** Reorder the queue with drag and drop, keeping the current song playing. */
    fun moveQueueItem(from: Int, to: Int) {
        if (from !in playQueue.indices || to !in playQueue.indices || from == to) return
        val current = playQueue.getOrNull(index)
        val moved = playQueue[from]
        val list = playQueue.toMutableList()
        list.removeAt(from)
        list.add(to, moved)
        playQueue = list
        val base = baseQueue.toMutableList()
        val atBase = base.indexOfFirst { it.id == moved.id }
        if (atBase >= 0) {
            base.removeAt(atBase)
            base.add(to.coerceIn(0, base.size), moved)
            baseQueue = base
        }
        val currentIndex = playQueue.indexOfFirst { it.id == current?.id }
        if (currentIndex >= 0) index = currentIndex
        if (autoStartIndex >= 0) {
            autoStartIndex = playQueue.indexOfFirst { it.id == baseQueue.getOrNull(autoStartIndex)?.id }
        }
        state = state.copy(queue = playQueue, index = index)
        persist()
    }

    fun clearQueue() {
        generation++
        resolveJob?.cancel()
        autoplayJob?.cancel()
        prefetchJob?.cancel()
        streamCache.clear()
        videoHlsCache.clear()
        autoStartIndex = -1
        tickerJob?.cancel()
        player.stop()
        player.clearMediaItems()
        PlaybackStore.clear(context)
        baseQueue = emptyList()
        playQueue = emptyList()
        index = -1
        state = state.copy(
            queue = emptyList(),
            index = -1,
            playing = false,
            buffering = false,
            loading = false,
            positionMs = 0,
            durationMs = 0,
            error = null,
            autoplayIndex = -1
        )
        try {
            context.stopService(Intent(context, PlaybackService::class.java))
        } catch (_: Exception) {
            // The service was not running.
        }
    }

    fun consumeError() {
        if (state.error != null) state = state.copy(error = null)
    }

    /** Add a song to the end of the queue, or right after the current song. */
    fun addToQueue(track: Track, next: Boolean) {
        val at = if (next) {
            (index + 1).coerceIn(0, playQueue.size)
        } else {
            playQueue.size
        }
        playQueue = playQueue.toMutableList().also { it.add(at, track) }
        baseQueue = baseQueue + track
        val wasEmpty = index < 0
        if (wasEmpty) {
            index = 0
            publish()
            resolveAndPlay()
        } else {
            state = state.copy(queue = playQueue, index = index)
            publish()
        }
    }

    /** Play [track] right after the current song, without marking the current song skipped. */
    fun playNow(track: Track) {
        if (playQueue.isEmpty()) {
            play(listOf(track), 0)
            return
        }
        autoplayJob?.cancel()
        val at = (index + 1).coerceIn(0, playQueue.size)
        playQueue = playQueue.toMutableList().also { it.add(at, track) }
        baseQueue = baseQueue + track
        index = at
        startService()
        resolveAndPlay()
    }

    /** Listen Together guest: follow the host's queue and playhead. */
    fun playRemote(tracks: List<Track>, startIndex: Int, positionMs: Long, playing: Boolean) {
        if (tracks.isEmpty()) return
        autoplayJob?.cancel()
        autoStartIndex = -1
        queueSource = "Listen Together"
        baseQueue = tracks
        playQueue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        remoteSeekMs = positionMs.coerceAtLeast(0)
        remotePause = !playing
        startService()
        resolveAndPlay()
    }

    /** Listen Together guest: move to the host's playhead or play/pause state. */
    fun applyRemotePosition(positionMs: Long, playing: Boolean) {
        if (player.mediaItemCount == 0) return
        val target = positionMs.coerceAtLeast(0)
        if (kotlin.math.abs(player.currentPosition - target) > 800) {
            player.seekTo(target)
        }
        if (playing && !player.isPlaying) {
            player.play()
        } else if (!playing && player.isPlaying) {
            player.pause()
        }
        publish()
    }

    /** The player shown to the media session: notification next/prev use the queue. */
    fun sessionPlayer(): Player = object : ForwardingPlayer(player) {
        override fun seekToNextMediaItem() = skipNext()
        override fun seekToNext() = skipNext()
        override fun seekToPreviousMediaItem() = skipPrevious()
        override fun seekToPrevious() = skipPrevious()

        // The lock screen and the notification read the song length from here.
        override fun getMediaMetadata(): MediaMetadata {
            val meta = super.getMediaMetadata()
            val d = duration
            return if (d != C.TIME_UNSET && d > 0L && meta.durationMs != d) {
                meta.buildUpon().setDurationMs(d).build()
            } else {
                meta
            }
        }

        override fun getAvailableCommands(): Player.Commands {
            return super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()
        }
    }

    private fun startService() {
        try {
            context.startService(Intent(context, PlaybackService::class.java))
        } catch (_: Exception) {
            // Background start can be refused; in-app playback still works.
        }
    }

    private fun resolveAndPlay() {
        val track = playQueue.getOrNull(index) ?: return
        RecentStore.record(context, track)
        recordPlay(track)
        // Always have the service: it owns the media session and notification.
        startService()
        val gen = ++generation
        resolveJob?.cancel()
        hlsTried = false
        videoHlsTried = false
        currentFormat = null
        currentStream = null
        currentStreamFromCache = false
        currentDownloadMeta = null
        audioLabel = ""
        audioBadgeLabel = ""
        player.stop()
        state = state.copy(
            queue = playQueue,
            index = index,
            shuffle = shuffle,
            repeat = repeat,
            loading = true,
            playing = false,
            buffering = false,
            positionMs = 0,
            durationMs = (track.duration?.toLong() ?: 0L) * 1000,
            error = null,
            videoMode = videoMode,
            videoHeight = 0,
            videoWidth = 0,
            videoMaxHeight = 0,
            bufferedMs = 0,
            audioInfo = "",
            audioBadge = ""
        )
        videoHeight = 0
        videoWidth = 0
        videoMaxHeight = 0
        resolveJob = scope.launch {
            try {
                if (LocalLibrary.isLocal(track.id)) {
                    if (gen == generation) playLocal(track)
                    return@launch
                }
                if (JellyfinStore.isJellyfin(track.id)) {
                    if (gen == generation) playJellyfin(track)
                    return@launch
                }
                if (DownloadManager.isDownloaded(context, track.id)) {
                    if (gen == generation) playDownloaded(track)
                    return@launch
                }
                if (videoMode) {
                    try {
                        val hls = cachedVideoHls(track.id) ?: CoreClient.io { videoHls(track.id) }
                        if (gen != generation) return@launch
                        playVideoHls(track, hls)
                        return@launch
                    } catch (e: Exception) {
                        if (gen != generation) return@launch
                        android.util.Log.w("YtmVideo", "video HLS failed: ${e.message}; trying file")
                    }
                    val height = VideoPrefs.maxHeight(context)
                    val video = try {
                        CoreClient.io { videoStream(track.id, height.toUInt()) }
                    } catch (e: Exception) {
                        if (gen != generation) return@launch
                        state = state.copy(
                            loading = false,
                            playing = false,
                            buffering = false,
                            error = e.message ?: "Could not play this video"
                        )
                        return@launch
                    }
                    if (gen != generation) return@launch
                    playVideo(track, video)
                    return@launch
                }
                val quality = AudioPrefs.get(context)
                // Play a saved copy from the phone when there is one. Offline,
                // any saved quality is used so the song still plays.
                val saved = SongCache.playableFile(context, track.id, quality, allowOther = !isOnline())
                if (saved != null) {
                    if (gen != generation) return@launch
                    playCached(track, saved)
                    return@launch
                }
                val cached = cachedStream(track.id, quality)
                val stream = if (cached != null) {
                    currentStreamFromCache = true
                    cached
                } else {
                    currentStreamFromCache = false
                    resolvePlayableStream(track.id, quality)
                }
                if (gen != generation) return@launch
                playStream(track, stream)
            } catch (e: Exception) {
                if (gen != generation) return@launch
                val saved = SongCache.playableFile(context, track.id, AudioPrefs.get(context), allowOther = true)
                if (saved != null) {
                    playCached(track, saved)
                    return@launch
                }
                state = state.copy(
                    loading = false,
                    playing = false,
                    buffering = false,
                    error = e.message ?: "Could not play this song"
                )
            }
        }
    }

    /** Play a cached song from app storage (works offline). */
    private fun playCached(track: Track, file: File) {
        val entry = SongCache.find(context, track.id)
        currentHls = false
        currentStream = null
        currentFormat = null
        currentDownloadMeta = (entry?.codec ?: "AAC") to (entry?.bitrate ?: 0)
        refreshAudioLabels()
        val durationMs = (track.duration?.toLong() ?: 0L) * 1000
        val artwork = track.thumbs
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?.url
        val item = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setMediaId(track.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artists.joinToString(", ") { it.name })
                    .setArtworkUri(artwork?.let(Uri::parse))
                    .setDurationMs(durationMs)
                    .build()
            )
            .build()
        videoMode = false
        videoHeight = 0
        videoWidth = 0
        videoMaxHeight = 0
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs,
            error = null,
            videoMode = false,
            videoHeight = 0,
            videoWidth = 0,
            videoMaxHeight = 0
        )
        android.util.Log.d("YtmCache", "play cached id=${track.id} file=${file.name}")
        player.setMediaItem(item)
        player.prepare()
        val pendingSeek = remoteSeekMs
        remoteSeekMs = null
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (pendingSeek != null && pendingSeek > 0) player.seekTo(pendingSeek)
        else if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        maybeAutoplay(track)
        prefetchNext()
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Preload again when the user turns the preload setting on. */
    fun onPreloadChanged() {
        if (AudioPrefs.preloadEnabled(context)) prefetchNext()
    }

    /** Play a downloaded song from app storage (works offline). */
    private fun playDownloaded(track: Track) {
        currentHls = false
        currentStream = null
        currentFormat = null
        val entry = DownloadManager.find(context, track.id)
        val uri = DownloadManager.uriFor(context, track.id)
        if (entry == null || uri == null) {
            state = state.copy(
                loading = false,
                buffering = false,
                playing = false,
                error = "This download is missing"
            )
            return
        }
        currentDownloadMeta = entry.codec to entry.bitrate
        refreshAudioLabels()
        val durationMs = (track.duration?.toLong() ?: 0L) * 1000
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(track.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artists.joinToString(", ") { it.name })
                    .setArtworkUri(entry.art?.let { Uri.fromFile(File(it)) })
                    .setDurationMs(durationMs)
                    .build()
            )
            .build()
        videoMode = false
        videoHeight = 0
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs,
            error = null,
            videoMode = false,
            videoHeight = 0,
            videoWidth = 0,
            videoMaxHeight = 0
        )
        player.setMediaItem(item)
        player.prepare()
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        maybeAutoplay(track)
        prefetchNext()
    }

    /** Retry the current song, keeping the playhead. Used by the fullscreen error state. */
    fun retryPlayback() {
        val track = playQueue.getOrNull(index) ?: return
        if (player.mediaItemCount > 0) {
            resumeMs = player.currentPosition.coerceAtLeast(0L)
            resumeTrackId = track.id
        } else if (state.positionMs > 0) {
            resumeMs = state.positionMs
            resumeTrackId = track.id
        }
        resolveAndPlay()
    }

    /** Turn video on or off for the current remote song, keeping the playhead. */
    fun toggleVideo() {
        val track = playQueue.getOrNull(index) ?: return
        if (LocalLibrary.isLocal(track.id) || JellyfinStore.isJellyfin(track.id) || DownloadManager.isDownloaded(context, track.id)) return
        videoMode = !videoMode
        state = state.copy(videoMode = videoMode)
        if (player.mediaItemCount > 0) {
            resumeMs = player.currentPosition.coerceAtLeast(0L)
            resumeTrackId = track.id
        }
        resolveAndPlay()
    }

    /** Reload the video with the chosen quality, keeping the playhead. */
    fun reapplyVideoQuality() {
        if (!videoMode) return
        val track = playQueue.getOrNull(index) ?: return
        if (LocalLibrary.isLocal(track.id) || JellyfinStore.isJellyfin(track.id) || DownloadManager.isDownloaded(context, track.id)) return
        if (player.mediaItemCount > 0) {
            resumeMs = player.currentPosition.coerceAtLeast(0L)
            resumeTrackId = track.id
        }
        resolveAndPlay()
    }

    /** Reload the current remote song with the chosen audio quality, keeping the playhead. */
    fun reapplyAudioQuality() {
        streamCache.clear()
        directBlockedUntilMs = 0L
        directBlockedNetwork = null
        applyHeadphoneParameters(headphones.connected && AudioPrefs.headphoneBoost(context))
        val track = playQueue.getOrNull(index) ?: return
        if (videoMode) return
        if (LocalLibrary.isLocal(track.id) || JellyfinStore.isJellyfin(track.id) || DownloadManager.isDownloaded(context, track.id)) {
            prefetchNext()
            return
        }
        if (player.mediaItemCount > 0) {
            resumeMs = player.currentPosition.coerceAtLeast(0L)
            resumeTrackId = track.id
            if (!player.playWhenReady) remotePause = true
        } else if (state.positionMs > 0) {
            resumeMs = state.positionMs
            resumeTrackId = track.id
        }
        resolveAndPlay()
    }

    private data class CachedStream(val info: StreamInfo, val quality: AudioQuality, val at: Long)
    private data class CachedVideoHls(val info: VideoHls, val at: Long)

    private fun cachedStream(id: String, quality: AudioQuality): StreamInfo? {
        val e = streamCache.remove(id) ?: return null
        if (e.quality != quality) return null
        if ((quality == AudioQuality.AUTO || quality == AudioQuality.HIGHEST) &&
            preferHlsInAuto() && !e.info.hls
        ) return null
        return if (System.currentTimeMillis() - e.at < 10 * 60_000L) e.info else null
    }

    private fun cachedVideoHls(id: String): VideoHls? {
        val e = videoHlsCache.remove(id) ?: return null
        return if (System.currentTimeMillis() - e.at < 10 * 60_000L) e.info else null
    }

    /** Resolve the next song while the current song plays, so it starts right away. */
    private fun prefetchNext() {
        val next = when {
            index + 1 < playQueue.size -> playQueue[index + 1]
            repeat == RepeatMode.ALL && playQueue.isNotEmpty() -> playQueue[0]
            else -> null
        }
        if (videoMode) {
            if (next == null) return
            if (LocalLibrary.isLocal(next.id) || JellyfinStore.isJellyfin(next.id) || DownloadManager.isDownloaded(context, next.id)) return
            prefetchJob?.cancel()
            if (videoHlsCache[next.id] != null) return
            prefetchJob = scope.launch {
                runCatching {
                    val h = CoreClient.io { videoHls(next.id) }
                    if (videoMode) videoHlsCache[next.id] = CachedVideoHls(h, System.currentTimeMillis())
                }
            }
            return
        }
        preloadOffline()
        if (next == null) return
        if (LocalLibrary.isLocal(next.id) || JellyfinStore.isJellyfin(next.id) || DownloadManager.isDownloaded(context, next.id)) return
        prefetchJob?.cancel()
        val quality = AudioPrefs.get(context)
        val existing = streamCache[next.id]
        if (existing != null && existing.quality == quality &&
            (existing.info.hls || !preferHlsInAuto())
        ) return
        prefetchJob = scope.launch {
            runCatching {
                val s = resolvePlayableStream(next.id, quality)
                if (!videoMode) {
                    streamCache[next.id] = CachedStream(s, quality, System.currentTimeMillis())
                }
            }
        }
    }

    /**
     * Save the current song and the next two songs to the phone. They then
     * start from the file and play without internet.
     */
    private fun preloadOffline() {
        if (!AudioPrefs.preloadEnabled(context)) return
        val quality = AudioPrefs.get(context)
        val current = playQueue.getOrNull(index)
        if (current != null && canCache(current)) SongCache.ensure(context, current, quality)
        var count = 0
        var i = index + 1
        while (count < PRELOAD_COUNT) {
            val track = when {
                i < playQueue.size -> playQueue[i]
                repeat == RepeatMode.ALL && playQueue.isNotEmpty() && i < playQueue.size + PRELOAD_COUNT ->
                    playQueue[i % playQueue.size]
                else -> break
            }
            if (canCache(track)) SongCache.ensure(context, track, quality)
            count++
            i++
        }
    }

    private fun canCache(track: Track): Boolean =
        !LocalLibrary.isLocal(track.id) && !JellyfinStore.isJellyfin(track.id) &&
            !DownloadManager.isDownloaded(context, track.id)

    private fun currentNetworkToken(): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        return cm.activeNetwork?.toString()
    }

    private fun preferHlsInAuto(): Boolean {
        if (directBlockedUntilMs <= System.currentTimeMillis()) return false
        val net = currentNetworkToken()
        if (net != directBlockedNetwork) {
            directBlockedUntilMs = 0L
            directBlockedNetwork = null
            return false
        }
        return true
    }

    /** Remember that this network cuts direct streams off, so songs use HLS next. */
    private fun markDirectBlocked() {
        directBlockedUntilMs = System.currentTimeMillis() + DIRECT_COOLDOWN_MS
        directBlockedNetwork = currentNetworkToken()
        streamCache.clear()
    }

    /**
     * Resolve audio for [id] according to the user's [quality] setting.
     * Auto and Highest try the best direct stream first (Opus 251 or Premium
     * 256 kbps), but only after a quick range check proves the file is not cut
     * off at 1 MiB. When the network cuts it off, HLS audio plays instead so the
     * song never stalls mid-way. High and Data saver use HLS first for the same
     * reason.
     */
    private suspend fun resolvePlayableStream(id: String, quality: AudioQuality): StreamInfo {
        return when (quality) {
            AudioQuality.HIGH -> try {
                CoreClient.io { streamHls(id) }
            } catch (_: Exception) {
                CoreClient.io { stream(id) }
            }
            AudioQuality.DATA_SAVER -> try {
                AudioStreamSupport.resolveDataSaverHls(id)
            } catch (_: Exception) {
                try {
                    CoreClient.io { streamHls(id) }
                } catch (_: Exception) {
                    CoreClient.io { stream(id) }
                }
            }
            AudioQuality.AUTO, AudioQuality.HIGHEST -> if (preferHlsInAuto()) {
                try {
                    CoreClient.io { streamHls(id) }
                } catch (_: Exception) {
                    CoreClient.io { stream(id) }
                }
            } else {
                val direct = try {
                    CoreClient.io { stream(id) }
                } catch (_: Exception) {
                    null
                }
                if (direct != null && AudioStreamSupport.directStreamIsComplete(direct)) {
                    direct
                } else {
                    if (direct != null) markDirectBlocked()
                    try {
                        CoreClient.io { streamHls(id) }
                    } catch (e: Exception) {
                        direct ?: throw e
                    }
                }
            }
        }
    }

    /** Play the video of a remote song, with its own audio when it has none. */
    private fun playVideo(track: Track, video: VideoStream) {
        currentHls = false
        val artwork = track.thumbs
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?.url
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artists.joinToString(", ") { it.name })
            .setArtworkUri(artwork?.let(Uri::parse))
            .setDurationMs((track.duration?.toLong() ?: 0L) * 1000)
            .build()
        val http = ChunkedHttpDataSource.Factory(video.userAgent)
        val videoItem = MediaItem.Builder()
            .setUri(Uri.parse(video.url))
            .setMediaId(track.id)
            .setMediaMetadata(metadata)
            .build()
        android.util.Log.d(
            "YtmVideo",
            "playVideo ${video.itag} ${video.height}p audio=${video.audioUrl != null} " +
                "host=${Uri.parse(video.url).host} audioHost=${video.audioUrl?.let { Uri.parse(it).host }}"
        )
        val videoSource = ProgressiveMediaSource.Factory(http)
            .setLoadErrorHandlingPolicy(quickErrors)
            .createMediaSource(videoItem)
        val source = if (video.audioUrl != null) {
            val audioItem = MediaItem.Builder()
                .setUri(Uri.parse(video.audioUrl))
                .setMediaId(track.id + ":audio")
                .setMediaMetadata(metadata)
                .build()
            MergingMediaSource(
                videoSource,
                ProgressiveMediaSource.Factory(http)
                    .setLoadErrorHandlingPolicy(quickErrors)
                    .createMediaSource(audioItem)
            )
        } else {
            videoSource
        }
        val durationMs = video.durationMs.toLong().takeIf { it > 0L } ?: state.durationMs
        videoHeight = video.height.toInt()
        videoWidth = 0
        videoMaxHeight = videoHeight
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs,
            error = null,
            videoMode = true,
            videoHeight = videoHeight,
            videoWidth = 0,
            videoMaxHeight = videoMaxHeight
        )
        player.setMediaSource(source)
        player.prepare()
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        maybeAutoplay(track)
        prefetchNext()
    }

    /** Play a song's video from its HLS manifest, keeping the video page open. */
    private fun playVideoHls(track: Track, hls: VideoHls) {
        currentHls = true
        val artwork = track.thumbs
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?.url
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artists.joinToString(", ") { it.name })
            .setArtworkUri(artwork?.let(Uri::parse))
            .setDurationMs((track.duration?.toLong() ?: 0L) * 1000)
            .build()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(hls.userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val maxHeight = VideoPrefs.maxHeight(context).takeIf { it > 0 } ?: 1080
        // HLS adapts to the network; this only limits the largest picture.
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            .build()
        val item = MediaItem.Builder()
            .setUri(Uri.parse(hls.url))
            .setMediaId(track.id)
            .setMediaMetadata(metadata)
            .build()
        android.util.Log.d("YtmVideo", "playVideoHls host=${Uri.parse(hls.url).host} maxHeight=$maxHeight")
        val source = HlsMediaSource.Factory(http).createMediaSource(item)
        val durationMs = hls.durationMs.toLong().takeIf { it > 0L } ?: state.durationMs
        if (videoHeight <= 0) videoHeight = 1
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs,
            error = null,
            videoMode = true,
            videoHeight = videoHeight,
            videoWidth = 0,
            videoMaxHeight = videoHeight
        )
        player.setMediaSource(source)
        player.prepare()
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        maybeAutoplay(track)
        prefetchNext()
    }

    /** Play a song from the phone (MediaStore or a SAF folder). */
    private fun playLocal(track: Track) {
        currentHls = false
        videoWidth = 0
        videoMaxHeight = 0
        val uri = LocalLibrary.uriFor(context, track.id)
        if (uri == null) {
            state = state.copy(
                loading = false,
                buffering = false,
                playing = false,
                error = "This file is no longer on the phone"
            )
            return
        }
        val durationMs = (track.duration?.toLong() ?: 0L) * 1000
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(track.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artists.joinToString(", ") { it.name })
                    .setArtworkUri(track.thumbs.firstOrNull()?.url?.let(Uri::parse))
                    .setDurationMs(durationMs)
                    .build()
            )
            .build()
        videoMode = false
        videoHeight = 0
        videoWidth = 0
        videoMaxHeight = 0
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs,
            error = null,
            videoMode = false,
            videoHeight = 0,
            videoWidth = 0,
            videoMaxHeight = 0
        )
        player.setMediaItem(item)
        player.prepare()
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        maybeAutoplay(track)
        prefetchNext()
    }

    /** Play a song from a Jellyfin server with the same player and queue. */
    private fun playJellyfin(track: Track) {
        currentHls = false
        val itemId = JellyfinStore.itemId(track.id)
        val url = JellyfinStore.streamUrl(context, itemId)
        if (url == null) {
            state = state.copy(
                loading = false,
                buffering = false,
                playing = false,
                error = "Connect to your Jellyfin server in Settings"
            )
            return
        }
        val artwork = track.thumbs.firstOrNull()?.url
        val item = MediaItem.Builder()
            .setUri(Uri.parse(url))
            .setMediaId(track.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artists.joinToString(", ") { it.name })
                    .setArtworkUri(artwork?.let(Uri::parse))
                    .setDurationMs((track.duration?.toLong() ?: 0L) * 1000)
                    .build()
            )
            .build()
        videoMode = false
        videoHeight = 0
        videoWidth = 0
        videoMaxHeight = 0
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = (track.duration?.toLong() ?: 0L) * 1000,
            error = null,
            videoMode = false,
            videoHeight = 0,
            videoWidth = 0,
            videoMaxHeight = 0
        )
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        player.setMediaSource(ProgressiveMediaSource.Factory(http).createMediaSource(item))
        player.prepare()
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        prefetchNext()
    }

    private fun playStream(track: Track, stream: StreamInfo) {
        currentHls = stream.hls
        currentStream = stream
        currentDownloadMeta = null
        currentFormat = null
        refreshAudioLabels()
        val artwork = track.thumbs
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?.url
        val item = MediaItem.Builder()
            .setUri(Uri.parse(stream.url))
            .setMediaId(track.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artists.joinToString(", ") { it.name })
                    .setArtworkUri(artwork?.let(Uri::parse))
                    .setDurationMs((track.duration?.toLong() ?: 0L) * 1000)
                    .build()
            )
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            .build()
        android.util.Log.d(
            "YtmVideo",
            "playStream id=${track.id} hls=${stream.hls} itag=${stream.itag} bitrate=${stream.bitrate} " +
                "opus=${stream.opus} host=${Uri.parse(stream.url).host}"
        )
        val source = if (stream.hls) {
            val hlsHttp = DefaultHttpDataSource.Factory()
                .setUserAgent(stream.userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(20_000)
            HlsMediaSource.Factory(hlsHttp)
                .setLoadErrorHandlingPolicy(quickErrors)
                .createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(ChunkedHttpDataSource.Factory(stream.userAgent))
                .setLoadErrorHandlingPolicy(quickErrors)
                .createMediaSource(item)
        }
        val durationMs = stream.durationMs.toLong().takeIf { it > 0 } ?: state.durationMs
        videoHeight = 0
        videoWidth = 0
        videoMaxHeight = 0
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs,
            videoHeight = 0,
            videoWidth = 0,
            videoMaxHeight = 0
        )
        player.setMediaSource(source)
        player.prepare()
        val pendingSeek = remoteSeekMs
        remoteSeekMs = null
        val resumeAt = if (resumeTrackId == track.id) resumeMs else 0L
        resumeMs = 0L
        resumeTrackId = null
        if (pendingSeek != null && pendingSeek > 0) player.seekTo(pendingSeek)
        else if (resumeAt > 0) player.seekTo(resumeAt)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
        maybeAutoplay(track)
        prefetchNext()
    }

    private fun advance(auto: Boolean) {
        if (auto && JamManager.isGuest()) {
            // Guests wait for the host's next state instead of moving on alone.
            player.pause()
            return
        }
        if (playQueue.isEmpty()) return
        if (auto && repeat == RepeatMode.ONE) {
            emitPandaSongEnded(queueEnded = false)
            player.seekTo(0)
            player.play()
            publish()
            return
        }
        val next = index + 1
        when {
            next < playQueue.size -> {
                emitPandaSongEnded(queueEnded = false)
                index = next
                resolveAndPlay()
            }
            repeat == RepeatMode.ALL -> {
                emitPandaSongEnded(queueEnded = false)
                index = 0
                resolveAndPlay()
            }
            else -> {
                if (autoplay && !JamManager.isGuest()) {
                    val track = playQueue.getOrNull(index)
                    state = state.copy(playing = false, buffering = false, loading = false)
                    if (track != null) {
                        emitPandaSongEnded(queueEnded = false)
                        maybeAutoplay(track, force = true)
                        return
                    }
                }
                // End of the queue.
                emitPandaSongEnded(queueEnded = true)
                generation++
                resolveJob?.cancel()
                player.stop()
                state = state.copy(
                    playing = false,
                    buffering = false,
                    loading = false,
                    positionMs = 0
                )
            }
        }
    }

    private fun onError(error: PlaybackException) {
        val track = playQueue.getOrNull(index) ?: return
        android.util.Log.w(
            "YtmVideo",
            "playback error videoMode=$videoMode videoHeight=$videoHeight: ${error.errorCodeName} " +
                "${error.cause?.javaClass?.simpleName}: ${error.cause?.message}"
        )
        if (videoMode && !LocalLibrary.isLocal(track.id) && !JellyfinStore.isJellyfin(track.id) && !DownloadManager.isDownloaded(context, track.id)) {
            // Stay on the video page: try the file video instead of switching to the song.
            if (videoHlsTried) {
                state = state.copy(
                    playing = false,
                    buffering = false,
                    loading = false,
                    error = error.localizedMessage ?: "Could not play this video"
                )
                return
            }
            videoHlsTried = true
            resumeMs = player.currentPosition.coerceAtLeast(0L)
            resumeTrackId = track.id
            android.util.Log.d("YtmVideo", "video file fallback at ${resumeMs}ms")
            val gen = ++generation
            resolveJob?.cancel()
            state = state.copy(loading = true, buffering = false, playing = false)
            resolveJob = scope.launch {
                try {
                    val height = VideoPrefs.maxHeight(context)
                    val video = CoreClient.io { videoStream(track.id, height.toUInt()) }
                    if (gen != generation) return@launch
                    playVideo(track, video)
                } catch (e: Exception) {
                    if (gen == generation) {
                        state = state.copy(
                            loading = false,
                            buffering = false,
                            playing = false,
                            error = e.message ?: "Could not play this video"
                        )
                    }
                }
            }
            return
        }
        if (LocalLibrary.isLocal(track.id) || JellyfinStore.isJellyfin(track.id) || DownloadManager.isDownloaded(context, track.id)) {
            state = state.copy(
                playing = false,
                buffering = false,
                loading = false,
                error = error.localizedMessage ?: "Could not play this file"
            )
            return
        }
        if (!hlsTried) {
            // Try the other stream type once and keep the playhead so the song
            // does not start again.
            hlsTried = true
            val code = AudioStreamSupport.httpResponseCode(error)
            if (!currentHls && (code == 403 || code == 404 || code == 410)) {
                markDirectBlocked()
            }
            resumeMs = maxOf(player.currentPosition, state.positionMs).coerceAtLeast(0L)
            resumeTrackId = track.id
            val tryHls = !currentHls
            android.util.Log.d(
                "YtmVideo",
                if (tryHls) "audio HLS fallback at ${resumeMs}ms (code=$code)"
                else "audio file fallback at ${resumeMs}ms (code=$code)"
            )
            val gen = ++generation
            resolveJob?.cancel()
            state = state.copy(loading = true, buffering = false, playing = false)
            resolveJob = scope.launch {
                try {
                    val stream = if (tryHls) CoreClient.io { streamHls(track.id) }
                    else CoreClient.io { stream(track.id) }
                    if (gen != generation) return@launch
                    currentStreamFromCache = false
                    playStream(track, stream)
                } catch (e: Exception) {
                    if (gen == generation) {
                        state = state.copy(
                            loading = false,
                            buffering = false,
                            playing = false,
                            error = e.message ?: "Playback failed"
                        )
                    }
                }
            }
            return
        }
        state = state.copy(
            playing = false,
            buffering = false,
            loading = false,
            error = error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
        )
    }

    private fun publish() {
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: state.durationMs
        if (videoMode) {
            val fmt = player.videoFormat
            if (fmt != null && fmt.sampleMimeType?.startsWith("video/") == true && fmt.height > 0) {
                videoHeight = fmt.height
                if (fmt.width > 0) videoWidth = fmt.width
            }
            var maxHeight = videoHeight
            val tracks = player.currentTracks
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_VIDEO) continue
                for (i in 0 until group.length) {
                    val h = group.getTrackFormat(i).height
                    if (h > maxHeight) maxHeight = h
                }
            }
            videoMaxHeight = maxHeight
        } else {
            videoHeight = 0
            videoWidth = 0
            videoMaxHeight = 0
        }
        val buffered = if (player.mediaItemCount > 0) player.bufferedPosition.coerceAtLeast(0L) else 0L
        state = state.copy(
            queue = playQueue,
            index = index,
            shuffle = shuffle,
            repeat = repeat,
            playing = player.isPlaying,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = duration,
            bufferedMs = buffered,
            volume = player.volume,
            autoplay = autoplay,
            autoplayIndex = autoStartIndex,
            videoMode = videoMode,
            videoHeight = videoHeight,
            videoWidth = videoWidth,
            videoMaxHeight = videoMaxHeight,
            source = queueSource,
            audioInfo = audioLabel,
            audioBadge = audioBadgeLabel
        )
        persist()
    }

    /** Updates [audioLabel] and [audioBadgeLabel] from the best known format metadata. */
    private fun refreshAudioLabels() {
        val details = AudioStreamSupport.describeAudio(
            format = currentFormat,
            stream = currentStream,
            downloadedCodec = currentDownloadMeta?.first,
            downloadedBitrateBps = currentDownloadMeta?.second,
            hls = currentHls
        )
        audioLabel = details.pipelineInfo()
        audioBadgeLabel = details.badge()
    }

    private fun recordPlay(track: Track) {
        currentPlayId = -1L
        scope.launch {
            val id = runCatching { HistoryStore.recordPlay(context, track) }.getOrDefault(-1L)
            if (id > 0 && playQueue.getOrNull(index)?.id == track.id) currentPlayId = id
        }
    }

    private fun markSkipped() {
        val id = currentPlayId
        currentPlayId = -1L
        if (id <= 0) return
        scope.launch { runCatching { HistoryStore.markSkipped(context, id) } }
    }

    /** Find similar songs and add them near the end of the queue. */
    private fun maybeAutoplay(track: Track, force: Boolean = false) {
        if (!autoplay) return
        if (JamManager.isGuest()) return
        val upcoming = playQueue.size - index - 1
        if (!force && upcoming >= 3) return
        val gen = generation
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            val picks = runCatching { Autoplay.recommend(context, track, playQueue) }
                .getOrDefault(emptyList())
            if (gen != generation || !autoplay) return@launch
            val have = playQueue.map { it.id }.toMutableSet()
            val need = (10 - (playQueue.size - index - 1)).coerceAtLeast(1)
            val fresh = picks.filter { have.add(it.id) }.take(need)
            if (fresh.isEmpty()) {
                if (player.playbackState == Player.STATE_ENDED) emitPandaSongEnded(queueEnded = true)
                return@launch
            }
            val oldSize = playQueue.size
            playQueue = playQueue + fresh
            baseQueue = baseQueue + fresh
            if (autoStartIndex < 0) autoStartIndex = oldSize
            state = state.copy(queue = playQueue, autoplayIndex = autoStartIndex)
            persist()
            if (player.playbackState == Player.STATE_ENDED) {
                val next = index + 1
                if (next in playQueue.indices) {
                    index = next
                    resolveAndPlay()
                }
            }
        }
    }

    /** Save the queue and playhead now and then so a restart can resume. */
    private fun persist() {
        if (playQueue.isEmpty() || index !in playQueue.indices) return
        val now = System.currentTimeMillis()
        if (now - lastPersistAt < 4000L) return
        lastPersistAt = now
        val position = if (player.mediaItemCount > 0) {
            player.currentPosition.coerceAtLeast(0L)
        } else {
            state.positionMs.coerceAtLeast(0L)
        }
        PlaybackStore.save(context, playQueue, index, position, shuffle, repeat.name)
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val position = player.currentPosition.coerceAtLeast(0)
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: state.durationMs
                val buffered = if (player.mediaItemCount > 0) player.bufferedPosition.coerceAtLeast(0L) else 0L
                if (state.positionMs != position || state.durationMs != duration || state.bufferedMs != buffered) {
                    state = state.copy(positionMs = position, durationMs = duration, bufferedMs = buffered)
                }
                persist()
                delay(500)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    companion object {
        @Volatile
        private var instance: PlaybackManager? = null

        fun get(context: Context): PlaybackManager =
            instance ?: synchronized(this) {
                instance ?: PlaybackManager(context.applicationContext).also { instance = it }
            }
    }
}
