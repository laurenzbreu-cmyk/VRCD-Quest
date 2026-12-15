package com.deliciousmeatpop.vrcd.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deliciousmeatpop.vrcd.data.GameInfo
import com.deliciousmeatpop.vrcd.data.InstalledApp
import com.deliciousmeatpop.vrcd.data.DeviceSettings
import com.deliciousmeatpop.vrcd.data.ServerConfig
import com.deliciousmeatpop.vrcd.data.SettingsStore
import com.deliciousmeatpop.vrcd.data.TransferItem
import com.deliciousmeatpop.vrcd.install.Installer
import com.deliciousmeatpop.vrcd.library.LibraryClient
import com.deliciousmeatpop.vrcd.logs.DeckLog
import com.deliciousmeatpop.vrcd.logs.LogService
import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import com.deliciousmeatpop.vrcd.transfer.TransferManager
import com.deliciousmeatpop.vrcd.update.UpdateChecker
import com.deliciousmeatpop.vrcd.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DeckViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore.get(app)
    private val library = LibraryClient(app, settings)

    private val _server = MutableStateFlow(settings.serverConfig())
    val server: StateFlow<ServerConfig> = _server.asStateFlow()

    private val _games = MutableStateFlow(library.loadCached())
    val games: StateFlow<List<GameInfo>> = _games.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _syncStatus = MutableStateFlow("")
    val syncStatus: StateFlow<String> = _syncStatus.asStateFlow()

    private val _shizuku = MutableStateFlow(ShizukuManager.state())
    val shizuku: StateFlow<ShizukuState> = _shizuku.asStateFlow()

    private val _installed = MutableStateFlow<List<InstalledApp>>(emptyList())
    val installed: StateFlow<List<InstalledApp>> = _installed.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _userName = MutableStateFlow("")
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _showIntro = MutableStateFlow(settings.showIntro)
    val showIntro: StateFlow<Boolean> = _showIntro.asStateFlow()

    private val updateChecker = UpdateChecker(app, settings)
    private val _update = MutableStateFlow<UpdateInfo?>(null)
    val update: StateFlow<UpdateInfo?> = _update.asStateFlow()
    private val _updateStatus = MutableStateFlow("")
    val updateStatus: StateFlow<String> = _updateStatus.asStateFlow()
    private var dismissedUpdateVersion: String? = null

    private val _logEndpoint = MutableStateFlow(settings.logEndpoint)
    val logEndpoint: StateFlow<String> = _logEndpoint.asStateFlow()
    private val _logStatus = MutableStateFlow("")
    val logStatus: StateFlow<String> = _logStatus.asStateFlow()

    val transfers: StateFlow<List<TransferItem>> = TransferManager.items

    init {
        TransferManager.init(app)
        refreshApps()
        refreshUserName()
        viewModelScope.launch {
            ShizukuManager.permissionRevision.collect {
                _shizuku.value = ShizukuManager.state()
                ShizukuManager.bindIfPossible()
                refreshUserName()
            }
        }
        checkForUpdates()
    }

    fun saveServer(config: ServerConfig) {
        settings.saveServerConfig(config)
        _server.value = config
        _notice.value = "Server configuration saved"
    }

    fun importServerJson(raw: String): Boolean {
        val config = settings.importServerJson(raw)
        if (config == null) {
            _notice.value = "Invalid server JSON"
            return false
        }
        saveServer(config)
        return true
    }

    fun syncLibrary() {
        if (_syncing.value) return
        val config = _server.value
        if (!config.isConfigured) {
            _syncStatus.value = "Configure a server first"
            return
        }
        viewModelScope.launch {
            _syncing.value = true
            _syncStatus.value = "Starting sync…"
            try {
                val result = library.sync { _, status -> _syncStatus.value = status }
                _games.value = result.games
                _syncStatus.value = "Synced ${result.games.size} titles"
            } catch (t: Throwable) {
                _syncStatus.value = "Sync failed: ${t.message}"
            } finally {
                _syncing.value = false
            }
        }
    }

    fun download(game: GameInfo) {
        TransferManager.enqueue(game)
        _notice.value = "Queued ${game.name}"
    }

    fun cancelTransfer(id: String) = TransferManager.cancel(id)
    fun retryTransfer(id: String) = TransferManager.retry(id)
    fun clearFinished() = TransferManager.clearFinished()

    fun requestShizuku() {
        ShizukuManager.requestPermission()
        _notice.value = "Check the system dialog to grant Shizuku access"
    }

    fun refreshShizuku() {
        _shizuku.value = ShizukuManager.state()
        ShizukuManager.bindIfPossible()
    }

    /** Multiplayer display name, read from the headset when Shizuku is granted. */
    fun refreshUserName() {
        viewModelScope.launch {
            _userName.value = DeviceSettings.multiplayerName().getOrDefault("")
        }
    }

    fun saveUserName(name: String) {
        viewModelScope.launch {
            val result = DeviceSettings.setMultiplayerName(name)
            result.fold(
                {
                    _userName.value = name.trim()
                    _notice.value = "Multiplayer name saved"
                },
                { _notice.value = "Name not saved: ${it.message}" }
            )
        }
    }

    fun setShowIntro(enabled: Boolean) {
        settings.showIntro = enabled
        _showIntro.value = enabled
    }

    fun refreshApps() {
        viewModelScope.launch {
            _installed.value = withContext(Dispatchers.IO) {
                Installer.listInstalledApps(getApplication())
            }
        }
    }

    fun openApp(packageName: String) {
        viewModelScope.launch {
            val result = Installer.openApp(getApplication(), packageName)
            result.exceptionOrNull()?.let { _notice.value = "Open failed: ${it.message}" }
        }
    }

    fun openInstallSettings() {
        Installer.openUnknownSourcesSettings(getApplication())
    }

    fun uninstall(packageName: String) {
        viewModelScope.launch {
            val result = Installer.uninstall(packageName)
            _notice.value = result.exceptionOrNull()?.message ?: "Uninstalled $packageName"
            refreshApps()
        }
    }

    fun consumeNotice() {
        _notice.value = null
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _updateStatus.value = "Checking for updates…"
            val info = updateChecker.check()
            _updateStatus.value = if (info == null) "Up to date (v${updateChecker.currentVersion()})" else ""
            if (info != null && info.version != dismissedUpdateVersion) {
                _update.value = info
            }
        }
    }

    fun dismissUpdate() {
        dismissedUpdateVersion = _update.value?.version
        _update.value = null
    }

    fun installUpdate(info: UpdateInfo? = null) {
        val update = info ?: _update.value
        if (update == null) {
            _updateStatus.value = "No update to install"
            return
        }
        DeckLog.i("Update", "Install button pressed for v${update.version}")
        viewModelScope.launch {
            _updateStatus.value = "Downloading update…"
            val result = updateChecker.downloadAndInstall(update) { percent ->
                _updateStatus.value = "Downloading update… $percent%"
            }
            _updateStatus.value = result.fold(
                { "Update ready – install prompt opened" },
                { "Update failed: ${it.message}" }
            )
            if (result.isSuccess) _update.value = null
        }
    }

    fun openReleasePage() {
        val url = _update.value?.htmlUrl ?: return
        runCatching {
            getApplication<Application>().startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun setLogEndpoint(value: String) {
        settings.logEndpoint = value
        _logEndpoint.value = value
    }

    fun exportLogs() {
        viewModelScope.launch {
            _logStatus.value = "Collecting logs…"
            val file = LogService.buildLog(getApplication())
            _logStatus.value = "Saved: ${file.absolutePath}"
        }
    }

    fun uploadLogs() {
        viewModelScope.launch {
            _logStatus.value = "Collecting logs…"
            val file = LogService.buildLog(getApplication())
            val result = LogService.upload(file, settings.logEndpoint)
            _logStatus.value = result.fold(
                { "Uploaded: $it" },
                { "Upload failed: ${it.message}" }
            )
        }
    }
}
