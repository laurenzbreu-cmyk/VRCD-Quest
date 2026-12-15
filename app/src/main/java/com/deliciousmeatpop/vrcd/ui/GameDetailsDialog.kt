package com.deliciousmeatpop.vrcd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.deliciousmeatpop.vrcd.data.GameInfo
import com.deliciousmeatpop.vrcd.ui.theme.NeonAmber
import com.deliciousmeatpop.vrcd.ui.theme.NeonCyan
import com.deliciousmeatpop.vrcd.ui.theme.NeonGreen
import com.deliciousmeatpop.vrcd.ui.theme.TextDim
import com.deliciousmeatpop.vrcd.ui.theme.TextPrimary
import java.io.File

/**
 * Launcher-style detail sheet: big cover, metadata, description and the
 * per-release note that ships inside the library archive.
 */
@Composable
fun GameDetailsDialog(
    game: GameInfo,
    installed: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val note = remember(game.notePath) {
        runCatching {
            File(game.notePath).takeIf { it.isFile }?.readText()?.trim()
        }.getOrNull()
    }

    Dialog(onDismissRequest = onDismiss) {
        NeonCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp),
            borderColor = NeonCyan.copy(alpha = 0.55f)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row {
                    GameCover(
                        game = game,
                        modifier = Modifier
                            .width(150.dp)
                            .aspectRatio(1f)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = game.name,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = game.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        val meta = listOfNotNull(
                            game.version.takeIf { it.isNotBlank() }?.let { "vc $it" },
                            game.size.takeIf { it.isNotBlank() },
                            game.lastUpdated.takeIf { it.isNotBlank() }
                        )
                        meta.forEach {
                            Text(
                                text = "· $it",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextDim
                            )
                        }
                        if (game.downloads > 0) {
                            Text(
                                text = "· ${game.downloads.toInt()} downloads",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextDim
                            )
                        }
                        if (installed) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "ON DECK",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonGreen
                            )
                        }
                    }
                }

                if (game.description.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    SectionLabel("DESCRIPTION", color = NeonCyan)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = game.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }

                if (!note.isNullOrBlank()) {
                    Spacer(Modifier.height(14.dp))
                    SectionLabel("NOTE", color = NeonAmber)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeonAmber
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (installed) {
                        NeonButton("OPEN", color = NeonGreen, onClick = onOpen)
                    }
                    NeonButton(
                        label = if (installed) "REINSTALL" else "INSTALL",
                        color = NeonCyan,
                        onClick = onInstall
                    )
                    NeonButton("CLOSE", color = TextDim, onClick = onDismiss)
                }
            }
        }
    }
}
