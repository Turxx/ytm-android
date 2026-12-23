package com.ytmrs.android

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ytmrs.android.ui.YtmTheme

/** Hands the cookie captured by the sign-in WebView to the app process. */
object SignInResult {
    @Volatile
    private var cookie: String? = null

    fun put(value: String) {
        cookie = value
    }

    /** Returns the captured cookie and clears it. Never log the value. */
    fun take(): String? {
        val value = cookie
        cookie = null
        return value
    }

    fun clear() {
        cookie = null
    }
}

/**
 * Google sign-in in a WebView. When the page lands on music.youtube.com with
 * the SAPISID cookie, the cookie header is handed to the caller and the
 * WebView profile is wiped.
 */
class SignInActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoreClient.init(applicationContext)
        SignInResult.clear()
        setContent {
            YtmTheme {
                SignInScreen(onClose = { finish() })
            }
        }
    }
}

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"

/** Desktop Chrome user agent, as the desktop client sends to Google. */
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

private fun hasSapisid(cookie: String): Boolean =
    cookie.split(';').any { part ->
        val name = part.trim().substringBefore('=')
        val value = part.trim().substringAfter('=', "")
        (name == "SAPISID" || name == "__Secure-1PAPISID") && value.isNotBlank()
    }

@SuppressLint("SetJavaScriptEnabled")
private fun createSignInWebView(
    context: Context,
    onDone: () -> Unit,
    onBlocked: (String) -> Unit
): WebView {
    val web = WebView(context)
    web.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(false)
        // The default WebView agent with the "; wv" part removed looks like
        // Chrome mobile to Google and avoids the embedded-browser block.
        userAgentString = android.webkit.WebSettings.getDefaultUserAgent(context).replace("; wv", "")
    }
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(web, true)
    }
    web.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest
        ): Boolean {
            val scheme = request.url.scheme?.lowercase()
            // Keep the sign-in inside the WebView; block non-web schemes.
            return scheme != "https" && scheme != "http"
        }

        override fun onPageFinished(view: WebView, url: String?) {
            val uri = Uri.parse(url ?: return)
            val host = uri.host ?: return
            if (host.equals("music.youtube.com", ignoreCase = true)) {
                val cookie = CookieManager.getInstance()
                    .getCookie("https://music.youtube.com") ?: return
                if (hasSapisid(cookie)) {
                    // Keep the captured cookie header, then flush CookieManager so
                    // nothing captured is lost before the WebView profile is cleared.
                    SignInResult.put(cookie)
                    CookieManager.getInstance().flush()
                    // Don't keep the signed-in browser profile around. This clears
                    // only the WebView jar; the app session is encrypted separately.
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                    onDone()
                }
            }
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            if (request.isForMainFrame) {
                onBlocked("Could not load the sign-in page. Check your connection and try again.")
            }
        }
    }
    web.loadUrl(LOGIN_URL)
    return web
}

@Composable
private fun SignInScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler {
        val web = webView
        if (web != null && web.canGoBack()) web.goBack() else onClose()
    }
    DisposableEffect(Unit) {
        onDispose { webView?.destroy() }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sign in to YouTube Music",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close sign-in")
                }
            }
            Text(
                text = "Google often blocks sign-in inside apps. If you see \"Try using a different browser\", close this window and use \"Use cookies from a browser\" on the Library tab instead.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            if (error != null) {
                Text(
                    text = error!!,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    factory = { ctx ->
                        createSignInWebView(
                            ctx,
                            onDone = {
                                (context as? Activity)?.apply {
                                    setResult(Activity.RESULT_OK)
                                    finish()
                                }
                            },
                            onBlocked = { message -> error = message }
                        ).also { webView = it }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
