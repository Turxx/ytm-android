package com.ytmrs.android.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Reads a googlevideo file in bounded byte ranges.
 *
 * YouTube now answers 403 to stream requests that have no Range header or an
 * open-ended `Range: bytes=0-`. This source asks for 512 KiB chunks instead,
 * so playback of audio and video works again.
 */
@UnstableApi
class ChunkedHttpDataSource(private val userAgent: String) : BaseDataSource(/* isNetwork = */ true) {
    private val http get() = sharedHttp

    private var uri: Uri? = null
    private var stream: InputStream? = null
    private var nextByte = 0L
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var totalSize = -1L
    private var eof = false
    private var opened = false

    override fun getUri(): Uri? = uri

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        currentSpec = dataSpec
        uri = dataSpec.uri
        nextByte = dataSpec.position
        bytesRemaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            C.LENGTH_UNSET.toLong()
        } else {
            dataSpec.length
        }
        totalSize = -1L
        eof = false
        opened = true
        if (bytesRemaining == 0L) {
            transferStarted(dataSpec)
            return 0L
        }
        try {
            openChunk(dataSpec)
        } catch (e: IOException) {
            opened = false
            throw e
        }
        transferStarted(dataSpec)
        return bytesRemaining
    }

    private fun openChunk(dataSpec: DataSpec) {
        closeChunk()
        val start = nextByte
        val end = start + CHUNK - 1
        val request = Request.Builder()
            .url(uri.toString())
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=$start-$end")
            .build()
        var lastCode = 0
        var lastMessage = ""
        var lastReason = ""
        var lastHost = ""
        var lastHeaders: Map<String, List<String>> = emptyMap()
        for (attempt in 1..MAX_TRIES) {
            val response = try {
                http.newCall(request).execute()
            } catch (e: IOException) {
                throw IOException("Could not connect: ${e.message}", e)
            }
            val code = response.code
            if (code == 416) {
                response.close()
                eof = true
                return
            }
            if (code == 200 || code == 206) {
                val body = response.body ?: run {
                    response.close()
                    throw IOException("Empty response")
                }
                val input = body.byteStream()
                val contentRange = response.header("Content-Range")
                val total = contentRange?.substringAfterLast('/')?.toLongOrNull()
                if (total != null && total > 0) totalSize = total
                // A server that ignores Range sends the whole file from byte 0.
                if (code == 200 && start > 0) {
                    var skip = start
                    while (skip > 0) {
                        val skipped = input.skip(skip)
                        if (skipped <= 0) {
                            if (input.read() < 0) break
                            skip -= 1
                        } else {
                            skip -= skipped
                        }
                    }
                }
                stream = input
                if (attempt > 1) {
                    android.util.Log.d(
                        "YtmVideo",
                        "stream ok after $attempt tries bytes=$start-$end final=${response.request.url.host}"
                    )
                }
                return
            }
            lastCode = code
            lastMessage = response.message
            lastHeaders = response.headers.toMultimap()
            lastHost = response.request.url.host
            lastReason = runCatching {
                response.body?.string()?.replace('\n', ' ')?.take(120)
            }.getOrNull().orEmpty()
            response.close()
            if (code == 404 || code == 410) break
            // This network uses two internet lines. A stream URL is tied to
            // one line; a pooled connection on the other line gets 403 or a
            // redirect chain that ends badly. Drop pooled connections so the
            // next try opens a fresh one and can land on the right line.
            http.connectionPool.evictAll()
            if (code == 403) {
                if (attempt >= 2) break
                Thread.sleep(60L)
            } else if (attempt < MAX_TRIES) {
                Thread.sleep(120L)
            }
        }
        android.util.Log.w(
            "YtmVideo",
            "stream HTTP $lastCode bytes=$start-$end final=$lastHost body=$lastReason"
        )
        throw HttpDataSource.InvalidResponseCodeException(
            lastCode,
            lastMessage.ifBlank { null },
            null,
            lastHeaders,
            dataSpec,
            ByteArray(0)
        )
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val spec = currentSpec
        while (true) {
            val input = stream
            if (input == null) {
                if (eof) return C.RESULT_END_OF_INPUT
                openChunk(spec ?: throw IOException("Data source is not open"))
                continue
            }
            val want = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
                length
            } else {
                minOf(length.toLong(), bytesRemaining).toInt()
            }
            val read = try {
                input.read(buffer, offset, want)
            } catch (e: IOException) {
                throw IOException("Read failed: ${e.message}", e)
            }
            if (read == -1) {
                closeChunk()
                if (totalSize > 0 && nextByte >= totalSize) {
                    eof = true
                    return C.RESULT_END_OF_INPUT
                }
                continue
            }
            if (read == 0) return 0
            nextByte += read
            if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= read
            bytesTransferred(read)
            return read
        }
    }

    private var currentSpec: DataSpec? = null

    override fun close() {
        currentSpec = null
        closeChunk()
        if (opened) {
            opened = false
            transferEnded()
        }
        uri = null
    }

    private fun closeChunk() {
        runCatching { stream?.close() }
        stream = null
    }

    class Factory(private val userAgent: String) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedHttpDataSource(userAgent)
    }

    companion object {
        private const val CHUNK = 512 * 1024L
        private const val MAX_TRIES = 3

        /** googlevideo may refuse IPv6 clients; use IPv4 when it is there. */
        private val ipv4Dns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val all = Dns.SYSTEM.lookup(hostname)
                val v4 = all.filterIsInstance<Inet4Address>()
                return if (v4.isNotEmpty()) v4 else all
            }
        }

        /** One client for all data sources: no new pool or TLS setup per song. */
        private val sharedHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dns(ipv4Dns)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }
}
