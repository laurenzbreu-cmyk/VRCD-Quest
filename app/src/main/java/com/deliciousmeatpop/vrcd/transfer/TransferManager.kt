package com.deliciousmeatpop.vrcd.transfer

import android.content.Context
import android.os.SystemClock
import com.deliciousmeatpop.vrcd.data.GameInfo
import com.deliciousmeatpop.vrcd.data.SettingsStore
import com.deliciousmeatpop.vrcd.data.TransferItem
import com.deliciousmeatpop.vrcd.data.TransferStage
import com.deliciousmeatpop.vrcd.install.Installer
import com.deliciousmeatpop.vrcd.library.ArchiveExtractor
import com.deliciousmeatpop.vrcd.library.LibraryClient
import com.deliciousmeatpop.vrcd.logs.DeckLog
import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs downloads + extraction + installation in parallel (max 5), like the
 * desktop build's transfer bus. One item = one library release.
 */
object TransferManager {

    private const val MAX_PARALLEL = 5

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(MAX_PARALLEL)
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _items = MutableStateFlow<List<TransferItem>>(emptyList())
    val items: StateFlow<List<TransferItem>> = _items.asStateFlow()

    private var appContext: Context? = null
    private var library: LibraryClient? = null
    private var settings: SettingsStore? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        settings = SettingsStore.get(context)
        library = LibraryClient(context, settings!!)
        ShizukuManager.init(context)
    }

    fun enqueue(game: GameInfo) {
        if (appContext == null) return
        if (jobs[game.id]?.isActive == true) return
        putItem(
            TransferItem(
                id = game.id,
                gameName = game.name,
                packageName = game.packageName,
                stage = TransferStage.QUEUED
            )
        )
        DeckLog.i("Transfer", "Queued ${game.name} (${game.packageName})")
        jobs[game.id] = scope.launch {
            try {
                semaphore.withPermit { runItem(game) }
            } finally {
                jobs.remove(game.id)
            }
        }    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        jobs.remove(id)
        updateItem(id) {
            it.copy(stage = TransferStage.ERROR, error = "Cancelled", progress = 0)
        }
    }

    fun retry(game: GameInfo) {
        removeItem(game.id)
        enqueue(game)
    }

    fun clearCompleted() {
        _items.update { list -> list.filter { it.stage != TransferStage.COMPLETED } }
    }

    fun remove(id: String) {
        cancel(id)
        removeItem(id)
    }

    private suspend fun runItem(game: GameInfo) {
        val context = appContext ?: return
        val library = library ?: return
        try {
            val root = downloadRoot(context)
            val dest = File(root, sanitize(game.releaseName.ifBlank { game.name }))
            dest.mkdirs()

            setStage(game.id, TransferStage.DOWNLOADING, "Preparing download")
            var speed = 0L
            var lastTick = SystemClock.elapsedRealtime()
            var lastBytes = 0L
            library.downloadRelease(game, dest) { done, total ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastTick >= 500) {
                    speed = if (now > lastTick) (done - lastBytes) * 1000 / (now - lastTick) else 0
                    lastTick = now
                    lastBytes = done
                }
                val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
                val eta = if (speed > 0 && total > done) (total - done) / speed else -1L
                updateItem(game.id) {
                    it.copy(
                        stage = TransferStage.DOWNLOADING,
                        progress = pct,
                        bytesPerSecond = speed,
                        etaSeconds = eta,
                        detail = "Downloading"
                    )
                }
            }

            setStage(game.id, TransferStage.EXTRACTING, "Extracting archives")
            var guard = 0
            var archives = findArchives(dest)
            while (archives.isNotEmpty() && guard++ < 5) {
                for (archive in archives) {
                    setStage(game.id, TransferStage.EXTRACTING, "Extracting ${archive.name}")
                    ArchiveExtractor.extract(archive, dest, null).getOrThrow()
                    archive.delete()
                }
                archives = findArchives(dest)
            }

            setStage(game.id, TransferStage.INSTALLING, "Installing APK")
            val apks = dest.walkTopDown()
                .filter { it.isFile && it.extension.equals("apk", true) }
                .toList()
            if (apks.isEmpty()) throw IllegalStateException("No APK found in release folder")
            apks.forEachIndexed { index, apk ->
                updateItem(game.id) {
                    it.copy(detail = "Installing ${apk.name} (${index + 1}/${apks.size})")
                }
                Installer.installApk(context, apk).getOrThrow()
            }

            val packageName = game.packageName.ifBlank { detectPackageFromObb(dest) }
            val obbDir = findObbDir(dest, packageName)
            if (obbDir != null) {
                if (packageName.isBlank()) throw IllegalStateException("OBB found but package name unknown")
                setStage(game.id, TransferStage.INSTALLING, "Copying OBB data")
                Installer.pushObb(obbDir, packageName).getOrThrow()
            }

            updateItem(game.id) {
                it.copy(stage = TransferStage.COMPLETED, progress = 100, detail = "Installed", etaSeconds = -1)
            }
            DeckLog.i("Transfer", "Completed ${game.name}")
        } catch (e: CancellationException) {
            updateItem(game.id) {
                it.copy(stage = TransferStage.ERROR, error = "Cancelled", detail = "")
            }
            throw e
        } catch (t: Throwable) {
            DeckLog.e("Transfer", "Failed ${game.name}", t)
            updateItem(game.id) {
                it.copy(
                    stage = TransferStage.ERROR,
                    error = t.message ?: t.toString(),
                    detail = ""
                )
            }
        }
    }

    fun downloadRoot(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "downloads").apply { mkdirs() }
    }

    private fun findArchives(root: File): List<File> =
        root.walkTopDown().filter { it.isFile && ArchiveExtractor.isArchive(it) }.toList()

    private fun findObbDir(root: File, packageName: String): File? {
        if (packageName.isNotBlank()) {
            root.walkTopDown()
                .firstOrNull { it.isDirectory && it.name == packageName }
                ?.let { return it }
        }
        val obbFiles = root.walkTopDown().filter { it.isFile && it.name.endsWith(".obb", true) }.toList()
        if (obbFiles.isEmpty()) return null
        val parent = obbFiles.first().parentFile
        if (parent != null && parent != root) return parent
        // OBB files sit next to the APK: stage them so we don't copy the APKs too.
        val staging = File(root, ".obb-staging")
        staging.mkdirs()
        obbFiles.forEach { it.copyTo(File(staging, it.name), overwrite = true) }
        return staging
    }

    private fun detectPackageFromObb(root: File): String {
        val obb = root.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".obb", true) } ?: return ""
        val match = Regex("^(?:main|patch)\\.\\d+\\.(.+)\\.obb$").find(obb.name) ?: return ""
        return match.groupValues[1]
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "release" }

    private fun putItem(item: TransferItem) {
        _items.update { list -> list.filterNot { it.id == item.id } + item }
    }

    private fun removeItem(id: String) {
        _items.update { list -> list.filterNot { it.id == id } }
    }

    private fun updateItem(id: String, transform: (TransferItem) -> TransferItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun setStage(id: String, stage: TransferStage, detail: String = "") {
        updateItem(id) { it.copy(stage = stage, detail = detail) }
    }
}
