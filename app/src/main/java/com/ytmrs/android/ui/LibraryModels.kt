package com.ytmrs.android.ui

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.local.LocalTrack
import com.ytmrs.android.transfer.ImportedPlaylist
import com.ytmrs.core.Card
import com.ytmrs.core.Target
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track

/** Tabs shown in a Library section page. */
enum class LibTab(val label: String) {
    SONGS("Songs"), PLAYLISTS("Playlists"), ALBUMS("Albums"), ARTISTS("Artists")
}

/** Library pages. The old source dropdown is replaced by separate pages. */
enum class LibSource(val label: String) {
    YOUTUBE("YouTube Music"),
    LOCAL("On this phone"),
    DOWNLOADED("Downloaded")
}

enum class LibrarySortField(val label: String) {
    TITLE("Title"), ARTIST("Artist"), DURATION("Duration")
}

/** Route to a playlist that has its own saved songs (not a YouTube Music card). */
data class LibraryPlaylistRef(
    val kind: String,
    val key: String,
    val title: String
)

/** A playlist in a Library section: saved, local folder or a YouTube Music card. */
data class LibPlaylistEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val thumbs: List<Thumb>,
    val tracks: List<Track>,
    val totalCount: Int,
    val target: Target? = null,
    val ref: LibraryPlaylistRef? = null,
    val importedCreatedAt: Long? = null
)

data class LibAlbumEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val thumbs: List<Thumb>,
    val tracks: List<Track>,
    val target: Target? = null
)

data class LibArtistEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val thumbs: List<Thumb>,
    val tracks: List<Track>,
    val target: Target? = null
)

data class LibrarySectionData(
    val songs: List<Track> = emptyList(),
    val playlists: List<LibPlaylistEntry> = emptyList(),
    val albums: List<LibAlbumEntry> = emptyList(),
    val artists: List<LibArtistEntry> = emptyList()
) {
    fun countFor(tab: LibTab): Int = when (tab) {
        LibTab.SONGS -> songs.size
        LibTab.PLAYLISTS -> playlists.size
        LibTab.ALBUMS -> albums.size
        LibTab.ARTISTS -> artists.size
    }

    /** All songs behind a tab, used by the Play and Shuffle buttons. */
    fun playableFor(tab: LibTab): List<Track> = when (tab) {
        LibTab.SONGS -> songs
        LibTab.PLAYLISTS -> playlists.flatMap { it.tracks }
        LibTab.ALBUMS -> albums.flatMap { it.tracks }
        LibTab.ARTISTS -> artists.flatMap { it.tracks }
    }
}

/** Everything on the phone: local songs, app downloads and saved playlists. */
data class LibraryCatalog(
    val local: List<LocalTrack> = emptyList(),
    val downloads: List<DownloadedTrack> = emptyList(),
    val imported: List<ImportedPlaylist> = emptyList(),
    val downloadBytes: Long = 0L
) {
    /** Short clips under 30 seconds are hidden, as before. */
    val localTracks: List<LocalTrack>
        get() = local.filter { it.durationMs >= 30_000L }
    val localSongTracks: List<Track>
        get() = localTracks.map { LocalLibrary.toTrack(it) }
    val downloadTracks: List<Track>
        get() = downloads.map { it.track }
    val downloadedIds: Set<String>
        get() = downloads.map { it.videoId }.toSet()
}

/** First thumbnail of up to four songs, for cover collages. */
fun coverThumbs(tracks: List<Track>, max: Int = 4): List<Thumb> =
    tracks.asSequence()
        .mapNotNull { t -> t.thumbs.minByOrNull { it.width.toInt() } }
        .take(max)
        .toList()

fun mapLibTab(index: Int): LibraryTab = when (index) {
    0 -> LibraryTab.SONGS
    1 -> LibraryTab.PLAYLISTS
    2 -> LibraryTab.ALBUMS
    else -> LibraryTab.ARTISTS
}

private fun targetKey(target: Target): String = when (target) {
    is Target.Song -> "s:" + target.v1.id
    is Target.Album -> "a:" + target.v1
    is Target.Playlist -> "p:" + target.v1
    is Target.Artist -> "r:" + target.v1
}

private fun ytmTracks(content: LibraryContent?): List<Track> =
    (content as? LibraryContent.Tracks)?.items.orEmpty()

private fun ytmCards(content: LibraryContent?): List<Card> =
    (content as? LibraryContent.Cards)?.items.orEmpty()

/** Saved (imported) playlists that belong to [source], with matching songs only where needed. */
internal fun importedEntriesFor(
    source: LibSource,
    catalog: LibraryCatalog
): List<LibPlaylistEntry> {
    val localIds = catalog.local.map { "local:" + it.key }.toSet()
    val downloaded = catalog.downloadedIds
    return catalog.imported.mapNotNull { p ->
        if (p.tracks.isEmpty()) {
            // A new empty playlist still shows with the saved playlists.
            if (source != LibSource.YOUTUBE) return@mapNotNull null
            return@mapNotNull LibPlaylistEntry(
                key = "imported:${p.createdAt}",
                title = p.name,
                subtitle = "0 songs",
                thumbs = emptyList(),
                tracks = emptyList(),
                totalCount = 0,
                ref = LibraryPlaylistRef("imported", p.createdAt.toString(), p.name),
                importedCreatedAt = p.createdAt
            )
        }
        val matching = when (source) {
            LibSource.LOCAL -> p.tracks.filter { it.id in localIds }
            LibSource.DOWNLOADED -> p.tracks.filter { it.id.removePrefix(DownloadedTrack.PREFIX) in downloaded }
            LibSource.YOUTUBE -> p.tracks
        }
        val filteredSource = source == LibSource.LOCAL || source == LibSource.DOWNLOADED
        if (filteredSource && matching.isEmpty()) return@mapNotNull null
        val total = p.tracks.size
        val subtitle = when {
            source == LibSource.LOCAL && matching.size != total -> "${matching.size} of $total on this phone"
            source == LibSource.DOWNLOADED && matching.size != total -> "${matching.size} of $total downloaded"
            else -> "$total songs"
        }
        LibPlaylistEntry(
            key = "imported:${p.createdAt}",
            title = p.name,
            subtitle = subtitle,
            thumbs = coverThumbs(matching),
            tracks = matching,
            totalCount = total,
            ref = LibraryPlaylistRef("imported", p.createdAt.toString(), p.name),
            importedCreatedAt = p.createdAt
        )
    }
}

/** Imported playlists that belong to [source], ignoring the song filter (for the signed-out banner). */
fun savedPlaylistsFor(source: LibSource, catalog: LibraryCatalog): List<LibPlaylistEntry> =
    importedEntriesFor(source, catalog)

private fun localFolderEntries(catalog: LibraryCatalog): List<LibPlaylistEntry> =
    catalog.localTracks
        .groupBy { it.folder.ifBlank { "Music" } }
        .map { (folder, items) ->
            val tracks = items.map { LocalLibrary.toTrack(it) }
            LibPlaylistEntry(
                key = "folder:$folder",
                title = folder,
                subtitle = "${tracks.size} songs",
                thumbs = coverThumbs(tracks),
                tracks = tracks,
                totalCount = tracks.size,
                ref = LibraryPlaylistRef("folder", folder, folder)
            )
        }

private fun localAlbumEntries(catalog: LibraryCatalog): List<LibAlbumEntry> =
    catalog.localTracks
        .groupBy { it.album.ifBlank { "Unknown album" } + "\u0000" + it.artist.ifBlank { "Unknown artist" } }
        .map { (key, items) ->
            val first = items.first()
            val tracks = items.map { LocalLibrary.toTrack(it) }
            val albumName = first.album.ifBlank { "Unknown album" }
            val artistName = first.artist.ifBlank { "Unknown artist" }
            LibAlbumEntry(
                key = "lalbum:$key",
                title = albumName,
                subtitle = "$artistName · ${tracks.size} songs",
                thumbs = coverThumbs(tracks),
                tracks = tracks
            )
        }

private fun localArtistEntries(catalog: LibraryCatalog): List<LibArtistEntry> =
    catalog.localTracks
        .groupBy { it.artist.ifBlank { "Unknown artist" } }
        .map { (name, items) ->
            val tracks = items.map { LocalLibrary.toTrack(it) }
            LibArtistEntry(
                key = "lartist:$name",
                title = name,
                subtitle = "${tracks.size} songs",
                thumbs = coverThumbs(tracks),
                tracks = tracks
            )
        }

private fun downloadAlbumEntries(catalog: LibraryCatalog): List<LibAlbumEntry> =
    catalog.downloadTracks
        .groupBy { it.album?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown album" }
        .map { (name, tracks) ->
            val artist = tracks.firstOrNull()?.artists?.firstOrNull()?.name.orEmpty()
            LibAlbumEntry(
                key = "dalbum:$name",
                title = name,
                subtitle = listOfNotNull(artist.takeIf { it.isNotBlank() }, "${tracks.size} songs").joinToString(" · "),
                thumbs = coverThumbs(tracks),
                tracks = tracks
            )
        }

private fun downloadArtistEntries(catalog: LibraryCatalog): List<LibArtistEntry> =
    catalog.downloadTracks
        .groupBy { it.artists.firstOrNull()?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown artist" }
        .map { (name, tracks) ->
            LibArtistEntry(
                key = "dartist:$name",
                title = name,
                subtitle = "${tracks.size} songs",
                thumbs = coverThumbs(tracks),
                tracks = tracks
            )
        }

private fun ytmPlaylistEntries(content: LibraryContent?): List<LibPlaylistEntry> =
    ytmCards(content).filter { it.target is Target.Playlist }.map { card ->
        LibPlaylistEntry(
            key = "ytm:" + targetKey(card.target),
            title = card.title,
            subtitle = card.subtitle.ifBlank { "Playlist" },
            thumbs = card.thumbs,
            tracks = emptyList(),
            totalCount = 0,
            target = card.target
        )
    }

private fun ytmAlbumEntries(content: LibraryContent?): List<LibAlbumEntry> =
    ytmCards(content).filter { it.target is Target.Album }.map { card ->
        LibAlbumEntry(
            key = "ytm:" + targetKey(card.target),
            title = card.title,
            subtitle = card.subtitle.ifBlank { "Album" },
            thumbs = card.thumbs,
            tracks = emptyList(),
            target = card.target
        )
    }

private fun ytmArtistEntries(content: LibraryContent?): List<LibArtistEntry> =
    ytmCards(content).filter { it.target is Target.Artist }.map { card ->
        LibArtistEntry(
            key = "ytm:" + targetKey(card.target),
            title = card.title,
            subtitle = card.subtitle.ifBlank { "Artist" },
            thumbs = card.thumbs,
            tracks = emptyList(),
            target = card.target
        )
    }

/** "All downloads" playlist in the Downloaded section. */
private fun allDownloadsEntry(catalog: LibraryCatalog): LibPlaylistEntry {
    val tracks = catalog.downloadTracks
    return LibPlaylistEntry(
        key = "downloads:all",
        title = "All downloads",
        subtitle = "${tracks.size} songs",
        thumbs = coverThumbs(tracks),
        tracks = tracks,
        totalCount = tracks.size,
        ref = LibraryPlaylistRef("downloads", "all", "All downloads")
    )
}

/**
 * Build a Library section from the catalog and the current YouTube Music
 * content (only one YTM tab is loaded at a time, the same as before).
 */
fun buildLibrarySection(
    source: LibSource,
    catalog: LibraryCatalog,
    ytm: LibraryContent?
): LibrarySectionData {
    val ytmSongList = ytmTracks(ytm)
    val songs = when (source) {
        LibSource.YOUTUBE -> ytmSongList
        LibSource.LOCAL -> catalog.localSongTracks
        LibSource.DOWNLOADED -> catalog.downloadTracks
    }
    val playlists = when (source) {
        LibSource.YOUTUBE -> importedEntriesFor(source, catalog) + ytmPlaylistEntries(ytm)
        LibSource.LOCAL -> localFolderEntries(catalog) + importedEntriesFor(source, catalog)
        LibSource.DOWNLOADED -> listOfNotNull(allDownloadsEntry(catalog).takeIf { it.tracks.isNotEmpty() }) +
            importedEntriesFor(source, catalog)
    }
    val albums = when (source) {
        LibSource.YOUTUBE -> ytmAlbumEntries(ytm)
        LibSource.LOCAL -> localAlbumEntries(catalog)
        LibSource.DOWNLOADED -> downloadAlbumEntries(catalog)
    }
    val artists = when (source) {
        LibSource.YOUTUBE -> ytmArtistEntries(ytm)
        LibSource.LOCAL -> localArtistEntries(catalog)
        LibSource.DOWNLOADED -> downloadArtistEntries(catalog)
    }
    return LibrarySectionData(songs, playlists, albums, artists)
}

internal fun sortTracks(tracks: List<Track>, field: LibrarySortField, asc: Boolean): List<Track> {
    val comparator = when (field) {
        LibrarySortField.TITLE -> compareBy<Track> { it.title.lowercase() }
        LibrarySortField.ARTIST -> compareBy<Track> { t -> t.artists.joinToString(", ") { it.name }.lowercase() }
        LibrarySortField.DURATION -> compareBy<Track> { it.duration?.toLong() ?: 0L }
    }
    val ordered = tracks.sortedWith(comparator)
    return if (asc) ordered else ordered.reversed()
}

private fun <T> sortEntries(
    list: List<T>,
    field: LibrarySortField,
    asc: Boolean,
    title: (T) -> String,
    artist: (T) -> String,
    duration: (T) -> Long
): List<T> {
    val comparator = when (field) {
        LibrarySortField.TITLE -> compareBy<T> { title(it).lowercase() }
        LibrarySortField.ARTIST -> compareBy<T> { artist(it).lowercase() }
        LibrarySortField.DURATION -> compareBy<T> { duration(it) }
    }
    val ordered = list.sortedWith(comparator)
    return if (asc) ordered else ordered.reversed()
}

/** Sort the songs or the entries of one tab. */
fun sortLibrarySection(
    data: LibrarySectionData,
    tab: LibTab,
    field: LibrarySortField,
    asc: Boolean
): LibrarySectionData = when (tab) {
    LibTab.SONGS -> data.copy(songs = sortTracks(data.songs, field, asc))
    LibTab.PLAYLISTS -> data.copy(
        playlists = sortEntries(
            data.playlists, field, asc,
            title = { it.title },
            artist = { it.subtitle },
            duration = { p -> p.tracks.sumOf { it.duration?.toLong() ?: 0L } }
        )
    )
    LibTab.ALBUMS -> data.copy(
        albums = sortEntries(
            data.albums, field, asc,
            title = { it.title },
            artist = { it.subtitle },
            duration = { a -> a.tracks.sumOf { it.duration?.toLong() ?: 0L } }
        )
    )
    LibTab.ARTISTS -> data.copy(
        artists = sortEntries(
            data.artists, field, asc,
            title = { it.title },
            artist = { it.subtitle },
            duration = { a -> a.tracks.sumOf { it.duration?.toLong() ?: 0L } }
        )
    )
}

/** Search the active tab. */
fun filterLibrarySection(data: LibrarySectionData, tab: LibTab, query: String): LibrarySectionData {
    val q = query.trim()
    if (q.isBlank()) return data
    fun match(text: String) = text.contains(q, true)
    return when (tab) {
        LibTab.SONGS -> data.copy(
            songs = data.songs.filter { t ->
                match(t.title) || t.artists.any { a -> match(a.name) } || match(t.album?.name.orEmpty())
            }
        )
        LibTab.PLAYLISTS -> data.copy(
            playlists = data.playlists.filter { p ->
                match(p.title) || p.tracks.any { t -> match(t.title) || t.artists.any { a -> match(a.name) } }
            }
        )
        LibTab.ALBUMS -> data.copy(
            albums = data.albums.filter { a ->
                match(a.title) || match(a.subtitle) ||
                    a.tracks.any { t -> match(t.title) || t.artists.any { x -> match(x.name) } }
            }
        )
        LibTab.ARTISTS -> data.copy(
            artists = data.artists.filter { a -> match(a.title) || match(a.subtitle) }
        )
    }
}

/** Tab, sort field and sort order saved per Library page and tab. */
internal object LibraryPrefs {
    private const val PREFS = "ytm_library_ui"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadTab(context: Context, source: LibSource): Int =
        prefs(context).getInt("tab_${source.name}", 0).coerceIn(0, LibTab.values().size - 1)

    fun saveTab(context: Context, source: LibSource, value: Int) =
        prefs(context).edit().putInt("tab_${source.name}", value).apply()

    fun loadSortField(context: Context, source: LibSource, tab: LibTab): LibrarySortField {
        val raw = prefs(context).getString("sortField_${source.name}_${tab.name}", null)
            ?: return LibrarySortField.TITLE
        return runCatching { LibrarySortField.valueOf(raw) }.getOrDefault(LibrarySortField.TITLE)
    }

    fun saveSortField(context: Context, source: LibSource, tab: LibTab, value: LibrarySortField) =
        prefs(context).edit().putString("sortField_${source.name}_${tab.name}", value.name).apply()

    fun loadSortAsc(context: Context, source: LibSource, tab: LibTab): Boolean =
        prefs(context).getBoolean("sortAsc_${source.name}_${tab.name}", true)

    fun saveSortAsc(context: Context, source: LibSource, tab: LibTab, value: Boolean) =
        prefs(context).edit().putBoolean("sortAsc_${source.name}_${tab.name}", value).apply()
}

/** Scroll positions kept while the app is open, per page and tab. */
object LibraryScrollMemory {
    private val lists = mutableMapOf<String, LazyListState>()
    private val grids = mutableMapOf<String, LazyGridState>()

    fun list(source: LibSource, tab: LibTab): LazyListState =
        lists.getOrPut("${source.name}:${tab.name}") { LazyListState() }

    fun grid(source: LibSource, tab: LibTab): LazyGridState =
        grids.getOrPut("grid:${source.name}:${tab.name}") { LazyGridState() }

    fun detail(key: String): LazyListState =
        lists.getOrPut("detail:$key") { LazyListState() }
}
