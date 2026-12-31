package com.ytmrs.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.core.Card
import com.ytmrs.core.SearchLead
import com.ytmrs.core.Spelling
import com.ytmrs.core.Suggestions
import com.ytmrs.core.Target
import com.ytmrs.core.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    vm: SearchViewModel,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = vm::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            placeholder = { Text("Search songs, albums, artists") },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null)
            },
            trailingIcon = {
                if (vm.query.isNotEmpty()) {
                    IconButton(onClick = vm::clearQuery) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                vm.submit()
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )

        val suggestions = vm.suggestions
        if (vm.showSuggestions && suggestions != null) {
            SuggestionsList(
                vm = vm,
                suggestions = suggestions,
                onOpen = onOpen,
                onTerm = { term ->
                    keyboard?.hide()
                    vm.submit(term)
                }
            )
        } else if (vm.submittedQuery.isBlank()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Search YouTube Music",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 15.sp
                )
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SearchTab.values().toList()) { tab ->
                    FilterChip(
                        selected = vm.tab == tab,
                        onClick = { vm.selectTab(tab) },
                        label = { Text(tab.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                            selectedLabelColor = MaterialTheme.colorScheme.background,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
            when (val s = vm.state) {
                is LoadState.Loading -> Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingBox()
                }
                is LoadState.Failed -> Box(Modifier.weight(1f)) {
                    ErrorBox(s.message, vm::retry)
                }
                is LoadState.Ready -> SearchResults(
                    vm = vm,
                    ui = s.value,
                    modifier = Modifier.weight(1f),
                    onOpen = onOpen,
                    onPlay = onPlay
                )
            }
        }
    }
}

@Composable
private fun SuggestionsList(
    vm: SearchViewModel,
    suggestions: Suggestions,
    onOpen: (Target) -> Unit,
    onTerm: (String) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(suggestions.terms) { term ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTerm(term.text) }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = term.text,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (suggestions.hits.isNotEmpty()) {
            item {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outline
                )
            }
            items(suggestions.hits) { card ->
                val songTarget = (card.target as? Target.Song)?.v1
                val songMenu = rememberSongMenuState()
                val onCardClick: () -> Unit = {
                    vm.dismissSuggestions()
                    onOpen(card.target)
                }
                Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (songTarget != null) Modifier.songLongPress(songMenu, onCardClick)
                            else Modifier.clickable(onClick = onCardClick)
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ThumbImage(
                        thumbs = card.thumbs,
                        modifier = Modifier.size(44.dp),
                        round = card.round,
                        minPx = 120
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = card.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (card.subtitle.isNotBlank()) {
                            Text(
                                text = card.subtitle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (songTarget != null) {
                    SongActionMenu(track = songTarget, state = songMenu)
                }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(
    vm: SearchViewModel,
    ui: SearchUi,
    modifier: Modifier = Modifier,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    LazyColumn(modifier = modifier.fillMaxWidth()) {
        if (vm.tab == SearchTab.ALL) {
            val lead = ui.lead
            if (lead != null) {
                lead.spelling?.let { spelling ->
                    item {
                        val label = when (spelling) {
                            is Spelling.ShowingFor -> "Showing results for \"${spelling.v1}\""
                            is Spelling.DidYouMean -> "Did you mean \"${spelling.v1}\"?"
                        }
                        Text(
                            text = label,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
                lead.top?.let { top ->
                    item { TopResultCard(top, onOpen) }
                }
                if (lead.artists.isNotEmpty()) {
                    item {
                        SearchShelfHeader("Artists") { vm.selectTab(SearchTab.ARTISTS) }
                    }
                    item { CardRow(lead.artists, onOpen) }
                }
                if (lead.albums.isNotEmpty()) {
                    item {
                        SearchShelfHeader("Albums") { vm.selectTab(SearchTab.ALBUMS) }
                    }
                    item { CardRow(lead.albums, onOpen) }
                }
                if (lead.playlists.isNotEmpty()) {
                    item {
                        SearchShelfHeader("Playlists") { vm.selectTab(SearchTab.PLAYLISTS) }
                    }
                    item { CardRow(lead.playlists, onOpen) }
                }
            }
            if (ui.tracks.isNotEmpty()) {
                item { SectionTitle("Songs") }
                itemsIndexed(ui.tracks) { i, track ->
                    TrackRow(track, index = i + 1, onClick = { onPlay(ui.tracks, i) })
                }
            } else if (lead?.top == null) {
                item { EmptyMessage("No results found") }
            }
            if (ui.continuation != null) {
                item { MoreButton(vm.loadingMore, vm::loadMore) }
            }
        } else if (vm.tab.showsTracks) {
            if (ui.tracks.isEmpty()) {
                item { EmptyMessage("No ${vm.tab.label.lowercase()} found") }
            } else {
                itemsIndexed(ui.tracks) { i, track ->
                    TrackRow(track, index = i + 1, onClick = { onPlay(ui.tracks, i) })
                }
            }
            if (ui.continuation != null) {
                item { MoreButton(vm.loadingMore, vm::loadMore) }
            }
        } else {
            if (ui.cards.isEmpty()) {
                item { EmptyMessage("No ${vm.tab.label.lowercase()} found") }
            } else {
                item {
                    Spacer(Modifier.height(10.dp))
                    CardGrid(ui.cards, onOpen)
                    Spacer(Modifier.height(10.dp))
                }
            }
            if (ui.continuation != null) {
                item { MoreButton(vm.loadingMore, vm::loadMore) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SearchShelfHeader(title: String, onMore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        TextButton(onClick = onMore) { Text("Show all") }
    }
}

@Composable
private fun TopResultCard(card: Card, onOpen: (Target) -> Unit) {
    val songTarget = (card.target as? Target.Song)?.v1
    val songMenu = rememberSongMenuState()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = "TOP RESULT",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            letterSpacing = 1.sp
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .then(
                    if (songTarget != null) Modifier.songLongPress(songMenu) { onOpen(card.target) }
                    else Modifier.clickable { onOpen(card.target) }
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThumbImage(
                thumbs = card.thumbs,
                modifier = Modifier.size(84.dp),
                round = card.round,
                minPx = 240
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = card.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (card.subtitle.isNotBlank()) {
                    Text(
                        text = card.subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (songTarget != null) {
            SongActionMenu(track = songTarget, state = songMenu)
        }
        }
    }
}

@Composable
private fun EmptyMessage(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}
