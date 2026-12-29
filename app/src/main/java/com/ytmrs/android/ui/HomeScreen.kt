package com.ytmrs.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.HomeRegions
import com.ytmrs.android.R
import com.ytmrs.android.jam.JamManager
import com.ytmrs.core.Target
import com.ytmrs.core.Track

@Composable
@androidx.compose.material3.ExperimentalMaterial3Api
fun HomeScreen(
    vm: HomeViewModel,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    LaunchedEffect(Unit) { vm.refreshRecents() }

    var showJam by remember { mutableStateOf(false) }
    val refreshState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = vm.refreshing,
        state = refreshState,
        onRefresh = { vm.refresh() }
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalTabBottomReserved.current + 16.dp)
    ) {
        item { HomeHeader(vm, onJam = { showJam = true }) }
        item {
            RegionChips(
                selected = vm.region.id,
                onSelect = { id ->
                    HomeRegions.REGIONS.firstOrNull { it.id == id }?.let { vm.selectRegion(it) }
                }
            )
        }

        // Recently played songs, kept on the phone.
        if (vm.recents.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recents",
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "On this phone",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                    // Recents as song cards.
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(vm.recents.take(8)) { i, track ->
                            BigSongCard(track = track, onClick = { onPlay(vm.recents, i) })
                        }
                    }
                }
            }
        }

        // Personal suggestions from the listening history, like a daily mix.
        vm.suggestedShelf?.let { shelf ->
            item {
                ShelfBlock(shelf, onOpen = onOpen, onPlay = onPlay, largeSongs = true)
            }
        }
        if (vm.suggestedLoading && vm.suggestedShelf == null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Finding songs for you…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
            }
        }

        // Trending songs: worldwide, India, and the chosen location.
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.TrendingUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Trending now",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                if (vm.trendingLoading && vm.trendingShelves.isNotEmpty()) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        if (vm.trendingLoading && vm.trendingShelves.isEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Loading trending songs…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(vm.trendingShelves) { shelf ->
                ShelfBlock(shelf, onOpen = onOpen, onPlay = onPlay, largeSongs = true)
            }
        }

        // Suggestions for the chosen state/region.
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "For you in ${vm.region.label}",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (vm.regionalLoading) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Loading songs for ${vm.region.label}…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(vm.regionalShelves) { shelf ->
                ShelfBlock(shelf, onOpen = onOpen, onPlay = onPlay, largeSongs = true)
            }
        }

        when (val s = vm.state) {
            is LoadState.Loading -> item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
            is LoadState.Failed -> item { ErrorBox(s.message, vm::refresh) }
            is LoadState.Ready -> {
                val page = s.value
                if (page.chips.isNotEmpty()) {
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(page.chips) { chip ->
                                FilterChip(
                                    selected = chip.selected,
                                    onClick = { vm.onChip(chip) },
                                    label = { Text(chip.title) },
                                    border = if (LocalThemeStyle.current == AppThemeStyle.GLASS) null else FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = chip.selected
                                    ),
                                    colors = if (LocalThemeStyle.current == AppThemeStyle.GLASS) {
                                        FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                            containerColor = LocalAlbumColors.current.surfaceTint.copy(alpha = 0.28f),
                                            labelColor = Color.White
                                        )
                                    } else {
                                        FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                            selectedLabelColor = MaterialTheme.colorScheme.background,
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            labelColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
                items(page.shelves) { shelf ->
                    ShelfBlock(shelf, onOpen = onOpen, onPlay = onPlay, largeSongs = true)
                }
                if (page.continuation != null) {
                    item { MoreButton(vm.loadingMore, vm::loadMore) }
                }
            }
        }
        item { Spacer(Modifier.height(LocalBottomInset.current + 16.dp)) }
    }
    }
    if (showJam) {
        ListenTogetherDialog(onDismiss = { showJam = false })
    }
}

@Composable
private fun HomeHeader(vm: HomeViewModel, onJam: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HomeLogo()
        Spacer(Modifier.width(7.dp))
        Text(
            text = stringResource(R.string.app_name),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp
        )
        Spacer(Modifier.weight(1f))
        HeaderIconButton(Icons.Rounded.Groups, "Listen Together", onJam)
        HeaderIconButton(Icons.Default.Refresh, "Refresh Home", vm::refresh)
    }
}

/**
 * App logo: red rounded badge with a smiling face. The eyes blink now and then.
 */
@Composable
private fun HomeLogo(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "homeLogo")
    val blink by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 4600
                1f at 0 using LinearEasing
                1f at 3900 using LinearEasing
                0.08f at 4020 using LinearEasing
                1f at 4160 using LinearEasing
                1f at 4600 using LinearEasing
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "logoBlink"
    )
    val badge = MaterialTheme.colorScheme.primary
    Canvas(
        modifier = modifier
            .width(58.dp)
            .height(30.dp)
            .graphicsLayer()
    ) {
        val w = size.width
        val h = size.height
        val corner = h * 0.30f
        drawRoundRect(
            color = badge,
            size = size,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner)
        )
        val eyeR = h * 0.105f
        val eyeY = h * 0.40f
        val eyeXs = listOf(w * 0.34f, w * 0.66f)
        eyeXs.forEach { cx ->
            drawOval(
                color = Color.White,
                topLeft = androidx.compose.ui.geometry.Offset(cx - eyeR, eyeY - eyeR * blink),
                size = androidx.compose.ui.geometry.Size(eyeR * 2f, eyeR * 2f * blink)
            )
        }
        // Smile: white arc, open at the top like the launch logo.
        val smileR = h * 0.20f
        val smileTop = h * 0.48f
        drawArc(
            color = Color.White,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(w * 0.5f - smileR, smileTop),
            size = androidx.compose.ui.geometry.Size(smileR * 2f, smileR * 1.7f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = h * 0.085f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        )
    }
}

@Composable
private fun RegionChips(selected: String, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(HomeRegions.REGIONS) { region ->
            val isSelected = region.id == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(region.id) },
                label = {
                    Text(
                        text = region.label,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    )
                },
                border = if (LocalThemeStyle.current == AppThemeStyle.GLASS) null else FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected
                ),
                colors = if (LocalThemeStyle.current == AppThemeStyle.GLASS) {
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = LocalAlbumColors.current.surfaceTint.copy(alpha = 0.28f),
                        labelColor = Color.White
                    )
                } else {
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        labelColor = MaterialTheme.colorScheme.onSurface
                    )
                }
            )
        }
    }
}
