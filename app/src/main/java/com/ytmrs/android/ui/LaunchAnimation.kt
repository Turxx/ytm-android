package com.ytmrs.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ytmrs.android.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * YouTube-style launch animation with the ytm-android icon:
 * the icon pops in, a red loading bar fills under it, then the icon
 * scales up and fades into the app.
 */
@Composable
fun LaunchAnimation(onFinished: () -> Unit) {
    val context = LocalContext.current
    val reduceMotion = !animationsEnabledNow(context)
    val iconScale = remember { Animatable(0.68f) }
    val iconAlpha = remember { Animatable(0f) }
    val barProgress = remember { Animatable(0f) }
    val barAlpha = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    val bg = Color(0xFF0E0E10)
    val accent = Color(0xFFFF0033)

    LaunchedEffect(Unit) {
        if (reduceMotion) {
            delay(280)
            onFinished()
            return@LaunchedEffect
        }
        launch { iconAlpha.animateTo(1f, tween(durationMillis = 170)) }
        launch {
            iconScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.48f, stiffness = 320f)
            )
        }
        delay(280)
        launch { barAlpha.animateTo(1f, tween(durationMillis = 110)) }
        barProgress.animateTo(1f, tween(durationMillis = 600, easing = FastOutSlowInEasing))
        delay(100)
        exit.animateTo(1f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
        onFinished()
    }

    val exitValue = exit.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg.copy(alpha = 1f - exitValue)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher),
                contentDescription = null,
                modifier = Modifier
                    .size(124.dp)
                    .graphicsLayer {
                        alpha = iconAlpha.value * (1f - exitValue)
                        val scale = iconScale.value * (1f + 0.32f * exitValue)
                        scaleX = scale
                        scaleY = scale
                    }
            )
            Spacer(Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.14f * barAlpha.value * (1f - exitValue)))
            ) {
                Box(
                    modifier = Modifier
                        .width(104.dp * barProgress.value)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accent.copy(alpha = barAlpha.value * (1f - exitValue)))
                )
            }
        }
    }
}
