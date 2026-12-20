package com.ytmrs.android.jam

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import com.ytmrs.android.TrackJson
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.PlaybackState
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class JamMember(val id: String, val name: String)

data class JamUiState(
    val inRoom: Boolean = false,
    val code: String = "",
    val you: String = "",
    val host: String = "",
    val members: List<JamMember> = emptyList(),
    val isHost: Boolean = false,
    val control: Boolean = false,
    val queueAllowed: Boolean = true,
    val connecting: Boolean = false,
    val status: String? = null,
    val error: String? = null
)

/**
 * Listen Together (Jam): a room on the ytm-rs relay server. The host sends the
 * queue and play state; guests follow the same song at the same moment.
 * Audio never goes through the relay.
 */
object JamManager {
    private const val SERVER = "wss://ytm-rs-jam.grapedjuice.workers.dev"
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val TAG = "YtmJam"

    private val _state = MutableStateFlow(JamUiState())
    val state: StateFlow<JamUiState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null
    private var playback: PlaybackManager? = null
    private var attached = false
    private var pendingCode = ""
    private var pendingCreate = false
    private var pendingName = "Guest"
    private var leaving = false
    private var reconnectAttempts = 0
    private var listenJob: kotlinx.coroutines.Job? = null
    private var pingsLeft = 0

    @Volatile
    private var offsetMs = 0L
    private val pendingPings = HashMap<Long, Long>()
    private var bestRtt = Long.MAX_VALUE

    private var lastHostKey: String? = null
    private var lastMembers = 0
    private var lastHostPos = 0L
    private var lastHostAt = 0L
    private var lastHostPlaying = false

    fun attach(context: Context, manager: PlaybackManager) {
        playback = manager
        if (attached) return
        attached = true
        scope.launch {
            snapshotFlow { manager.state }.collect { s ->
                val room = _state.value
                if (room.inRoom && room.isHost) hostOnState(s)
            }
        }
        scope.launch {
            while (isActive) {
                delay(2000)
                val room = _state.value
                val pb = playback
                if (room.inRoom && room.isHost && pb != null) {
                    val s = pb.state
                    val vid = s.current?.id
                    if (!vid.isNullOrEmpty()) {
                        sendJson(
                            JSONObject()
                                .put("t", "tick")
                                .put("vid", vid)
                                .put("pos", s.positionMs)
                                .put("playing", s.playing)
                        )
                    }
                }
            }
        }
    }

    fun newCode(): String {
        val rnd = java.security.SecureRandom()
        return (0 until 6).map { ALPHABET[rnd.nextInt(ALPHABET.length)] }.joinToString("")
    }

    fun normalizeCode(input: String): String? {
        val cleaned = input.filter { it.isLetterOrDigit() }.uppercase()
        val key = if (cleaned.length == 8 && cleaned.startsWith("JM")) cleaned.substring(2) else cleaned
        if (key.length != 6 || key.any { it !in ALPHABET }) return null
        return key
    }

    fun shareLink(code: String): String = "https://grapedjuice.github.io/ytm-rs/jam/?c=$code"

    fun createRoom(name: String) {
        val code = newCode()
        connect(code, create = true, name = name)
    }

    fun joinRoom(input: String, name: String) {
        val code = normalizeCode(input)
        if (code == null) {
            _state.value = _state.value.copy(error = "Enter a 6-letter room code")
            return
        }
        connect(code, create = false, name = name)
    }

    fun clearMessage() {
        _state.value = _state.value.copy(error = null, status = null)
    }

    fun leave() {
        val room = _state.value
        if (!room.inRoom && !room.connecting) return
        leaving = true
        if (room.inRoom) {
            if (room.isHost) sendJson(JSONObject().put("t", "end"))
            else sendJson(JSONObject().put("t", "bye"))
        }
        closeSocket()
        _state.value = JamUiState(status = if (room.isHost) "Room ended" else "Left the room")
    }

    /** Host: let guests control playback and add songs. */
    fun setControl(control: Boolean, queueAllowed: Boolean) {
        val room = _state.value
        if (!room.inRoom || !room.isHost) return
        _state.value = room.copy(control = control, queueAllowed = queueAllowed)
        sendJson(
            JSONObject()
                .put("t", "control")
                .put("on", control)
                .put("queue", queueAllowed)
        )
    }

    /**
     * Guest: send a control request to the host instead of changing local
     * playback. Returns true when the player action was handled (sent or blocked).
     */
    fun onGuestCommand(cmd: String, pos: Long? = null, index: Int? = null): Boolean {
        val room = _state.value
        if (!room.inRoom || room.isHost) return false
        val gated = cmd == "toggle" || cmd == "skip" || cmd == "prev" || cmd == "seek" || cmd == "jump"
        if (gated && !room.control) {
            _state.value = room.copy(status = "Only the host can control playback")
            return true
        }
        val c = JSONObject().put("k", cmd)
        if (pos != null) c.put("pos", pos)
        if (index != null) c.put("index", index)
        sendJson(JSONObject().put("t", "req").put("cmd", c))
        return true
    }

    /** Guest: ask the host to add a song (next = true puts it right after the current song). */
    fun requestAdd(track: Track, next: Boolean) {
        val room = _state.value
        if (!room.inRoom || room.isHost) return
        if (!room.queueAllowed) {
            _state.value = room.copy(status = "The host turned off adding songs")
            return
        }
        val cmd = JSONObject()
            .put("k", if (next) "next" else "add")
            .put("track", TrackJson.toJson(track))
        sendJson(JSONObject().put("t", "req").put("cmd", cmd))
        _state.value = room.copy(status = if (next) "Asked to play next: ${track.title}" else "Asked to add: ${track.title}")
    }

    fun isGuest(): Boolean {
        val room = _state.value
        return room.inRoom && !room.isHost
    }

    // ------------------------------------------------------------------ connection

    private fun connect(code: String, create: Boolean, name: String) {
        closeSocket()
        leaving = false
        reconnectAttempts = 0
        pendingCode = code
        pendingCreate = create
        pendingName = name.ifBlank { "Guest" }.take(32)
        _state.value = JamUiState(code = code, connecting = true, status = if (create) "Starting room…" else "Joining room…")
        openSocket()
    }

    private fun openSocket() {
        val name = URLEncoder.encode(pendingName, "UTF-8").replace("+", "%20")
        val url = "$SERVER/jam/$pendingCode?create=${if (pendingCreate) 1 else 0}&v=1&name=$name"
        val request = Request.Builder().url(url).build()
        Log.i(TAG, "connecting create=$pendingCreate")
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socket = webSocket
                Log.i(TAG, "socket open")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                main.post { handleText(text) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                main.post { onSocketGone(reason.ifBlank { null }) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                main.post { onSocketGone(t.message ?: "Connection failed") }
            }
        }
        socket = client.newWebSocket(request, listener)
    }

    private fun closeSocket() {
        socket?.close(1000, "bye")
        socket = null
        listenJob?.cancel()
        pingsLeft = 0
        pendingPings.clear()
    }

    private fun onSocketGone(reason: String?) {
        if (leaving) return
        val room = _state.value
        Log.i(TAG, "socket gone: $reason inRoom=${room.inRoom} connecting=${room.connecting}")
        if (!room.inRoom && !room.connecting) return
        if (reconnectAttempts < 4) {
            reconnectAttempts++
            // Rejoin as a guest: the room may have a new host by now.
            pendingCreate = false
            _state.value = room.copy(connecting = true, status = "Reconnecting…")
            main.postDelayed({ if (!leaving) openSocket() }, 1500L * reconnectAttempts)
        } else {
            closeSocket()
            _state.value = JamUiState(error = reason ?: "Lost connection to the room")
        }
    }

    private fun sendJson(obj: JSONObject) {
        socket?.send(obj.toString())
    }

    // ------------------------------------------------------------------ messages

    private fun handleText(text: String) {
        if (text == "pong") return
        val obj = try {
            JSONObject(text)
        } catch (_: Exception) {
            return
        }
        when (obj.optString("t")) {
            "welcome" -> onWelcome(obj)
            "members" -> onMembers(obj)
            "control" -> {
                val room = _state.value
                _state.value = room.copy(
                    control = obj.optBoolean("on", false),
                    queueAllowed = obj.optBoolean("queue", true)
                )
            }
            "state" -> if (!_state.value.isHost) applyGuestState(obj)
            "tick" -> if (!_state.value.isHost) applyGuestTick(obj)
            "req" -> if (_state.value.isHost) handleGuestRequest(obj)
            "pong" -> onPong(obj)
            "error" -> {
                val msg = obj.optString("msg", obj.optString("code", "The room refused the request"))
                val room = _state.value
                if (!room.inRoom || room.connecting) {
                    // Could not create, join or get back into the room.
                    closeSocket()
                    _state.value = JamUiState(error = msg)
                } else {
                    _state.value = room.copy(status = msg)
                }
            }
            "ended" -> {
                leaving = true
                closeSocket()
                _state.value = JamUiState(status = "The room ended")
            }
        }
    }

    private fun onWelcome(obj: JSONObject) {
        val you = obj.optString("you")
        val host = obj.optString("host")
        Log.i(TAG, "welcome host=${you == host} members=${obj.optJSONArray("members")?.length() ?: 0}")
        val members = parseMembers(obj.optJSONArray("members"))
        offsetMs = obj.optLong("now", System.currentTimeMillis()) - System.currentTimeMillis()
        reconnectAttempts = 0
        _state.value = JamUiState(
            inRoom = true,
            code = pendingCode,
            you = you,
            host = host,
            members = members,
            isHost = you == host,
            control = obj.optBoolean("control", false),
            queueAllowed = obj.optBoolean("queue", true),
            connecting = false,
            status = if (you == host) "You host this room" else "Joined the room"
        )
        lastHostKey = null
        lastMembers = members.size
        startPings()
        val pb = playback
        if (you == host) {
            // We host the room: announce our own queue and playhead.
            if (pb != null) hostOnState(pb.state, force = true)
        } else {
            val stateObj = obj.optJSONObject("state")
            if (stateObj != null) applyGuestState(stateObj)
            val tickObj = obj.optJSONObject("tick")
            if (tickObj != null) applyGuestTick(tickObj)
        }
    }

    private fun parseMembers(arr: JSONArray?): List<JamMember> {
        if (arr == null) return emptyList()
        val out = mutableListOf<JamMember>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            out.add(JamMember(m.optString("id"), m.optString("name", "Guest")))
        }
        return out
    }

    private fun onMembers(obj: JSONObject) {
        val room = _state.value
        val host = obj.optString("host", room.host)
        val you = room.you
        val members = parseMembers(obj.optJSONArray("members"))
        val nowHost = you.isNotEmpty() && you == host
        val becameHost = nowHost && !room.isHost
        val countChanged = members.size != lastMembers
        lastMembers = members.size
        _state.value = room.copy(
            host = host,
            members = members,
            isHost = nowHost
        )
        val pb = playback
        if (nowHost && pb != null && (becameHost || countChanged || lastHostKey == null)) {
            // New host, or someone joined: send the full queue so they can follow.
            hostOnState(pb.state, force = true)
        }
    }

    private fun startPings() {
        pingsLeft = 5
        bestRtt = Long.MAX_VALUE
        pendingPings.clear()
        listenJob?.cancel()
        listenJob = scope.launch {
            while (isActive && pingsLeft > 0) {
                val now = System.currentTimeMillis()
                pendingPings[now] = now
                sendJson(JSONObject().put("t", "ping").put("c", now))
                pingsLeft--
                delay(250)
            }
        }
    }

    private fun onPong(obj: JSONObject) {
        val c = obj.optLong("c", 0)
        val server = obj.optLong("s", 0)
        val sent = pendingPings.remove(c) ?: return
        val rtt = (System.currentTimeMillis() - sent).coerceAtLeast(0)
        if (server > 0 && rtt < bestRtt) {
            bestRtt = rtt
            offsetMs = server - (sent + rtt / 2)
        }
    }

    private fun serverNow(): Long = System.currentTimeMillis() + offsetMs

    // ------------------------------------------------------------------ host

    private fun isVideoId(id: String): Boolean =
        id.length == 11 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    /** Only songs with valid YouTube IDs reach the relay; one bad ID fails the whole state. */
    private fun validTracks(tracks: List<Track>): List<Track> = tracks.filter { isVideoId(it.id) }

    private fun hostOnState(s: PlaybackState, force: Boolean = false) {
        val key = validTracks(s.queue).joinToString(",") { it.id } + "|" + s.current?.id + "|" + s.playing
        val now = System.currentTimeMillis()
        val expected = lastHostPos + if (lastHostPlaying) (now - lastHostAt) else 0L
        val seeked = kotlin.math.abs(s.positionMs - expected) > 1800
        if (force || key != lastHostKey || seeked) {
            lastHostKey = key
            lastHostPos = s.positionMs
            lastHostAt = now
            lastHostPlaying = s.playing
            sendHostState(s)
        }
    }

    private fun sendHostState(s: PlaybackState) {
        val tracks = validTracks(s.queue)
        val queue = JSONArray()
        for (track in tracks) queue.put(TrackJson.toJson(track))
        val currentId = s.current?.id ?: ""
        val currentInQueue = tracks.indexOfFirst { it.id == currentId }
        val index = when {
            currentInQueue >= 0 -> currentInQueue
            tracks.isEmpty() -> 0
            else -> s.index.coerceIn(0, tracks.lastIndex)
        }
        val vid = when {
            currentId.isNotEmpty() && isVideoId(currentId) -> currentId
            else -> tracks.getOrNull(index)?.id ?: ""
        }
        val msg = JSONObject()
            .put("t", "state")
            .put("queue", queue)
            .put("index", index)
            .put("by", JSONObject())
            .put("owner", JSONObject())
            .put("entries", JSONArray())
            .put("vid", vid)
            .put("pos", s.positionMs)
            .put("playing", s.playing)
            .put("play_now", false)
            .put("guest_waiting", 5)
        sendJson(msg)
    }

    private fun handleGuestRequest(obj: JSONObject) {
        val pb = playback ?: return
        val from = obj.optString("name", "A guest")
        val cmd = obj.optJSONObject("cmd") ?: return
        when (cmd.optString("k")) {
            "toggle" -> pb.togglePlayPause()
            "skip" -> pb.skipNext()
            "prev" -> pb.skipPrevious()
            "seek" -> pb.seekTo(cmd.optLong("pos", 0))
            "jump" -> pb.jumpTo(cmd.optInt("index", 0))
            "add", "next" -> {
                val track = cmd.optJSONObject("track")?.let { TrackJson.fromJson(it) } ?: return
                val next = cmd.optString("k") == "next"
                pb.addToQueue(track, next)
                _state.value = _state.value.copy(
                    status = if (next) "$from queued ${track.title} next" else "$from added ${track.title}"
                )
            }
        }
    }

    // ------------------------------------------------------------------ guest

    private fun applyGuestState(obj: JSONObject) {
        val pb = playback ?: return
        val queueArr = obj.optJSONArray("queue") ?: return
        val tracks = mutableListOf<Track>()
        for (i in 0 until queueArr.length()) {
            queueArr.optJSONObject(i)?.let { TrackJson.fromJson(it) }?.let { tracks.add(it) }
        }
        if (tracks.isEmpty()) return
        val index = obj.optInt("index", 0).coerceIn(0, tracks.lastIndex)
        val vid = obj.optString("vid", tracks[index].id)
        val pos = obj.optLong("pos", 0)
        val playing = obj.optBoolean("playing", false)
        val ts = obj.optLong("ts", 0)
        val elapsed = if (playing && ts > 0) (serverNow() - ts).coerceIn(0, 600_000) else 0L
        val target = pos + elapsed
        val state = pb.state
        val current = state.current
        val sameQueue = state.queue.map { it.id } == tracks.map { it.id }
        if (sameQueue && state.index == index && current?.id == vid) {
            if (state.playing != playing || kotlin.math.abs(state.positionMs - target) > 1500) {
                pb.applyRemotePosition(target, playing)
            }
        } else {
            pb.playRemote(tracks, index, target, playing)
        }
    }

    private fun applyGuestTick(obj: JSONObject) {
        val pb = playback ?: return
        val vid = obj.optString("vid", "")
        if (vid.isEmpty()) return
        val playing = obj.optBoolean("playing", false)
        val pos = obj.optLong("pos", 0)
        val ts = obj.optLong("ts", 0)
        val elapsed = if (playing && ts > 0) (serverNow() - ts).coerceIn(0, 600_000) else 0L
        val target = pos + elapsed
        val state = pb.state
        val current = state.current
        if (current?.id != vid) {
            val idx = state.queue.indexOfFirst { it.id == vid }
            if (idx >= 0) {
                pb.playRemote(state.queue, idx, target, playing)
            } else {
                // A song we have not seen in a full state yet: fetch its details later when state arrives.
                return
            }
        } else {
            if (state.playing != playing || kotlin.math.abs(state.positionMs - target) > 1500) {
                pb.applyRemotePosition(target, playing)
            }
        }
    }
}
