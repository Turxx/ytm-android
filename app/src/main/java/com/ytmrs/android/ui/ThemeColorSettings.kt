package com.ytmrs.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** One ready-made theme colour. */
data class ThemeColorPreset(val label: String, val argb: Long)

val ThemeColorPresets = listOf(
    ThemeColorPreset("Red", 0xFFFF0033),
    ThemeColorPreset("Rose", 0xFFFF4D8D),
    ThemeColorPreset("Violet", 0xFF9B7BFF),
    ThemeColorPreset("Blue", 0xFF3D8BFF),
    ThemeColorPreset("Cyan", 0xFF22C3D6),
    ThemeColorPreset("Teal", 0xFF1FC8A9),
    ThemeColorPreset("Green", 0xFF3DDC84),
    ThemeColorPreset("Lime", 0xFFB6E33B),
    ThemeColorPreset("Amber", 0xFFFFB020),
    ThemeColorPreset("Orange", 0xFFFA6E1E),
)

/**
 * Theme colour picker for the Appearance page:
 * Album art (dynamic), ten preset colours, and any custom colour.
 */
@Composable
fun ThemeColorRow(
    selectedColor: Int?,
    onSelectAlbum: () -> Unit,
    onSelectColor: (Int) -> Unit
) {
    var customOpen by remember { mutableStateOf(false) }
    val selectedIsPreset = selectedColor != null &&
        ThemeColorPresets.any { it.argb.toInt() == selectedColor }
    val customSelected = selectedColor != null && !selectedIsPreset
    val customSwatch = selectedColor?.let { Color(it) } ?: Color(0xFF9B7BFF)

    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)) {
        Text(
            text = "Theme colour",
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 20.sp
        )
        Text(
            text = "Used across the app for controls, backgrounds and glass.",
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ColorSwatch(
                label = "Album",
                selected = selectedColor == null,
                onClick = onSelectAlbum,
                checkColor = Color.White
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            ThemeColorPresets.forEach { preset ->
                val argb = preset.argb.toInt()
                val color = Color(argb)
                ColorSwatch(
                    label = preset.label,
                    selected = selectedColor == argb,
                    onClick = { onSelectColor(argb) },
                    color = color,
                    checkColor = if (color.luminance() > 0.5f) Color.Black.copy(alpha = 0.85f)
                    else Color.White
                )
            }
            ColorSwatch(
                label = "Custom",
                selected = customSelected,
                onClick = { customOpen = true },
                color = if (customSelected) customSwatch else null,
                checkColor = if (customSwatch.luminance() > 0.5f) Color.Black.copy(alpha = 0.85f)
                else Color.White
            )
        }
    }

    if (customOpen) {
        CustomColorDialog(
            initial = customSwatch,
            onDismiss = { customOpen = false },
            onApply = { argb ->
                customOpen = false
                onSelectColor(argb)
            }
        )
    }
}

@Composable
private fun ColorSwatch(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    color: Color? = null,
    checkColor: Color = Color.White,
    content: (@Composable () -> Unit)? = null
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val circle = CircleShape
        val ring = if (selected) {
            Modifier.border(2.dp, MaterialTheme.colorScheme.onBackground, circle)
        } else {
            Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, circle)
        }
        val fill = if (color != null) {
            Modifier.background(color, circle)
        } else {
            Modifier.background(
                Brush.sweepGradient(
                    listOf(
                        Color(0xFFFF4D4D),
                        Color(0xFFFFC14D),
                        Color(0xFF4DFF88),
                        Color(0xFF4DD8FF),
                        Color(0xFF7A4DFF),
                        Color(0xFFFF4DD8),
                        Color(0xFFFF4D4D)
                    )
                ),
                circle
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(circle)
                .then(fill)
                .then(ring),
            contentAlignment = Alignment.Center
        ) {
            if (content != null) {
                content()
            } else if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = checkColor,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun CustomColorDialog(
    initial: Color,
    onDismiss: () -> Unit,
    onApply: (Int) -> Unit
) {
    val startHsv = remember(initial) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) }
    }
    var hue by remember(initial) { mutableFloatStateOf(startHsv[0]) }
    var sat by remember(initial) { mutableFloatStateOf(startHsv[1]) }
    var value by remember(initial) { mutableFloatStateOf(startHsv[2]) }
    val color = Color.hsv(
        hue = hue.coerceIn(0f, 360f),
        saturation = sat.coerceIn(0f, 1f),
        value = value.coerceIn(0f, 1f)
    )
    val hex = String.format(Locale.US, "#%06X", color.toArgb() and 0xFFFFFF)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom colour") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = hex,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Pick any hue, saturation and brightness.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                ColorSlider("Hue", hue, 0f..360f) { hue = it }
                ColorSlider("Saturation", sat, 0f..1f) { sat = it }
                ColorSlider("Brightness", value, 0f..1f) { value = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(color.toArgb()) }) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ColorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
