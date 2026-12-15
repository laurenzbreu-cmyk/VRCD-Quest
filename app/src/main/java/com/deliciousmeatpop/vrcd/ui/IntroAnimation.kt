package com.deliciousmeatpop.vrcd.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deliciousmeatpop.vrcd.ui.theme.NeonCyan
import com.deliciousmeatpop.vrcd.ui.theme.NeonGreen
import com.deliciousmeatpop.vrcd.ui.theme.NeonMagenta
import com.deliciousmeatpop.vrcd.ui.theme.TextDim
import com.deliciousmeatpop.vrcd.ui.theme.VoidBlack
import kotlinx.coroutines.delay

/**
 * Hacker-console boot sequence, ported from the desktop build's intro:
 * scanlines, glitched title and a typed boot log. Tap anywhere to skip.
 */
@Composable
fun BootIntro(
    userName: String,
    libraryCount: Int,
    shizukuReady: Boolean,
    onDone: () -> Unit
) {
    val lines = remember(userName, libraryCount, shizukuReady) {
        listOf(
            "> mount /dev/cyberdeck ........ ok",
            "> shizuku bridge .............. ${if (shizukuReady) "linked" else "offline"}",
            "> operator .................... ${userName.ifBlank { "n30_operator" }}",
            "> library index ............... $libraryCount titles",
            "> render pipeline ............. neon",
            "> systems nominal"
        )
    }
    var visible by remember { mutableIntStateOf(0) }
    var chars by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }

    fun finish() {
        if (finished) return
        finished = true
        onDone()
    }

    LaunchedEffect(Unit) {
        for (index in lines.indices) {
            visible = index + 1
            chars = 0
            while (chars < lines[index].length) {
                delay(10)
                chars++
            }
            delay(120)
        }
        delay(600)
        finish()
    }

    val glitch = rememberInfiniteTransition(label = "intro")
    val jitter by glitch.animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(90, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "jitter"
    )
    val scan by glitch.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scan"
    )

    val typedFraction = if (visible == 0) 0f else {
        val current = lines[visible - 1]
        val progress = if (current.isEmpty()) 1f else chars.toFloat() / current.length
        ((visible - 1) + progress.coerceIn(0f, 1f)) / lines.size
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBlack)
            .clickable { finish() }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            var y = 0f
            while (y < size.height) {
                drawLine(Color(0x1200F0FF), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += 5f
            }
            val scanY = size.height * scan
            drawRect(
                color = Color(0x3300F0FF),
                topLeft = Offset(0f, scanY),
                size = Size(size.width, 3f)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.8f)
        ) {
            Box {
                Text(
                    text = "VR//CYBERDECK",
                    color = NeonMagenta.copy(alpha = 0.55f),
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    modifier = Modifier.offset(x = (jitter + 2f).dp, y = 1.dp)
                )
                Text(
                    text = "VR//CYBERDECK",
                    color = NeonCyan,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    modifier = Modifier.offset(x = jitter.dp)
                )
            }
            Text(
                text = "QUEST BUILD // ON-DEVICE SIDELOADER",
                style = MaterialTheme.typography.labelSmall,
                color = TextDim
            )
            Spacer(Modifier.height(26.dp))
            lines.take(visible).forEachIndexed { index, line ->
                val shown = if (index == visible - 1) line.take(chars) else line
                val last = index == lines.lastIndex
                Text(
                    text = shown,
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        last && shown.length == line.length -> NeonGreen
                        last -> TextDim
                        else -> NeonCyan.copy(alpha = 0.85f)
                    }
                )
            }
            Spacer(Modifier.height(22.dp))
            LinearProgressIndicator(
                progress = { typedFraction },
                modifier = Modifier.fillMaxWidth(),
                color = NeonGreen
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "TAP TO SKIP",
                style = MaterialTheme.typography.labelSmall,
                color = TextDim.copy(alpha = 0.7f)
            )
        }
    }
}
