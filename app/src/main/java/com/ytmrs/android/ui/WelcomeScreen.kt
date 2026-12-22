package com.ytmrs.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.transfer.SpotifyAuth
import com.ytmrs.android.transfer.SpotifyPlaylist
import kotlinx.coroutines.launch

/**
 * First-run welcome screen with three choices: YouTube Music sign-in,
 * Spotify login (then pick a playlist to import) and no account.
 */
@Composable
fun WelcomeScreen(
    onSignInYouTube: () -> Unit,
    onCookieSignIn: (String) -> Unit,
    onUseWithoutAccount: () -> Unit,
    onOpenPublicLinkImport: () -> Unit,
    onPickSpotifyPlaylist: (SpotifyPlaylist) -> Unit
) {
    var spotifyStep by remember { mutableStateOf(false) }
    var showCookie by remember { mutableStateOf(false) }

    BackHandler(enabled = spotifyStep) { spotifyStep = false }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (spotifyStep) {
                SpotifyWelcomeStep(
                    onBack = { spotifyStep = false },
                    onPublicLink = onOpenPublicLinkImport,
                    onPickPlaylist = onPickSpotifyPlaylist
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Welcome to ytm-android",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "YouTube Music on your phone. Choose how to start.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))

                Button(
                    onClick = onSignInYouTube,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("Sign in with YouTube Music", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "See your library, likes and history. If Google blocks the sign-in page, paste cookies from a browser instead.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = { showCookie = true }) {
                    Text("Use cookies from a browser", fontSize = 13.sp)
                }
                Spacer(Modifier.height(14.dp))

                OutlinedButton(
                    onClick = { spotifyStep = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("Continue with Spotify", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Log in to Spotify, pick a playlist, and import its songs to YouTube Music. Spotify audio is not used.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))

                TextButton(
                    onClick = onUseWithoutAccount,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Use without account", fontWeight = FontWeight.SemiBold) }
                Text(
                    text = "Search and play right away. You can sign in later from Library or Settings.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showCookie) {
        CookieDialog(
            onDismiss = { showCookie = false },
            onSubmit = { header ->
                showCookie = false
                onCookieSignIn(header)
            }
        )
    }
}

/** Spotify login and playlist picker shown inside the welcome screen. */
@Composable
private fun SpotifyWelcomeStep(
    onBack: () -> Unit,
    onPublicLink: () -> Unit,
    onPickPlaylist: (SpotifyPlaylist) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(SpotifyAuth.isLoggedIn(context)) }
    var clientId by remember { mutableStateOf(SpotifyAuth.clientId(context)) }
    var loginBusy by remember { mutableStateOf(false) }
    var loadingPlaylists by remember { mutableStateOf(false) }
    var playlists by remember { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(loggedIn) {
        if (!loggedIn) return@LaunchedEffect
        loadingPlaylists = true
        error = null
        SpotifyAuth.playlists(context)
            .onSuccess { playlists = it }
            .onFailure { error = it.message ?: "Could not load your Spotify playlists." }
        loadingPlaylists = false
    }

    Column(Modifier.fillMaxWidth()) {
        TextButton(onClick = onBack, enabled = !loginBusy) { Text("Back") }
        Text(
            text = "Continue with Spotify",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Login only reads your playlist song names. Audio stays on YouTube Music.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(14.dp))

        if (!loggedIn) {
            Text(
                text = "Make a free app at developer.spotify.com, add the redirect URI http://127.0.0.1:8765/callback, and paste the Client ID here. You only do this once.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = clientId,
                onValueChange = {
                    clientId = it.trim()
                    error = null
                },
                label = { Text("Spotify Client ID") },
                singleLine = true,
                enabled = !loginBusy,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (clientId.isBlank()) {
                        error = "Add your Spotify Client ID first."
                    } else {
                        SpotifyAuth.setClientId(context, clientId)
                        loginBusy = true
                        error = null
                        scope.launch {
                            val res = SpotifyAuth.login(context)
                            loginBusy = false
                            res.onSuccess { loggedIn = true }
                                .onFailure { error = it.message }
                        }
                    }
                },
                enabled = !loginBusy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (loginBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Waiting for browser…")
                } else {
                    Text("Login with Spotify", fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            if (loadingPlaylists) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Loading your Spotify playlists…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
            } else if (playlists.isEmpty()) {
                Text(
                    text = "No Spotify playlists found in this account.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            } else {
                Text(
                    text = "Your Spotify playlists",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Tap a playlist to match its songs on YouTube Music.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${p.trackCount} songs" +
                                    if (p.owner.isNotBlank()) " · ${p.owner}" else "",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = {
                SpotifyAuth.logout(context)
                loggedIn = false
                playlists = emptyList()
                error = null
            }) { Text("Logout of Spotify", fontSize = 12.sp) }
        }

        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onPublicLink) {
            Text("Use a public playlist link instead", fontSize = 13.sp)
        }
        Text(
            text = "No Spotify login is needed for a public playlist link.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
    }
}
