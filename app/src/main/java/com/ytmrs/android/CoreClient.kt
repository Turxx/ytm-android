package com.ytmrs.android

import android.content.Context
import com.ytmrs.core.YtmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Holds the single Rust core client for the whole app process. */
object CoreClient {
    @Volatile
    private var instance: YtmClient? = null

    fun init(context: Context) {
        AccountStore.init(context)
        if (instance != null) return
        synchronized(this) {
            if (instance == null) {
                val dir = File(context.filesDir, "core").apply { mkdirs() }
                instance = YtmClient(dir.absolutePath)
            }
        }
    }

    val ytm: YtmClient
        get() = instance ?: error("CoreClient is not initialized")

    /**
     * Run a suspend core call on the IO dispatcher. UniFFI's async bridge can
     * resume inline on the calling thread; running on IO keeps the main thread
     * free and keeps resumption queued, so a fast answer cannot re-enter the
     * Rust future while its lock is held.
     */
    suspend fun <T> io(block: suspend YtmClient.() -> T): T =
        withContext(Dispatchers.IO) { ytm.block() }

    /**
     * Store the core's current cookie header when YouTube rotated it.
     * Call after signed-in work. Never logs the value.
     */
    fun persistSession() {
        val cookie = runCatching { ytm.sessionCookie() }.getOrNull()
        if (cookie != null) AccountStore.save(cookie)
    }
}
