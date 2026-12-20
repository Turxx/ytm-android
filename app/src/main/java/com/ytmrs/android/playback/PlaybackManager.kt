package com.ytmrs.android.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.ytmrs.android.CoreClient
import com.ytmrs.android.RecentStore
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.core.StreamInfo
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatMode { OFF, ALL, ONE }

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
    val error: String? = null
) {
    val current: Track? get() = queue.getOrNull(index)
}

/**
 * Owns the ExoPlayer instance, the play queue, shuffle and repeat for the app.
 * The same instance is used by [PlaybackService] for the media session.
 */
@OptIn(UnstableApi::class)
class PlaybackManager private constructor(app: Context) {
    private val context = app.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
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
    /** A Listen Together seek/pause to apply when the remote song is ready. */
    private var remoteSeekMs: Long? = null
    private var remotePause: Boolean? = null

    init {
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

            override fun onPlayerError(error: PlaybackException) {
                onError(error)
            }
        })
    }

    /** Play [tracks] from [startIndex], replacing the queue. */
    fun play(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val start = startIndex.coerceIn(0, tracks.lastIndex)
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
        advance(auto = false)
    }

    fun skipPrevious() {
        if (JamManager.onGuestCommand("prev")) return
        if (playQueue.isEmpty()) return
        if (player.currentPosition > 3_000) {
            seekTo(0)
            return
        }
        val prev = index - 1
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
        index = i
        resolveAndPlay()
    }

    /** Drop the queue entry at [i]. */
    fun removeAt(i: Int) {
        if (i !in playQueue.indices) return
        val track = playQueue[i]
        val removingCurrent = i == index
        playQueue = playQueue.toMutableList().also { it.removeAt(i) }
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

    fun clearQueue() {
        generation++
        resolveJob?.cancel()
        tickerJob?.cancel()
        player.stop()
        player.clearMediaItems()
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
            error = null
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

    /** Listen Together guest: follow the host's queue and playhead. */
    fun playRemote(tracks: List<Track>, startIndex: Int, positionMs: Long, playing: Boolean) {
        if (tracks.isEmpty()) return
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
        val gen = ++generation
        resolveJob?.cancel()
        hlsTried = false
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
            error = null
        )
        resolveJob = scope.launch {
            try {
                val stream = CoreClient.io { stream(track.id) }
                if (gen != generation) return@launch
                playStream(track, stream)
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (!hlsTried) {
                    hlsTried = true
                    try {
                        val stream = CoreClient.io { streamHls(track.id) }
                        if (gen != generation) return@launch
                        playStream(track, stream)
                        return@launch
                    } catch (_: Exception) {
                        // Report the original resolve error below.
                    }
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

    private fun playStream(track: Track, stream: StreamInfo) {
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
                    .build()
            )
            .build()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(stream.userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val source = if (stream.hls) {
            HlsMediaSource.Factory(http).createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(http).createMediaSource(item)
        }
        val durationMs = stream.durationMs.toLong().takeIf { it > 0 } ?: state.durationMs
        state = state.copy(
            loading = false,
            buffering = true,
            playing = false,
            durationMs = durationMs
        )
        player.setMediaSource(source)
        player.prepare()
        val pendingSeek = remoteSeekMs
        remoteSeekMs = null
        if (pendingSeek != null && pendingSeek > 0) player.seekTo(pendingSeek)
        val pause = remotePause
        remotePause = null
        if (pause == true) {
            player.playWhenReady = false
            player.pause()
        } else {
            player.play()
        }
        publish()
    }

    private fun advance(auto: Boolean) {
        if (auto && JamManager.isGuest()) {
            // Guests wait for the host's next state instead of moving on alone.
            player.pause()
            return
        }
        if (playQueue.isEmpty()) return
        if (auto && repeat == RepeatMode.ONE) {
            player.seekTo(0)
            player.play()
            publish()
            return
        }
        val next = index + 1
        when {
            next < playQueue.size -> {
                index = next
                resolveAndPlay()
            }
            repeat == RepeatMode.ALL -> {
                index = 0
                resolveAndPlay()
            }
            else -> {
                // End of the queue.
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
        if (!hlsTried) {
            // The progressive file URL was refused or cut off: try HLS once.
            hlsTried = true
            val gen = ++generation
            resolveJob?.cancel()
            state = state.copy(loading = true, buffering = false, playing = false)
            resolveJob = scope.launch {
                try {
                    val stream = CoreClient.io { streamHls(track.id) }
                    if (gen != generation) return@launch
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
        state = state.copy(
            queue = playQueue,
            index = index,
            shuffle = shuffle,
            repeat = repeat,
            playing = player.isPlaying,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = duration,
            volume = player.volume
        )
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val position = player.currentPosition.coerceAtLeast(0)
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: state.durationMs
                if (state.positionMs != position || state.durationMs != duration) {
                    state = state.copy(positionMs = position, durationMs = duration)
                }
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
