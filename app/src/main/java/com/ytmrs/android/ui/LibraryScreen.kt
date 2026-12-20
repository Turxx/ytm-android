package com.ytmrs.android.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ytmrs.android.CookieImport
import com.ytmrs.core.Target
import com.ytmrs.core.Track

@Composable
fun LibraryScreen(
    accountVm: AccountViewModel,
    libraryVm: LibraryViewModel,
    onSignIn: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    val account = accountVm.state
    var showCookieDialog by remember { mutableStateOf(false) }
    LaunchedEffect(account.signedIn, accountVm.revision) {
        if (account.signedIn) libraryVm.onAccountChanged(accountVm.revision) else libraryVm.reset()
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Library",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            if (account.signedIn) {
                IconButton(onClick = libraryVm::retry) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh library",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        if (!account.signedIn) {
            SignedOutPanel(
                busy = account.busy,
                onSignIn = onSignIn,
                onPasteCookies = { showCookieDialog = true }
            )
            if (showCookieDialog) {
                CookieDialog(
                    onDismiss = { showCookieDialog = false },
                    onSubmit = { header ->
                        showCookieDialog = false
                        accountVm.signIn(header)
                    }
                )
            }
        } else {
            AccountRow(account, onSignOut = accountVm::signOut)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibraryTab.values().toList()) { tab ->
                    FilterChip(
                        selected = libraryVm.tab == tab,
                        onClick = { libraryVm.select(tab) },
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
            Spacer(Modifier.height(4.dp))
            when (val s = libraryVm.state) {
                is LoadState.Loading -> LoadingBox()
                is LoadState.Failed -> ErrorBox(s.message, libraryVm::retry)
                is LoadState.Ready -> LibraryList(s.value, libraryVm.tab, onOpen, onPlay)
            }
        }
    }
}

@Composable
private fun AccountRow(account: AccountUi, onSignOut: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val photo = account.account?.photo
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp)
            )
            if (!photo.isNullOrBlank()) {
                AsyncImage(
                    model = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account.account?.name ?: "Signed in",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Signed in to YouTube Music",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        TextButton(onClick = onSignOut) { Text("Sign out") }
    }
}

@Composable
private fun SignedOutPanel(busy: Boolean, onSignIn: () -> Unit, onPasteCookies: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.AccountCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(76.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Sign in to YouTube Music",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "See your library, likes and listening history on Home. Browsing and playing still work without an account.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onSignIn,
            enabled = !busy,
            shape = RoundedCornerShape(24.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Signing in…")
            } else {
                Text("Sign in", fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onPasteCookies, enabled = !busy) {
            Text("Use cookies from a browser")
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Google blocks sign-in inside apps. If the Sign in page says \"Try using a different browser\", close it and use cookies from a browser instead.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CookieDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use cookies from a browser") },
        text = {
            Column {
                Text(
                    text = "On a computer, sign in to music.youtube.com in a private window. Export cookies.txt with a cookie export extension, or copy the Cookie header of a youtube.com request from Developer Tools (Network). Paste it here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text("Cookies") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val header = CookieImport.toHeader(text)
                if (header == null) {
                    error = "No YouTube sign-in cookie found. Paste the full Cookie header or cookies.txt content."
                } else {
                    onSubmit(header)
                }
            }) { Text("Sign in") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun LibraryList(
    content: LibraryContent,
    tab: LibraryTab,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    when (content) {
        is LibraryContent.Cards -> {
            if (content.items.isEmpty()) {
                LibraryEmpty("Nothing saved yet")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Spacer(Modifier.height(8.dp))
                        CardGrid(content.items, onOpen)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
        is LibraryContent.Tracks -> {
            if (content.items.isEmpty()) {
                LibraryEmpty("No songs yet")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(content.items) { i, track ->
                        TrackRow(
                            track = track,
                            index = if (tab == LibraryTab.HISTORY) null else i + 1,
                            onClick = { onPlay(content.items, i) }
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun LibraryEmpty(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}
