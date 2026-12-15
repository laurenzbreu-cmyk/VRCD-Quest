package com.deliciousmeatpop.vrcd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deliciousmeatpop.vrcd.data.GameInfo
import com.deliciousmeatpop.vrcd.data.InstalledApp
import com.deliciousmeatpop.vrcd.data.ServerConfig
import com.deliciousmeatpop.vrcd.data.TransferItem
import com.deliciousmeatpop.vrcd.data.TransferStage
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import com.deliciousmeatpop.vrcd.ui.theme.NeonAmber
import com.deliciousmeatpop.vrcd.ui.theme.NeonCyan
import com.deliciousmeatpop.vrcd.ui.theme.NeonGreen
import com.deliciousmeatpop.vrcd.ui.theme.NeonMagenta
import com.deliciousmeatpop.vrcd.ui.theme.NeonRed
import com.deliciousmeatpop.vrcd.ui.theme.TextDim
import com.deliciousmeatpop.vrcd.ui.theme.TextPrimary

@Composable
fun LibraryScreen(vm: DeckViewModel) {
    val games by vm.games.collectAsStateWithLifecycle()
    val server by vm.server.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val status by vm.syncStatus.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<GameInfo?>(null) }

    val installedPackages = remember(installed) { installed.map { it.packageName }.toSet() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NeonButton(
                label = if (syncing) "SYNCING…" else "SYNC LIBRARY",
                enabled = !syncing && server.isConfigured
            ) { vm.syncLibrary() }
            Spacer(Modifier.width(12.dp))
            Text(
                text = status.ifBlank { "READY" },
                style = MaterialTheme.typography.labelSmall,
                color = TextDim,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${games.size} TITLES",
                style = MaterialTheme.typography.labelSmall,
                color = NeonCyan
            )
        }

        Spacer(Modifier.height(8.dp))

        if (!server.isConfigured) {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("NO SERVER CONFIGURED")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Open SETTINGS and add your server (base URI + archive password) to unlock the library.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDim
                )
            }
            return@Column
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("SEARCH") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        val filtered = remember(games, query) {
            if (query.isBlank()) games
            else games.filter {
                it.name.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true) ||
                    it.releaseName.contains(query, ignoreCase = true)
            }
        }

        if (filtered.isEmpty()) {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("NO MATCHES")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (games.isEmpty()) "Sync the library to load your titles."
                    else "Nothing matches \"$query\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDim
                )
            }
            return@Column
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 150.dp),
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            gridItems(items = filtered, key = { it.id }) { game ->
                GameTile(
                    game = game,
                    installed = game.packageName in installedPackages,
                    onClick = { selected = game }
                )
            }
        }
    }

    selected?.let { game ->
        GameDetailsDialog(
            game = game,
            installed = game.packageName in installedPackages,
            onInstall = {
                vm.download(game)
                selected = null
            },
            onOpen = {
                vm.openApp(game.packageName)
                selected = null
            },
            onDismiss = { selected = null }
        )
    }
}

@Composable
private fun GameTile(game: GameInfo, installed: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
    ) {
        Box {
            GameCover(
                game = game,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
            if (installed) {
                Text(
                    text = "ON DECK",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonGreen,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(NeonGreen.copy(alpha = 0.16f), RoundedCornerShape(3.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = game.name,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = listOf(game.version, game.size)
                .filter { it.isNotBlank() }
                .joinToString("  ·  "),
            style = MaterialTheme.typography.labelSmall,
            color = TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TransfersScreen(vm: DeckViewModel) {
    val transfers by vm.transfers.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NeonButton(
                label = "CLEAR DONE",
                enabled = transfers.any {
                    it.stage == TransferStage.COMPLETED || it.stage == TransferStage.ERROR
                }
            ) { vm.clearFinished() }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "${transfers.size} IN BUS",
                style = MaterialTheme.typography.labelSmall,
                color = NeonMagenta
            )
        }
        Spacer(Modifier.height(8.dp))
        if (transfers.isEmpty()) {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("TRANSFER_BUS")
                Spacer(Modifier.height(4.dp))
                Text("NO ACTIVE TRANSFERS", color = TextDim, style = MaterialTheme.typography.bodyMedium)
            }
            return@Column
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(items = transfers, key = { it.id }) { item ->
                TransferRow(
                    item = item,
                    onCancel = { vm.cancelTransfer(item.id) },
                    onRetry = { vm.retryTransfer(item.id) },
                    onOpen = { vm.openApp(item.packageName) }
                )
            }
        }
    }
}

private fun stageColor(stage: TransferStage): Color = when (stage) {
    TransferStage.QUEUED -> TextDim
    TransferStage.DOWNLOADING -> NeonCyan
    TransferStage.EXTRACTING -> NeonAmber
    TransferStage.INSTALLING -> NeonMagenta
    TransferStage.COMPLETED -> NeonGreen
    TransferStage.ERROR -> NeonRed
}

@Composable
private fun TransferRow(
    item: TransferItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit
) {
    val color = stageColor(item.stage)
    NeonCard(Modifier.fillMaxWidth(), borderColor = color.copy(alpha = 0.5f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.gameName,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(item.stage.label)
                        if (item.detail.isNotBlank()) append(" · ").append(item.detail)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                item.stage == TransferStage.COMPLETED && item.packageName.isNotBlank() ->
                    NeonButton("OPEN", color = NeonGreen, onClick = onOpen)
                item.stage == TransferStage.ERROR ->
                    NeonButton("RETRY", color = NeonAmber, onClick = onRetry)
                item.stage != TransferStage.COMPLETED ->
                    NeonButton("X", color = NeonRed, onClick = onCancel)
            }
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { item.progress / 100f },
            modifier = Modifier.fillMaxWidth(),
            color = color
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(
                text = "${item.progress}%",
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
            Spacer(Modifier.weight(1f))
            if (item.bytesPerSecond > 0) {
                Text(
                    text = "${formatBytes(item.bytesPerSecond)}/s  ${formatEta(item.etaSeconds)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextDim
                )
            }
        }
        item.error?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.labelSmall, color = NeonRed)
        }
    }
}

@Composable
fun AppsScreen(vm: DeckViewModel) {
    val shizuku by vm.shizuku.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        NeonCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("SHIZUKU", color = shizukuColor(shizuku))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = when (shizuku) {
                        ShizukuState.GRANTED -> "GRANTED"
                        ShizukuState.NOT_GRANTED -> "PERMISSION NEEDED"
                        ShizukuState.UNAVAILABLE -> "NOT RUNNING"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = shizukuColor(shizuku)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Shizuku gives this deck ADB-level access on the headset itself: silent APK installs, OBB copying and shell commands. Start Shizuku once (wireless debugging) and grant access here.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextDim
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton("REQUEST ACCESS", enabled = shizuku == ShizukuState.NOT_GRANTED) {
                    vm.requestShizuku()
                }
                NeonButton("REFRESH", color = NeonMagenta) { vm.refreshShizuku() }
                NeonButton("INSTALL SETTINGS", color = NeonAmber) { vm.openInstallSettings() }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("INSTALLED APPS")
            Spacer(Modifier.weight(1f))
            NeonButton("REFRESH", color = NeonMagenta) { vm.refreshApps() }
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(items = installed, key = { it.packageName }) { app ->
                AppRow(
                    app = app,
                    onOpen = { vm.openApp(app.packageName) },
                    onUninstall = { vm.uninstall(app.packageName) }
                )
            }
        }
    }
}

private fun shizukuColor(state: ShizukuState): Color = when (state) {
    ShizukuState.GRANTED -> NeonGreen
    ShizukuState.NOT_GRANTED -> NeonAmber
    ShizukuState.UNAVAILABLE -> NeonRed
}

@Composable
private fun AppRow(app: InstalledApp, onOpen: () -> Unit, onUninstall: () -> Unit) {
    NeonCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName + (app.versionName?.let { "  ·  v$it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            NeonButton("OPEN") { onOpen() }
            if (!app.isSystem) {
                Spacer(Modifier.width(6.dp))
                NeonButton("UNINSTALL", color = NeonRed) { onUninstall() }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: DeckViewModel) {
    val server by vm.server.collectAsStateWithLifecycle()
    var baseUri by remember(server) { mutableStateOf(server.baseUri) }
    var password by remember(server) { mutableStateOf(server.password) }
    var apiKey by remember(server) { mutableStateOf(server.apiKey) }
    var json by rememberSaveable { mutableStateOf("") }
    val logEndpoint by vm.logEndpoint.collectAsStateWithLifecycle()
    val logStatus by vm.logStatus.collectAsStateWithLifecycle()
    val updateStatus by vm.updateStatus.collectAsStateWithLifecycle()
    var endpointField by remember(logEndpoint) { mutableStateOf(logEndpoint) }
    val userName by vm.userName.collectAsStateWithLifecycle()
    val shizuku by vm.shizuku.collectAsStateWithLifecycle()
    val showIntro by vm.showIntro.collectAsStateWithLifecycle()
    var nameField by remember(userName) { mutableStateOf(userName) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("SERVER")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = baseUri,
                    onValueChange = { baseUri = it },
                    label = { Text("BASE URI") },
                    placeholder = { Text("https://your-server.example/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("ARCHIVE PASSWORD") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API KEY (OPTIONAL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("SAVE") {
                        vm.saveServer(ServerConfig(baseUri, password, apiKey))
                    }
                    NeonButton("SAVE + SYNC", color = NeonMagenta) {
                        vm.saveServer(ServerConfig(baseUri, password, apiKey))
                        vm.syncLibrary()
                    }
                }
            }
        }
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("IMPORT SERVER JSON")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = json,
                    onValueChange = { json = it },
                    label = { Text("{\"baseUri\":\"…\",\"password\":\"…\"}") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                NeonButton("IMPORT", enabled = json.isNotBlank()) {
                    if (vm.importServerJson(json)) json = ""
                }
            }
        }
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("UPDATES")
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeonButton("CHECK NOW") { vm.checkForUpdates() }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = updateStatus.ifBlank { "GitHub releases" },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextDim,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("LOGS")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = endpointField,
                    onValueChange = { endpointField = it },
                    label = { Text("LOG ENDPOINT (OPTIONAL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("EXPORT") { vm.exportLogs() }
                    NeonButton(
                        "UPLOAD",
                        color = NeonMagenta,
                        enabled = endpointField.isNotBlank()
                    ) {
                        vm.setLogEndpoint(endpointField)
                        vm.uploadLogs()
                    }
                }
                if (logStatus.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = logStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonGreen,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("MULTIPLAYER NAME")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Display name other players see in VR multiplayer games.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDim
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = nameField,
                    onValueChange = { nameField = it },
                    label = { Text("DISPLAY NAME") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeonButton("SAVE", enabled = nameField.isNotBlank()) {
                        vm.saveUserName(nameField)
                    }
                    Spacer(Modifier.width(8.dp))
                    NeonButton("REFRESH", color = NeonMagenta) { vm.refreshUserName() }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (shizuku == ShizukuState.GRANTED) {
                            "CURRENT: ${userName.ifBlank { "[unset]" }}"
                        } else {
                            "SHIZUKU REQUIRED"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (shizuku == ShizukuState.GRANTED) TextDim else NeonAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("INTERFACE")
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeonButton(
                        label = if (showIntro) "INTRO: ON" else "INTRO: OFF",
                        color = if (showIntro) NeonGreen else TextDim
                    ) { vm.setShowIntro(!showIntro) }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Boot animation when the app starts",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextDim
                    )
                }
            }
        }
        item {
            NeonCard(Modifier.fillMaxWidth()) {
                SectionLabel("ABOUT")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "VR CyberDeck for Meta Quest · v0.1.3\nOn-device sideloader built on Shizuku. No PC required.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDim
                )
            }
        }
    }
}
