package com.ytmrs.android.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytmrs.android.AccountStore
import com.ytmrs.android.CoreClient
import com.ytmrs.android.HomeRegions
import com.ytmrs.android.HomeSuggestions
import com.ytmrs.android.LibraryCache
import com.ytmrs.android.NetworkStatus
import com.ytmrs.android.RecentStore
import com.ytmrs.android.Region
import com.ytmrs.android.Trending
import com.ytmrs.core.Account
import com.ytmrs.core.Card
import com.ytmrs.core.Chip
import com.ytmrs.core.HomePage
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.SearchLead
import com.ytmrs.core.SearchPage
import com.ytmrs.core.Shelf
import com.ytmrs.core.Suggestions
import com.ytmrs.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
    data class Failed(val message: String) : LoadState<Nothing>
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext
    var state by mutableStateOf<LoadState<HomePage>>(LoadState.Loading)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var region by mutableStateOf(HomeRegions.region(context))
        private set
    var regionalShelves by mutableStateOf<List<Shelf>>(emptyList())
        private set
    var regionalLoading by mutableStateOf(false)
        private set
    var trendingShelves by mutableStateOf<List<Shelf>>(emptyList())
        private set
    var trendingLoading by mutableStateOf(false)
        private set
    var suggestedShelf by mutableStateOf<Shelf?>(null)
        private set
    var suggestedLoading by mutableStateOf(false)
        private set
    var recents by mutableStateOf(RecentStore.load(context))
        private set

    private var selectedChip: String? = null
    private var job: Job? = null
    private var regionJob: Job? = null
    private var trendingJob: Job? = null
    private var suggestedJob: Job? = null
    /** Whether the current feed was loaded signed in. */
    private var loadedSignedIn: Boolean? = null

    init {
        load()
        loadRegion(region)
        loadTrending(region, force = false, clear = true)
        loadSuggested()
    }

    private fun loadSuggested() {
        suggestedJob?.cancel()
        suggestedLoading = true
        suggestedJob = viewModelScope.launch {
            val shelf = try {
                HomeSuggestions.load(context)
            } catch (_: Exception) {
                null
            }
            if (shelf != null) suggestedShelf = shelf
            suggestedLoading = false
        }
    }

    fun refreshRecents() {
        recents = RecentStore.load(context)
    }

    fun selectRegion(next: Region) {
        if (next.id == region.id) return
        region = next
        HomeRegions.select(context, next)
        loadRegion(next)
        loadTrending(next, force = false, clear = true)
    }

    private fun loadTrending(target: Region, force: Boolean, clear: Boolean) {
        trendingJob?.cancel()
        trendingLoading = true
        val titles = listOf("Trending worldwide", "Trending in India", target.trendingTitle)
        val partial = arrayOfNulls<Shelf>(titles.size)
        if (!clear) {
            for (i in titles.indices) {
                partial[i] = trendingShelves.firstOrNull { it.title == titles[i] }
            }
        }
        if (clear) trendingShelves = emptyList()
        trendingJob = viewModelScope.launch {
            try {
                Trending.load(context, target, force) { index, shelf ->
                    if (region.id == target.id && index in partial.indices) {
                        partial[index] = shelf
                        trendingShelves = partial.filterNotNull()
                    }
                }
            } catch (_: Exception) {
                // Keep the shelves already shown.
            }
            if (region.id == target.id) {
                val done = partial.filterNotNull()
                if (done.isNotEmpty() || trendingShelves.isEmpty()) {
                    trendingShelves = done
                }
                trendingLoading = false
            }
        }
    }

    private fun loadRegion(target: Region) {
        regionJob?.cancel()
        regionalLoading = true
        regionalShelves = emptyList()
        regionJob = viewModelScope.launch {
            val shelves = try {
                HomeRegions.loadShelves(target)
            } catch (_: Exception) {
                emptyList()
            }
            if (region.id == target.id) {
                regionalShelves = shelves
                regionalLoading = false
            }
        }
    }

    fun load(params: String? = null) {
        selectedChip = params
        loadedSignedIn = CoreClient.ytm.signedIn()
        job?.cancel()
        state = LoadState.Loading
        job = viewModelScope.launch {
            state = try {
                val page = CoreClient.io { home(params) }
                CoreClient.persistSession()
                LoadState.Ready(page)
            } catch (e: Exception) {
                LoadState.Failed(e.message ?: "Could not load Home")
            }
            refreshing = false
        }
    }

    fun refresh() {
        refreshRecents()
        refreshing = true
        loadRegion(region)
        loadTrending(region, force = true, clear = false)
        loadSuggested()
        load(selectedChip)
    }

    /** Reload only when sign-in changed since the feed was loaded. */
    fun onAccountChanged() {
        if (loadedSignedIn != CoreClient.ytm.signedIn()) refresh()
    }

    fun onChip(chip: Chip) {
        load(if (chip.selected) null else chip.params)
    }

    fun loadMore() {
        val page = (state as? LoadState.Ready)?.value ?: return
        val token = page.continuation ?: return
        if (loadingMore) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val more = CoreClient.io { homeMore(token) }
                val current = (state as? LoadState.Ready)?.value ?: page
                state = LoadState.Ready(
                    current.copy(
                        shelves = current.shelves + more.shelves,
                        continuation = more.continuation
                    )
                )
            } catch (_: Exception) {
                // Keep the shelves already loaded.
            } finally {
                loadingMore = false
            }
        }
    }
}

enum class SearchTab(val label: String, val filter: SearchFilter?) {
    ALL("All", null),
    SONGS("Songs", SearchFilter.SONGS),
    ALBUMS("Albums", SearchFilter.ALBUMS),
    ARTISTS("Artists", SearchFilter.ARTISTS),
    PLAYLISTS("Playlists", SearchFilter.PLAYLISTS),
    COMMUNITY("Community", SearchFilter.COMMUNITY),
    VIDEOS("Videos", SearchFilter.VIDEOS);

    val showsTracks: Boolean
        get() = this == SONGS || this == VIDEOS
}

data class SearchUi(
    val lead: SearchLead? = null,
    val tracks: List<Track> = emptyList(),
    val cards: List<Card> = emptyList(),
    val continuation: String? = null,
    val currentFilter: SearchFilter? = null
)

class SearchViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext
    var query by mutableStateOf("")
        private set
    var submittedQuery by mutableStateOf("")
        private set
    var suggestions by mutableStateOf<Suggestions?>(null)
        private set
    var showSuggestions by mutableStateOf(false)
        private set
    var tab by mutableStateOf(SearchTab.ALL)
        private set
    var state by mutableStateOf<LoadState<SearchUi>>(LoadState.Ready(SearchUi()))
        private set
    var loadingMore by mutableStateOf(false)
        private set

    private var suggestJob: Job? = null
    private var searchJob: Job? = null

    init {
        // Show the last search results again after the app starts.
        SearchStore.load(context)?.let { saved ->
            query = saved.query
            submittedQuery = saved.submittedQuery
            tab = SearchTab.values().getOrElse(saved.tabIndex) { SearchTab.ALL }
            state = LoadState.Ready(saved.ui)
        }
    }

    private fun saveState() {
        val ui = (state as? LoadState.Ready)?.value ?: return
        if (submittedQuery.isBlank()) return
        SearchStore.save(context, query, submittedQuery, tab.ordinal, ui)
    }

    fun onQueryChange(text: String) {
        // The keyboard can send the same text again. Keep the shown results.
        if (text == query) return
        query = text
        suggestJob?.cancel()
        if (text.isBlank() || text.trim() == submittedQuery) {
            suggestions = null
            showSuggestions = false
            return
        }
        suggestJob = viewModelScope.launch {
            delay(250)
            try {
                val result = CoreClient.io { suggestions(text) }
                if (query == text && text.trim() != submittedQuery) {
                    suggestions = result
                    showSuggestions = true
                }
            } catch (_: Exception) {
                // Suggestions are optional; keep typing quiet.
            }
        }
    }

    fun clearQuery() {
        suggestJob?.cancel()
        query = ""
        suggestions = null
        showSuggestions = false
    }

    fun dismissSuggestions() {
        showSuggestions = false
    }

    fun submit(text: String = query) {
        val q = text.trim()
        if (q.isEmpty()) return
        suggestJob?.cancel()
        query = q
        suggestions = null
        showSuggestions = false
        submittedQuery = q
        tab = SearchTab.ALL
        SearchStore.clear(context)
        loadTab()
    }

    fun selectTab(next: SearchTab) {
        if (next == tab) return
        tab = next
        loadTab()
    }

    fun retry() = loadTab()

    private fun loadTab() {
        val q = submittedQuery
        val nextTab = tab
        searchJob?.cancel()
        state = LoadState.Loading
        searchJob = viewModelScope.launch {
            state = try {
                if (nextTab == SearchTab.ALL) {
                    coroutineScope {
                        val leadDeferred = async { CoreClient.io { searchLead(q) } }
                        val songsDeferred = async {
                            CoreClient.io { search(q, SearchFilter.SONGS) }
                        }
                        val lead = leadDeferred.await()
                        val songs: SearchPage = songsDeferred.await()
                        LoadState.Ready(
                            SearchUi(
                                lead = lead,
                                tracks = songs.tracks,
                                continuation = songs.continuation,
                                currentFilter = SearchFilter.SONGS
                            )
                        )
                    }
                } else {
                    val filter = nextTab.filter!!
                    val page = CoreClient.io { search(q, filter) }
                    LoadState.Ready(
                        SearchUi(
                            tracks = page.tracks,
                            cards = page.cards,
                            continuation = page.continuation,
                            currentFilter = filter
                        )
                    )
                }
            } catch (e: Exception) {
                LoadState.Failed(e.message ?: "Search failed")
            }
            if (state is LoadState.Ready) saveState()
        }
    }

    fun loadMore() {
        val ui = (state as? LoadState.Ready)?.value ?: return
        val token = ui.continuation ?: return
        val filter = ui.currentFilter ?: return
        if (loadingMore) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val page = CoreClient.io { searchMore(token, filter) }
                val current = (state as? LoadState.Ready)?.value ?: ui
                state = LoadState.Ready(
                    current.copy(
                        tracks = current.tracks + page.tracks,
                        cards = current.cards + page.cards,
                        continuation = page.continuation
                    )
                )
                saveState()
            } catch (_: Exception) {
                // Keep what is already shown.
            } finally {
                loadingMore = false
            }
        }
    }
}

data class AccountUi(
    val restored: Boolean = false,
    val signedIn: Boolean = false,
    val account: Account? = null,
    val busy: Boolean = false,
    val needsReconnect: Boolean = false
)

class AccountViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext
    var state by mutableStateOf(AccountUi())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** Changes on every finished restore, sign-in and sign-out. */
    var revision by mutableIntStateOf(0)
        private set

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var validating = false

    init {
        restore()
        registerNetwork()
    }

    private fun registerNetwork() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                viewModelScope.launch { validate() }
            }
        }
        networkCallback = callback
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    override fun onCleared() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        networkCallback?.let { runCatching { cm?.unregisterNetworkCallback(it) } }
        networkCallback = null
        super.onCleared()
    }

    /** Load the saved session from disk first. Validate only when online. */
    private fun restore() {
        val session = AccountStore.loadSession()
        if (session == null) {
            state = AccountUi(restored = true)
            revision++
            return
        }
        // Restore the full session in the core at once, without a network check.
        runCatching {
            CoreClient.ytm.restoreSession(
                session.cookie,
                session.index.toUInt(),
                session.pageId,
                session.visitorData
            )
        }
        val cached = AccountStore.loadProfile()
        state = AccountUi(restored = true, signedIn = true, account = cached)
        revision++
        if (NetworkStatus.isOnline(context)) validate() else {
            // Offline: keep the signed-in state; the network callback validates later.
        }
    }

    private fun validate() {
        val cookie = AccountStore.load() ?: return
        if (validating || !NetworkStatus.isOnline(context)) return
        validating = true
        viewModelScope.launch {
            try {
                val account = CoreClient.io { signIn(cookie) }
                CoreClient.persistSession()
                AccountStore.saveProfile(account)
                state = AccountUi(
                    restored = true,
                    signedIn = true,
                    account = account,
                    needsReconnect = false
                )
            } catch (e: Exception) {
                // Never clear the saved session here. Offline, timeouts, DNS,
                // 5xx and 429 are temporary. Only a clear server rejection asks
                // the user to reconnect, and even then local data is kept.
                if (definiteAuthRejection(e.message)) {
                    state = state.copy(restored = true, signedIn = true, needsReconnect = true)
                    message = "Your YouTube sign-in needs to be renewed. Tap Reconnect."
                } else {
                    state = state.copy(restored = true, signedIn = true)
                }
            } finally {
                validating = false
                revision++
            }
        }
    }

    /** Check the cookie captured by the sign-in WebView and keep the session. */
    fun signIn(cookie: String) {
        if (state.busy) return
        if (!NetworkStatus.isOnline(context)) {
            message = "A connection is needed to sign in."
            return
        }
        state = state.copy(busy = true)
        viewModelScope.launch {
            try {
                val account = CoreClient.io { signIn(cookie) }
                CoreClient.persistSession()
                AccountStore.saveProfile(account)
                state = AccountUi(
                    restored = true,
                    signedIn = true,
                    account = account,
                    needsReconnect = false
                )
                message = account.name?.let { "Signed in as $it" } ?: "Signed in"
            } catch (e: Exception) {
                state = state.copy(busy = false)
                message = e.message ?: "Sign-in failed"
            }
            revision++
        }
    }

    fun signOut() {
        CoreClient.ytm.signOut()
        AccountStore.clear()
        LibraryCache.clear(context)
        state = AccountUi(restored = true)
        message = "Signed out"
        revision++
    }

    fun notice(text: String) {
        message = text
    }

    fun consumeMessage() {
        message = null
    }

    private fun definiteAuthRejection(message: String?): Boolean {
        val text = message?.lowercase().orEmpty()
        if (text.isBlank()) return false
        if (text.contains("timeout") || text.contains("timed out") ||
            text.contains("dns") || text.contains("connect") ||
            text.contains("network") || text.contains("http 429") ||
            Regex("http 5\\d\\d").containsMatchIn(text)
        ) return false
        return text.contains("did not recognise") ||
            text.contains("missing the sapisid") ||
            text.contains("sign-in has expired") ||
            text.contains("sign in again") ||
            text.contains("http 401")
    }
}

enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    HISTORY("History")
}

sealed interface LibraryContent {
    data class Cards(val items: List<Card>) : LibraryContent
    data class Tracks(val items: List<Track>) : LibraryContent
}

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext
    var tab by mutableStateOf(LibraryTab.SONGS)
        private set
    var state by mutableStateOf<LoadState<LibraryContent>>(LoadState.Loading)
        private set
    var refreshing by mutableStateOf(false)
        private set

    private val cache = mutableMapOf<LibraryTab, LoadState<LibraryContent>>()
    private var revision = -1
    private var job: Job? = null

    /** Load the current tab when the account changed (or the first sign-in finished). */
    fun onAccountChanged(newRevision: Int) {
        if (newRevision == revision) return
        revision = newRevision
        cache.clear()
        load(tab)
    }

    fun reset() {
        job?.cancel()
        revision = -1
        cache.clear()
        refreshing = false
        state = LoadState.Loading
    }

    fun select(next: LibraryTab) {
        val cached = cache[next]
        if (next == tab) {
            // Re-entering a page must not stay on a stale error or spinner.
            if (state !is LoadState.Ready) {
                if (cached is LoadState.Ready) {
                    job?.cancel()
                    state = cached
                } else if (state is LoadState.Failed) {
                    load(next)
                }
            }
            return
        }
        tab = next
        if (cached is LoadState.Ready) {
            job?.cancel()
            state = cached
        } else {
            load(next)
        }
    }

    fun retry() {
        refreshing = true
        cache.remove(tab)
        load(tab)
    }

    private fun load(target: LibraryTab) {
        job?.cancel()
        val cached = cache[target]
        if (cached is LoadState.Ready && NetworkStatus.isOnline(context)) {
            // Already loaded for this account state; show it at once.
            state = cached
            refreshing = false
            return
        }
        state = LoadState.Loading
        job = viewModelScope.launch {
            if (!NetworkStatus.isOnline(context)) {
                val offline = withContext(Dispatchers.IO) { LibraryCache.load(context, target) }
                if (offline != null) {
                    val ready = LoadState.Ready(offline)
                    cache[target] = ready
                    if (tab == target) {
                        state = ready
                        refreshing = false
                    }
                    return@launch
                }
            }
            val result = try {
                val content = when (target) {
                    LibraryTab.PLAYLISTS -> LibraryContent.Cards(CoreClient.io { libraryPlaylists() })
                    LibraryTab.ALBUMS -> LibraryContent.Cards(CoreClient.io { libraryAlbums() })
                    LibraryTab.ARTISTS -> LibraryContent.Cards(CoreClient.io { libraryArtists() })
                    LibraryTab.SONGS -> LibraryContent.Tracks(
                        CoreClient.io { playlist("FEmusic_liked_videos") }.tracks
                    )
                    LibraryTab.HISTORY -> LibraryContent.Tracks(CoreClient.io { history() })
                }
                withContext(Dispatchers.IO) {
                    CoreClient.persistSession()
                    LibraryCache.save(context, target, content)
                }
                LoadState.Ready(content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val offline = withContext(Dispatchers.IO) { LibraryCache.load(context, target) }
                if (offline != null) LoadState.Ready(offline)
                else LoadState.Failed(e.message ?: "Could not load your library")
            }
            cache[target] = result
            if (tab == target) {
                state = result
                refreshing = false
            }
        }
    }
}
