package com.ytmrs.android.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ytmrs.android.playback.PlaybackManager
import kotlin.math.roundToInt

enum class OutputKind { PHONE, BLUETOOTH, WIRED, USB }

data class OutputRoute(val name: String, val kind: OutputKind)

/** Outputs that actually exist on this phone right now (speaker, Bluetooth, wired, USB). */
@Composable
fun rememberOutputRoutes(): List<OutputRoute> {
    val context = LocalContext.current
    val am = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    fun scan(): List<OutputRoute> {
        val phoneName = Build.MODEL.trim().replaceFirstChar { it.uppercase() }.ifBlank { "This phone" }
        val out = mutableListOf(OutputRoute(phoneName, OutputKind.PHONE))
        val devices = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { d ->
                when (d.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_LINE_ANALOG,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
                    else -> false
                }
            }
        }.getOrDefault(emptyList())
        for (d in devices) {
            val name = runCatching { d.productName?.toString() }.getOrNull().orEmpty().trim()
                .ifBlank {
                    when (d.type) {
                        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth device"
                        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB audio"
                        else -> "Headphones"
                    }
                }
            val kind = when (d.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> OutputKind.BLUETOOTH
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE -> OutputKind.USB
                else -> OutputKind.WIRED
            }
            if (out.none { it.name == name && it.kind == kind }) out.add(OutputRoute(name, kind))
        }
        return out
    }

    var routes by remember { mutableStateOf(scan()) }
    DisposableEffect(am) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
                routes = scan()
            }

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) {
                routes = scan()
            }
        }
        runCatching { am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { am.unregisterAudioDeviceCallback(callback) } }
    }
    return routes
}

data class MediaVolumeState(val level: Int, val max: Int, val set: (Int) -> Unit)

/** System media volume, kept in sync with the phone volume keys. */
@Composable
fun rememberMediaVolume(): MediaVolumeState {
    val context = LocalContext.current
    val am = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var level by remember { mutableIntStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var max by remember { mutableIntStateOf(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)) }
    DisposableEffect(am) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                level = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return MediaVolumeState(level, max) { v ->
        val target = v.coerceIn(0, max)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
        level = target
    }
}

/** Thin volume bar with low and high speaker icons, bound to system media volume. */
@Composable
fun VolumeBar(volume: MediaVolumeState, modifier: Modifier = Modifier, tint: Color = Color.White) {
    val fraction = (volume.level.toFloat() / volume.max.coerceAtLeast(1)).coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (volume.level == 0) Icons.Rounded.VolumeMute else Icons.Rounded.VolumeDown,
            contentDescription = null,
            tint = tint.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .pointerInput(volume.max) {
                    fun update(x: Float) {
                        val f = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        volume.set((f * volume.max).roundToInt())
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        dragging = true
                        update(down.position.x)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            update(change.position.x)
                            change.consume()
                            if (!change.pressed) break
                        }
                        dragging = false
                    }
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cy = size.height / 2f
                val h = if (dragging) 7.dp.toPx() else 4.dp.toPx()
                val r = h / 2f
                drawRoundRect(
                    color = tint.copy(alpha = 0.24f),
                    topLeft = Offset(0f, cy - r),
                    size = Size(size.width, h),
                    cornerRadius = CornerRadius(r, r)
                )
                val w = size.width * fraction
                if (w > 0f) {
                    drawRoundRect(
                        color = tint.copy(alpha = 0.9f),
                        topLeft = Offset(0f, cy - r),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = Icons.Rounded.VolumeUp,
            contentDescription = null,
            tint = tint.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun outputIcon(kind: OutputKind): ImageVector = when (kind) {
    OutputKind.PHONE -> Icons.Rounded.Smartphone
    OutputKind.BLUETOOTH -> Icons.Rounded.Bluetooth
    OutputKind.WIRED -> Icons.Rounded.Headphones
    OutputKind.USB -> Icons.Rounded.Headset
}

/**
 * Audio output sheet with only real rows: this phone, connected Bluetooth or
 * wired devices, system volume and the real audio pipeline format. The Cast
 * row is hidden because this app has no Cast support.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputSheet(playback: PlaybackManager, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val routes = rememberOutputRoutes()
    val volume = rememberMediaVolume()
    val state = playback.state
    val info = state.audioInfo.ifBlank { "16-bit PCM" }
    var expandPipeline by remember { mutableStateOf(false) }
    val activeExternal = routes.firstOrNull { it.kind != OutputKind.PHONE }
    val glass = isGlassTheme()
    val album = LocalAlbumColors.current
    val dark = if (glass) album.gradientBottom else Color(0xFF23231D)
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.35f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(
                    if (glass) androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            album.gradientTop.copy(alpha = 0.94f),
                            album.gradientMid.copy(alpha = 0.94f),
                            album.gradientBottom.copy(alpha = 0.97f)
                        )
                    ) else androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(dark.copy(alpha = 0.97f), dark.copy(alpha = 0.97f))
                    )
                )
                .then(
                    if (glass) Modifier.border(
                        1.dp,
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.08f))
                        ),
                        sheetShape
                    ) else Modifier
                )
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 8.dp)
                .navigationBarsPadding()
        ) {
            Text(
                text = "Audio output",
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
            )
            for (route in routes) {
                val active = if (route.kind == OutputKind.PHONE) {
                    activeExternal == null
                } else {
                    route.name == activeExternal?.name
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = outputIcon(route.kind),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = route.name,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            if (active) {
                                Text(
                                    text = "Playing here",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 12.sp
                                )
                            } else if (route.kind == OutputKind.PHONE) {
                                Text(
                                    text = "This phone",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 12.sp
                                )
                            }
                        }
                        if (active) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Active output",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // Cast row is intentionally not shown: this app cannot cast.

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                VolumeBar(
                    volume = volume,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    tint = Color.White
                )
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.08f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandPipeline = !expandPipeline }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Audio Pipeline",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = info,
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                maxLines = 2
                            )
                        }
                        Icon(
                            imageVector = if (expandPipeline) Icons.Rounded.KeyboardArrowUp
                            else Icons.Rounded.KeyboardArrowRight,
                            contentDescription = if (expandPipeline) "Hide audio details" else "Show audio details",
                            tint = Color.White.copy(alpha = 0.75f)
                        )
                    }
                    if (expandPipeline) {
                        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Output: 16-bit PCM",
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Source stream: ${state.audioInfo.ifBlank { "Not known yet" }}",
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Decoder: Media3 ExoPlayer",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
