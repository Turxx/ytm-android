package com.ytmrs.android.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

enum class HeadphoneKind(val label: String) {
    WIRED("Wired headphones"),
    USB("USB headset"),
    BLUETOOTH("Bluetooth headphones")
}

/** Connected headphones or headset, if any. */
data class HeadphoneInfo(
    val connected: Boolean = false,
    val kind: HeadphoneKind? = null,
    val productName: String = ""
) {
    /** Short label for the UI, e.g. "USB headset · AB13X USB Audio". */
    fun label(): String {
        if (!connected) return ""
        val base = kind?.label ?: "Headphones"
        return if (productName.isBlank()) base else "$base · $productName"
    }
}

/**
 * Finds wired, USB and Bluetooth headphones and watches for plug and unpair
 * changes. Used to give headphones the best available stream and output.
 */
object HeadphoneMonitor {
    fun current(context: Context): HeadphoneInfo {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return HeadphoneInfo()
        val devices = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrDefault(emptyArray())
        val matches = devices.filter { it.isSink && kindOf(it.type) != null }
        if (matches.isEmpty()) return HeadphoneInfo()
        // When two headsets are connected, report the one that plays media.
        val device = activeMediaDevice(am, matches) ?: matches.first()
        val kind = kindOf(device.type) ?: return HeadphoneInfo()
        val name = runCatching { device.productName?.toString() }.getOrNull()
            .orEmpty().trim()
        return HeadphoneInfo(connected = true, kind = kind, productName = name)
    }

    /** The headphone that Android uses for media now, when the version allows it. */
    private fun activeMediaDevice(
        am: AudioManager,
        matches: List<AudioDeviceInfo>
    ): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val active = runCatching { am.getAudioDevicesForAttributes(attrs) }.getOrNull()
            ?: return null
        return active.firstOrNull { a -> matches.any { it.id == a.id } }
    }

    private fun kindOf(type: Int): HeadphoneKind? = when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> HeadphoneKind.WIRED
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE -> HeadphoneKind.USB
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET -> HeadphoneKind.BLUETOOTH
        else -> null
    }

    /** Calls [onChange] on the main thread when audio outputs change. */
    fun listen(context: Context, onChange: (HeadphoneInfo) -> Unit): AutoCloseable {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am == null) {
            onChange(HeadphoneInfo())
            return AutoCloseable {}
        }
        val handler = Handler(Looper.getMainLooper())
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
                onChange(current(context))
            }

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) {
                onChange(current(context))
            }
        }
        runCatching { am.registerAudioDeviceCallback(callback, handler) }
        onChange(current(context))
        return AutoCloseable {
            runCatching { am.unregisterAudioDeviceCallback(callback) }
        }
    }
}
