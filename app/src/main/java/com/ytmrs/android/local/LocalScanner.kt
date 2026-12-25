package com.ytmrs.android.local

import android.content.ContentUris
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Finds music on the phone (MediaStore) and in folders the user picked (SAF),
 * reads tags with MediaMetadataRetriever and codec/bitrate with MediaExtractor.
 */
object LocalScanner {
    private val audioExt = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "mka")

    private data class SourceFile(
        val key: String,
        val uri: Uri,
        val folder: String,
        val addedAt: Long,
        val name: String? = null,
        val msTitle: String? = null,
        val msArtist: String? = null,
        val msDurationMs: Long = 0L
    )

    suspend fun scan(context: Context) {
        if (LocalLibrary.scanning) return
        withContext(Dispatchers.Main.immediate) { LocalLibrary.beginScan() }
        try {
            val result = withContext(Dispatchers.IO) { doScan(context.applicationContext) }
            withContext(Dispatchers.Main.immediate) {
                LocalLibrary.refresh(context)
                LocalLibrary.finishScan(result)
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main.immediate) {
                // Keep the songs found so far and show the reason.
                LocalLibrary.refresh(context)
                LocalLibrary.finishScan(e.message ?: "Scan failed")
            }
        }
    }

    private suspend fun doScan(context: Context): String {
        val dao = LocalDb.get(context).tracks()
        val existing = dao.allWithMissing()
        val existingKeys = existing.map { it.key }.toSet()

        val mediaStore = mediaStoreFiles(context)
        val sources = mutableListOf<SourceFile>()
        if (mediaStore != null) sources += mediaStore
        for (tree in LocalLibrary.trees(context)) {
            val uri = runCatching { Uri.parse(tree) }.getOrNull() ?: continue
            runCatching { walkTree(context, uri, sources) }
        }
        for (file in LocalLibrary.files(context)) {
            val uri = runCatching { Uri.parse(file) }.getOrNull() ?: continue
            val doc = runCatching { DocumentFile.fromSingleUri(context, uri) }.getOrNull()
            val name = doc?.name ?: uri.lastPathSegment ?: "Audio"
            if (doc != null && !doc.exists()) continue
            sources.add(
                SourceFile(
                    key = "saf:$uri",
                    uri = uri,
                    folder = "Imported music",
                    addedAt = runCatching { doc?.lastModified() ?: 0L }.getOrDefault(0L),
                    name = name
                )
            )
        }
        if (mediaStore == null && sources.isEmpty()) {
            return "Allow music access to scan"
        }
        val sourceKeys = sources.map { it.key }.toSet()

        val dupKeys = existing.map { dupKey(it.title, it.artist, it.durationMs) }.toMutableSet()
        val presentKeys = mutableListOf<String>()
        for (item in existing) {
            if (item.key in sourceKeys) presentKeys += item.key
        }

        withContext(Dispatchers.Main.immediate) { LocalLibrary.setProgress(0, sources.size) }
        dao.markAllMissing()

        var done = 0
        for (source in sources) {
            done++
            if (done % 5 == 0 || done == sources.size) {
                withContext(Dispatchers.Main.immediate) {
                    LocalLibrary.setProgress(done, sources.size)
                }
            }
            val track = readTrack(context, source)
            val dk = dupKey(track.title, track.artist, track.durationMs)
            if (track.key !in existingKeys && dk in dupKeys) {
                // A copy of a song that is already in the library.
                continue
            }
            dao.upsert(track)
            dupKeys += dk
            presentKeys += track.key
        }
        for (chunk in presentKeys.distinct().chunked(400)) {
            dao.markPresent(chunk)
        }
        dao.pruneMissing()
        return "Scan done · ${dao.count()} songs"
    }

    private fun dupKey(title: String, artist: String, durationMs: Long): String {
        fun norm(value: String) = value.lowercase().filter { it.isLetterOrDigit() }
        return "${norm(title)}|${norm(artist)}|${durationMs / 2000L}"
    }

    private fun readTrack(context: Context, source: SourceFile): LocalTrack {
        var title = ""
        var artist = ""
        var album = ""
        var albumArtist = ""
        var year: Int? = null
        var trackNumber: Int? = null
        var durationMs = 0L
        var artPath: String? = null
        var retrieverBitrate = 0

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, source.uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty()
            year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.substringBefore('-')?.trim()?.toIntOrNull()
            trackNumber = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                ?.substringBefore('/')?.trim()?.toIntOrNull()
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            retrieverBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0
            if (title.isBlank()) title = source.msTitle.orEmpty()
            if (artist.isBlank()) artist = source.msArtist.orEmpty()
            if (durationMs <= 0L) durationMs = source.msDurationMs
            val art = retriever.embeddedPicture
            if (art != null && art.isNotEmpty()) {
                val dir = File(context.filesDir, "local_art").apply { mkdirs() }
                val file = File(dir, Integer.toHexString(source.key.hashCode()) + ".jpg")
                runCatching {
                    file.writeBytes(art)
                    artPath = file.absolutePath
                }
            }
        } catch (_: Exception) {
            // Broken file or no read access: fall back to the file name below.
        } finally {
            runCatching { retriever.release() }
        }
        if (title.isBlank()) title = source.msTitle.orEmpty()
        if (artist.isBlank()) artist = source.msArtist.orEmpty()
        if (durationMs <= 0L) durationMs = source.msDurationMs

        var codec = ""
        var bitrate = 0
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, source.uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    codec = codecName(mime)
                    bitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        format.getInteger(MediaFormat.KEY_BIT_RATE)
                    } else {
                        0
                    }
                    break
                }
            }
        } catch (_: Exception) {
            // Codec is optional. The song still imports.
        } finally {
            runCatching { extractor.release() }
        }
        if (bitrate <= 0) bitrate = retrieverBitrate

        val fallback = (source.name ?: source.uri.lastPathSegment)
            ?.substringAfterLast('/')
            ?.substringBeforeLast('.')
            ?.ifBlank { null }
            ?: "Unknown song"

        return LocalTrack(
            key = source.key,
            uri = source.uri.toString(),
            title = title.ifBlank { fallback },
            artist = artist.ifBlank { "Unknown artist" },
            album = album.ifBlank { "Unknown album" },
            albumArtist = albumArtist,
            year = year,
            trackNumber = trackNumber,
            durationMs = durationMs,
            bitrate = bitrate,
            codec = codec,
            artPath = artPath,
            folder = source.folder,
            addedAt = source.addedAt,
            missing = false
        )
    }

    private fun codecName(mime: String): String = when (mime.lowercase()) {
        "audio/mpeg" -> "MP3"
        "audio/mp4", "audio/mp4a-latm", "audio/aac", "audio/x-aac" -> "AAC"
        "audio/flac", "audio/x-flac" -> "FLAC"
        "audio/ogg" -> "OGG"
        "audio/opus" -> "OPUS"
        "audio/wav", "audio/x-wav" -> "WAV"
        "audio/x-ms-wma" -> "WMA"
        else -> mime.substringAfter('/').uppercase()
    }

    private fun mediaStoreFiles(context: Context): List<SourceFile>? {
        val out = mutableListOf<SourceFile>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
        // Include audio files that the system does not mark as music, for
        // example files from chat apps or downloads.
        val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR " +
            "${MediaStore.Audio.Media.MIME_TYPE} LIKE 'audio/%')"
        return try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                fun text(col: Int): String? {
                    if (col < 0 || cursor.isNull(col)) return null
                    return cursor.getString(col)
                        ?.trim()
                        ?.takeUnless { it.isEmpty() || it.equals(MediaStore.UNKNOWN_STRING, true) }
                }
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "audio"
                    val msDuration = if (durationCol >= 0 && !cursor.isNull(durationCol)) {
                        cursor.getLong(durationCol)
                    } else {
                        0L
                    }
                    out.add(
                        SourceFile(
                            key = "ms:$id",
                            uri = ContentUris.withAppendedId(collection, id),
                            folder = "Phone storage",
                            addedAt = cursor.getLong(dateCol) * 1000L,
                            name = name,
                            msTitle = text(titleCol),
                            msArtist = text(artistCol),
                            msDurationMs = msDuration
                        )
                    )
                }
            }
            out
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun walkTree(context: Context, treeUri: Uri, out: MutableList<SourceFile>) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return
        val rootName = root.name ?: "Folder"
        fun walk(dir: DocumentFile, folder: String, depth: Int) {
            if (depth > 12) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    walk(child, "$folder/${child.name ?: "Folder"}", depth + 1)
                } else if (child.isFile) {
                    val name = child.name ?: continue
                    val type = child.type
                    if (!isAudioName(name) && type?.startsWith("audio/") != true) continue
                    out.add(
                        SourceFile(
                            key = "saf:" + child.uri,
                            uri = child.uri,
                            folder = folder,
                            addedAt = child.lastModified(),
                            name = name
                        )
                    )
                }
            }
        }
        walk(root, rootName, 0)
    }

    private fun isAudioName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in audioExt
    }
}
