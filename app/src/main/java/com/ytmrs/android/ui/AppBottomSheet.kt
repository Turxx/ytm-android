package com.ytmrs.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Bottom sheet built on a Dialog. It works on Android 6 and newer.
 * The Material bottom sheet reads its drag offset before layout on Android 6
 * and crashes the app, so the app uses this sheet instead.
 */
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color,
    shape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    scrimColor: Color = Color.Black.copy(alpha = 0.5f),
    dragHandle: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .heightIn(max = maxSheetHeight),
                shape = shape,
                color = containerColor
            ) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    dragHandle?.invoke()
                    content()
                }
            }
        }
    }
}
