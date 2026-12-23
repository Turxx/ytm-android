package com.ytmrs.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.NetworkStatus
import com.ytmrs.android.PandaPrefs
import com.ytmrs.android.transfer.SpotifyAuth
import com.ytmrs.android.transfer.SpotifyPlaylist
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Two-step first-run onboarding:
 * 1. "Choose your companion" with Panda, Cat and Prax.
 * 2. "How do you want to continue?" with YouTube Music, Spotify and Skip.
 * Spotify opens the official PKCE login in a Chrome Custom Tab.
 */
@Composable
fun WelcomeScreen(
    onSignInYouTube: () -> Unit,
    onSkip: () -> Unit,
    onOpenPublicLinkImport: () -> Unit,
    onPickSpotifyPlaylist: (SpotifyPlaylist) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    val bg = if (dark) MaterialTheme.colorScheme.background else Color(0xFFF7F7F9)
    val fg = if (dark) MaterialTheme.colorScheme.onBackground else Color(0xFF121214)
    val muted = if (dark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF5A5A64)
    val cardBg = if (dark) MaterialTheme.colorScheme.surfaceVariant else Color.White
    val reduceMotion = !animationsEnabledNow(context)

    var page by remember { mutableIntStateOf(0) }
    var spotifyOpen by remember { mutableStateOf(false) }
    var offlineMessage by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableIntStateOf(0) }
    var spotifyLoggedIn by remember { mutableStateOf(SpotifyAuth.isLoggedIn(context)) }
    var spotifyReconnect by remember { mutableStateOf(SpotifyAuth.needsReconnect(context)) }
    var spotifyBusy by remember { mutableStateOf(false) }
    var spotifyLoading by remember { mutableStateOf(false) }
    var spotifyPlaylists by remember { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }
    var spotifyError by remember { mutableStateOf<String?>(null) }
    var clientIdInput by remember { mutableStateOf(SpotifyAuth.clientId(context)) }
    var clientIdConfigured by remember { mutableStateOf(SpotifyAuth.clientId(context).isNotBlank()) }

    fun runOnline(kind: Int, action: () -> Unit) {
        if (!NetworkStatus.isOnline(context)) {
            pendingAction = kind
            offlineMessage = "A connection is needed to sign in."
        } else {
            offlineMessage = null
            pendingAction = 0
            action()
        }
    }

    fun refreshSpotifyPlaylists() {
        spotifyLoading = true
        spotifyError = null
        scope.launch {
            val res = SpotifyAuth.playlists(context)
            spotifyLoading = false
            res.onSuccess {
                spotifyPlaylists = it
                spotifyReconnect = false
                spotifyLoggedIn = true
                spotifyError = null
            }.onFailure {
                val msg = it.message ?: "Could not load your Spotify playlists."
                spotifyError = msg
                if (SpotifyAuth.needsReconnect(context) || msg.contains("Reconnect Spotify", ignoreCase = true)) {
                    spotifyReconnect = true
                }
            }
        }
    }

    fun startSpotifyLogin() {
        if (spotifyBusy) return
        spotifyOpen = true
        if (SpotifyAuth.clientId(context).isBlank()) {
            clientIdConfigured = false
            spotifyError = null
            return
        }
        spotifyBusy = true
        spotifyError = null
        offlineMessage = null
        scope.launch {
            val res = SpotifyAuth.login(context)
            spotifyBusy = false
            res.onSuccess {
                spotifyLoggedIn = true
                spotifyReconnect = false
                spotifyError = null
                spotifyOpen = true
                refreshSpotifyPlaylists()
            }.onFailure {
                spotifyError = it.message ?: "Spotify login failed"
            }
        }
    }

    fun retryPending() {
        if (!NetworkStatus.isOnline(context)) return
        val kind = pendingAction
        offlineMessage = null
        pendingAction = 0
        when (kind) {
            1 -> onSignInYouTube()
            2 -> {
                if (spotifyReconnect || !spotifyLoggedIn) startSpotifyLogin()
                else {
                    spotifyOpen = true
                    refreshSpotifyPlaylists()
                }
            }
            3 -> onOpenPublicLinkImport()
        }
    }

    fun chooseCompanion(id: String) {
        scope.launch {
            PandaPrefs.setCompanion(context, id)
            PandaPrefs.setShow(context, true)
        }
        page = 1
    }

    BackHandler(enabled = spotifyOpen || page == 1) {
        if (spotifyOpen) spotifyOpen = false else page = 0
    }

    Surface(modifier = Modifier.fillMaxSize(), color = bg) {
        AnimatedContent(
            targetState = when {
                spotifyOpen -> 2
                page == 0 -> 0
                else -> 1
            },
            transitionSpec = {
                fadeIn(tween(if (reduceMotion) 0 else 260)) togetherWith
                    fadeOut(tween(if (reduceMotion) 0 else 180))
            },
            label = "onboarding"
        ) { target ->
            when (target) {
                0 -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Choose your companion",
                        color = fg,
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Pick the bot you want in the app. You can change it later in Settings.",
                        color = muted,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(26.dp))
                    ContinueCard(
                        title = "Panda",
                        subtitle = "Cuddly panda companion",
                        icon = {
                            PandaMascot(
                                pose = PandaState.STANDING,
                                onTimeline = true,
                                hat = true,
                                clock = { 0.8f },
                                modifier = Modifier.size(46.dp)
                            )
                        },
                        colors = CardColors(cardBg, fg, muted),
                        onClick = { chooseCompanion("panda") }
                    )
                    Spacer(Modifier.height(14.dp))
                    ContinueCard(
                        title = "Cat",
                        subtitle = "New orange cat companion",
                        icon = {
                            CatMascot(
                                pose = PandaState.STANDING,
                                onTimeline = true,
                                clock = { 0.8f },
                                modifier = Modifier.size(46.dp)
                            )
                        },
                        colors = CardColors(cardBg, fg, muted),
                        onClick = { chooseCompanion("cat") }
                    )
                    Spacer(Modifier.height(14.dp))
                    ContinueCard(
                        title = "Prax",
                        subtitle = "Classic Prax companion",
                        icon = {
                            DancingCompanion(
                                playing = false,
                                modifier = Modifier.size(44.dp)
                            )
                        },
                        colors = CardColors(cardBg, fg, muted),
                        onClick = { chooseCompanion("prax") }
                    )
                }

                1 -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "How do you want to continue?",
                        color = fg,
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "You can change this later in Library or Settings.",
                        color = muted,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(26.dp))

                    ContinueCard(
                        title = "YouTube Music",
                        subtitle = "Sign in with your Google account",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                tint = Color(0xFFFF0033),
                                modifier = Modifier.size(30.dp)
                            )
                        },
                        colors = CardColors(cardBg, fg, muted),
                        onClick = {
                            runOnline(1) { onSignInYouTube() }
                        }
                    )
                    Spacer(Modifier.height(14.dp))
                    ContinueCard(
                        title = "Spotify",
                        subtitle = if (spotifyReconnect) "Reconnect Spotify" else "Continue with Spotify",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = Color(0xFF1DB954),
                                modifier = Modifier.size(30.dp)
                            )
                        },
                        colors = CardColors(cardBg, fg, muted),
                        onClick = {
                            if (!spotifyBusy) {
                                runOnline(2) {
                                    if (spotifyReconnect || !spotifyLoggedIn) {
                                        startSpotifyLogin()
                                    } else {
                                        spotifyOpen = true
                                        refreshSpotifyPlaylists()
                                    }
                                }
                            }
                        }
                    )

                    offlineMessage?.let { message ->
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        TextButton(onClick = { retryPending() }) { Text("Retry") }
                    }

                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                        Text("Skip for now", color = muted, fontSize = 14.sp)
                    }
                }

                else -> SpotifyOnboardingStep(
                    colors = OnboardingColors(bg, fg, muted, cardBg),
                    loading = spotifyLoading,
                    busy = spotifyBusy,
                    reconnect = spotifyReconnect,
                    playlists = spotifyPlaylists,
                    error = spotifyError,
                    offlineMessage = offlineMessage,
                    needsClientId = !clientIdConfigured,
                    clientId = clientIdInput,
                    onClientIdChange = { clientIdInput = it.trim() },
                    onSaveClientId = {
                        val id = clientIdInput.trim()
                        if (id.isNotBlank()) {
                            SpotifyAuth.setClientId(context, id)
                            clientIdConfigured = true
                            startSpotifyLogin()
                        }
                    },
                    onBack = { spotifyOpen = false },
                    onReconnect = {
                        runOnline(2) { startSpotifyLogin() }
                    },
                    onRetry = {
                        if (!NetworkStatus.isOnline(context)) {
                            offlineMessage = "A connection is needed to sign in."
                        } else {
                            offlineMessage = null
                            if (!spotifyLoggedIn || spotifyReconnect) startSpotifyLogin()
                            else refreshSpotifyPlaylists()
                        }
                    },
                    onOfflineRetry = { retryPending() },
                    onPickPlaylist = onPickSpotifyPlaylist,
                    onLogout = {
                        SpotifyAuth.logout(context)
                        spotifyLoggedIn = false
                        spotifyReconnect = false
                        spotifyPlaylists = emptyList()
                        spotifyError = null
                        spotifyOpen = false
                    },
                    onPublicLink = {
                        runOnline(3) { onOpenPublicLinkImport() }
                    }
                )
            }
        }
    }
}

private data class CardColors(val background: Color, val text: Color, val muted: Color)
private data class OnboardingColors(
    val background: Color,
    val text: Color,
    val muted: Color,
    val card: Color
)

@Composable
private fun ContinueCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    colors: CardColors,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(108.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        color = colors.background,
        shape = RoundedCornerShape(22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.text.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) { icon() }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = colors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "›",
                color = colors.muted,
                fontSize = 28.sp
            )
        }
    }
}

@Composable
private fun SpotifyOnboardingStep(
    colors: OnboardingColors,
    loading: Boolean,
    busy: Boolean,
    reconnect: Boolean,
    playlists: List<SpotifyPlaylist>,
    error: String?,
    offlineMessage: String?,
    needsClientId: Boolean,
    clientId: String,
    onClientIdChange: (String) -> Unit,
    onSaveClientId: () -> Unit,
    onBack: () -> Unit,
    onReconnect: () -> Unit,
    onRetry: () -> Unit,
    onOfflineRetry: () -> Unit,
    onPickPlaylist: (SpotifyPlaylist) -> Unit,
    onLogout: () -> Unit,
    onPublicLink: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        TextButton(onClick = onBack, enabled = !busy) { Text("Back", color = colors.muted) }
        Text(
            text = "Continue with Spotify",
            color = colors.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Spotify login only reads your playlist song names. Audio stays on YouTube Music.",
            color = colors.muted,
            fontSize = 13.sp,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(16.dp))

        if (needsClientId) {
            Text(
                text = "Spotify needs a free Client ID before it can open the login page. Make an app at developer.spotify.com and add this redirect URI:",
                color = colors.muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = SpotifyAuth.REDIRECT_URI,
                color = colors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = clientId,
                onValueChange = onClientIdChange,
                label = { Text("Spotify Client ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onSaveClientId,
                enabled = !busy && clientId.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text("Save and connect Spotify", fontWeight = FontWeight.SemiBold) }
        } else if (reconnect) {
            Text(
                text = "Reconnect Spotify to load your playlists again. Your imported playlists are kept.",
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onReconnect,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Waiting for browser…")
                } else {
                    Text("Reconnect Spotify", fontWeight = FontWeight.SemiBold)
                }
            }
        } else if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Waiting for browser…", color = colors.muted, fontSize = 13.sp)
            }
        } else if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Loading your Spotify playlists…", color = colors.muted, fontSize = 13.sp)
            }
        } else if (playlists.isEmpty()) {
            Text(
                text = error ?: "No Spotify playlists found in this account.",
                color = if (error != null) MaterialTheme.colorScheme.error else colors.muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            if (error != null) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onRetry,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Retry", fontWeight = FontWeight.SemiBold) }
            }
        } else {
            Text(
                text = "Your Spotify playlists",
                color = colors.muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Tap a playlist to match its songs on YouTube Music.",
                color = colors.muted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(4.dp))
            for (p in playlists) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickPlaylist(p) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = p.name,
                            color = colors.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${p.trackCount} songs" +
                                if (p.owner.isNotBlank()) " · ${p.owner}" else "",
                            color = colors.muted,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Import",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                HorizontalDivider(color = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.outlineVariant else Color(0xFFE4E4E9))
            }
        }

        error?.takeIf { !needsClientId && (playlists.isNotEmpty() || reconnect || !busy) }?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        offlineMessage?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            TextButton(onClick = onOfflineRetry, enabled = !busy) { Text("Retry") }
        }

        Spacer(Modifier.height(18.dp))
        HorizontalDivider(color = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.outlineVariant else Color(0xFFE4E4E9))
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onPublicLink) {
            Text("Use a public playlist link instead", color = colors.text, fontSize = 13.sp)
        }
        Text(
            text = "No Spotify login is needed for a public playlist link.",
            color = colors.muted,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onLogout) {
            Text("Logout of Spotify", color = colors.muted, fontSize = 12.sp)
        }
    }
}
