package com.ytmrs.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.ytmrs.android.ui.AppRoot
import com.ytmrs.android.ui.YtmTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoreClient.init(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            YtmTheme {
                AppRoot()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        UpdateChecker.onResume(this)
        Thread { com.ytmrs.android.storage.AppStorage.trimCache(applicationContext) }.start()
    }
}

@Preview
@Composable
private fun AppPreview() {
    YtmTheme {
        AppRoot()
    }
}
