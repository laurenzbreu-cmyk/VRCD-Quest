package com.deliciousmeatpop.vrcd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.deliciousmeatpop.vrcd.data.GameInfo
import com.deliciousmeatpop.vrcd.ui.theme.NeonCyan
import com.deliciousmeatpop.vrcd.ui.theme.PanelBorder
import com.deliciousmeatpop.vrcd.ui.theme.PanelDark
import com.deliciousmeatpop.vrcd.ui.theme.TextDim
import java.io.File
import java.util.Locale

@Composable
fun NeonCard(
    modifier: Modifier = Modifier,
    borderColor: Color = PanelBorder,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(4.dp))
            .background(PanelDark, RoundedCornerShape(4.dp))
            .padding(12.dp),
        content = content
    )
}

@Composable
fun SectionLabel(text: String, color: Color = MaterialTheme.colorScheme.secondary) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = color
    )
}

/**
 * Cover art from the library's `.meta/thumbnails` folder. Falls back to the
 * game's initials so a missing or stale thumbnail never leaves an empty hole.
 */
@Composable
fun GameCover(game: GameInfo, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF12122A)),
        contentAlignment = Alignment.Center
    ) {
        if (game.thumbnailPath.isNotBlank()) {
            AsyncImage(
                model = File(game.thumbnailPath),
                contentDescription = game.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initials(game.name),
                style = MaterialTheme.typography.displaySmall,
                color = NeonCyan.copy(alpha = 0.65f)
            )
        }
    }
}

private fun initials(name: String): String =
    name.split(' ', '-', '_', ':', '.')
        .filter { it.isNotBlank() }
        .take(2)
        .map { it.first().uppercaseChar() }
        .joinToString("")
        .ifBlank { "??" }

@Composable
fun NeonButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = NeonCyan,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .border(
                BorderStroke(1.dp, if (enabled) color else PanelBorder),
                RoundedCornerShape(4.dp)
            )
            .background(
                if (enabled) color.copy(alpha = 0.12f) else Color.Transparent,
                RoundedCornerShape(4.dp)
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) color else TextDim
        )
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.size - 1) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}

fun formatEta(seconds: Long): String {
    if (seconds < 0) return ""
    val minutes = seconds / 60
    val secs = seconds % 60
    return if (minutes > 0) "${minutes}m ${secs}s" else "${secs}s"
}
