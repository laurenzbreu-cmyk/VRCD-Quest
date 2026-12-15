package com.deliciousmeatpop.vrcd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deliciousmeatpop.vrcd.data.TransferItem
import com.deliciousmeatpop.vrcd.data.TransferStage
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import com.deliciousmeatpop.vrcd.ui.theme.NeonAmber
import com.deliciousmeatpop.vrcd.ui.theme.NeonCyan
import com.deliciousmeatpop.vrcd.ui.theme.NeonGreen
import com.deliciousmeatpop.vrcd.ui.theme.NeonMagenta
import com.deliciousmeatpop.vrcd.ui.theme.PanelBorder
import com.deliciousmeatpop.vrcd.ui.theme.PanelDark
import com.deliciousmeatpop.vrcd.ui.theme.TextDim
import kotlinx.coroutines.delay

enum class Tab(val label: String) {
    LIBRARY("LIBRARY"),
    TRANSFERS("TRANSFERS"),
    APPS("APPS"),
    SETTINGS("SETTINGS")
}

@Composable
fun AppShell(vm: DeckViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.LIBRARY) }
    var introDone by rememberSaveable { mutableStateOf(false) }
    val transfers by vm.transfers.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val updateStatus by vm.updateStatus.collectAsStateWithLifecycle()
    val userName by vm.userName.collectAsStateWithLifecycle()
    val showIntro by vm.showIntro.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val shizuku by vm.shizuku.collectAsStateWithLifecycle()

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(4000)
            vm.consumeNotice()
        }
    }

    if (showIntro && !introDone) {
        BootIntro(
            userName = userName,
            libraryCount = games.size,
            shizukuReady = shizuku == ShizukuState.GRANTED,
            onDone = { introDone = true }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp)
    ) {
        Header(userName)
        Spacer(Modifier.height(12.dp))
        TransferStrip(transfers)
        notice?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "> $it",
                style = MaterialTheme.typography.labelSmall,
                color = NeonGreen
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                Tab.LIBRARY -> LibraryScreen(vm)
                Tab.TRANSFERS -> TransfersScreen(vm)
                Tab.APPS -> AppsScreen(vm)
                Tab.SETTINGS -> SettingsScreen(vm)
            }
        }
        Spacer(Modifier.height(10.dp))
        Dock(selected = tab, onSelect = { tab = it })
    }

    update?.let { info ->
        AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            containerColor = PanelDark,
            titleContentColor = NeonCyan,
            textContentColor = TextDim,
            title = {
                Text("UPDATE AVAILABLE", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column {
                    Text(
                        text = "v${info.version}",
                        color = NeonGreen,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (info.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = info.notes.take(1500),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (updateStatus.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = updateStatus,
                            color = NeonAmber,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                NeonButton(if (info.apkUrl != null) "INSTALL" else "RELEASE PAGE") {
                    if (info.apkUrl != null) vm.installUpdate(info) else vm.openReleasePage()
                }
            },
            dismissButton = {
                NeonButton("LATER", color = TextDim) { vm.dismissUpdate() }
            }
        )
    }
}

@Composable
private fun Header(userName: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "VR//CYBERDECK",
                style = MaterialTheme.typography.headlineMedium,
                color = NeonCyan
            )
            Text(
                text = "QUEST BUILD // ON-DEVICE SIDELOADER",
                style = MaterialTheme.typography.labelSmall,
                color = TextDim
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(NeonGreen)
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (userName.isNotBlank()) "USER // $userName" else "SYSTEM ONLINE",
                style = MaterialTheme.typography.labelSmall,
                color = NeonGreen
            )
        }
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .width(8.dp)
            .height(8.dp)
            .background(color, RoundedCornerShape(50))
    )
}

@Composable
private fun TransferStrip(transfers: List<TransferItem>) {
    val active = transfers.firstOrNull {
        it.stage == TransferStage.DOWNLOADING ||
            it.stage == TransferStage.EXTRACTING ||
            it.stage == TransferStage.INSTALLING
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, PanelBorder), RoundedCornerShape(4.dp))
            .background(
                Brush.horizontalGradient(listOf(PanelDark, Color(0xFF101028))),
                RoundedCornerShape(4.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "// TRANSFER_BUS",
            style = MaterialTheme.typography.labelSmall,
            color = NeonMagenta,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = active?.let { "${it.gameName} · ${it.stage.label} · ${it.progress}%" } ?: "IDLE",
            style = MaterialTheme.typography.labelSmall,
            color = if (active != null) NeonCyan else TextDim,
            maxLines = 1
        )
    }
}

@Composable
private fun Dock(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, PanelBorder), RoundedCornerShape(10.dp))
            .background(PanelDark, RoundedCornerShape(10.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Tab.entries.forEach { tab ->
            val active = tab == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) NeonCyan.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(
                            if (active) NeonCyan else TextDim.copy(alpha = 0.45f),
                            CircleShape
                        )
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) NeonCyan else TextDim
                )
            }
        }
    }
}
