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
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Runs downloads + extraction + installation in parallel (max 5), like the
 * desktop build's transfer bus. One item = one library release.
 */
object TransferManager {

    private const val MAX_PARALLEL = 5
    private const val OBB_STAGING = ".obb-staging"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(MAX_PARALLEL)
    private val jobs = ConcurrentHashMap<String, Job>()

    /** Kept so a failed transfer can be retried without the UI holding the game. */
    private val games = ConcurrentHashMap<String, GameInfo>()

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

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                semaphore.withPermit { runItem(game) }
            } finally {
                coroutineContext[Job]?.let { jobs.remove(game.id, it) }
            }
        }
        if (jobs.putIfAbsent(game.id, job) != null) {
            job.cancel()
            return
        }
        games[game.id] = game
        putItem(
            TransferItem(
                id = game.id,
                gameName = game.name,
                packageName = game.packageName,
                stage = TransferStage.QUEUED
            )
        )
        DeckLog.i("Transfer", "Queued ${game.name} (${game.packageName})")
        job.start()
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        updateItem(id) {
            it.copy(stage = TransferStage.ERROR, error = "Cancelled", progress = 0, detail = "")
        }
    }

    fun retry(id: String) {
        val game = games[id] ?: return
        removeItem(id)
        enqueue(game)
    }

    fun clearFinished() {
        _items.update { list ->
            list.filter { it.stage != TransferStage.COMPLETED && it.stage != TransferStage.ERROR }
        }
    }

    fun remove(id: String) {
        jobs.remove(id)?.cancel()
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
                    updateItem(game.id) {
                        it.copy(progress = 0, detail = "Extracting ${archive.name}")
                    }
                    ArchiveExtractor.extract(archive, dest, null) { percent ->
                        updateItem(game.id) {
                            it.copy(progress = percent, detail = "Extracting ${archive.name}")
                        }
                    }.getOrThrow()
                    archive.delete()
                    deleteSplitParts(archive)
                }
                archives = findArchives(dest)
            }

            val apks = dest.walkTopDown()
                .filter { it.isFile && it.extension.equals("apk", true) }
                .toList()
            if (apks.isEmpty()) throw IllegalStateException("No APK found in release folder")

            // Read the package name from the APK itself: the library column can be
            // stale, and a wrong name puts the OBB data in a folder the game never
            // looks at.
            val packageName = apks.firstNotNullOfOrNull { Installer.packageNameOf(context, it) }
                ?: game.packageName.ifBlank { detectPackageFromObb(dest) }
            val obbFiles = findObbFiles(dest)
            val obbDir = resolveObbDir(dest, packageName, obbFiles)
            val shizuku = ShizukuManager.state() == ShizukuState.GRANTED

            if (obbDir != null && !shizuku) {
                throw IllegalStateException(
                    "This release ships OBB data, which needs Shizuku to copy. " +
                        "Start Shizuku, grant access, then retry."
                )
            }
            if (!shizuku && packageName.isBlank()) {
                throw IllegalStateException(
                    "Could not determine the package name of ${apks.first().name}"
                )
            }

            setStage(game.id, TransferStage.INSTALLING, "Installing APK")
            if (shizuku) {
                apks.forEachIndexed { index, apk ->
                    updateItem(game.id) {
                        it.copy(detail = "Installing ${apk.name} (${index + 1}/${apks.size})")
                    }
                    Installer.installApk(context, apk).getOrThrow()
                }
            } else {
                // Without Shizuku the system installer shows a dialog; wait for the
                // user instead of reporting success straight away.
                val apk = chooseInstallerApk(apks)
                updateItem(game.id) {
                    it.copy(detail = "Confirm the install dialog on the headset")
                }
                Installer.installApk(context, apk).getOrThrow()
                if (!Installer.awaitInstall(context, packageName)) {
                    throw IllegalStateException("Install was not confirmed (${apk.name})")
                }
            }

            if (obbDir != null) {
                setStage(game.id, TransferStage.INSTALLING, "Copying OBB data")
                Installer.pushObb(obbDir, packageName).getOrThrow()
            }

            cleanupRelease(dest)
            updateItem(game.id) {
                it.copy(
                    stage = TransferStage.COMPLETED,
                    progress = 100,
                    detail = "Installed",
                    etaSeconds = -1,
                    error = null
                )
            }
            DeckLog.i("Transfer", "Completed ${game.name}")
        } catch (e: TimeoutCancellationException) {
            DeckLog.e("Transfer", "Timed out ${game.name}", e)
            updateItem(game.id) {
                it.copy(stage = TransferStage.ERROR, error = e.message ?: "Timed out", detail = "")
            }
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

    /** Removes the extracted release so a 20 GB game does not stay on the headset. */
    private fun cleanupRelease(dest: File) {
        val bytes = dest.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        if (dest.deleteRecursively()) {
            DeckLog.i("Transfer", "Removed ${dest.name} (${bytes / (1024 * 1024)} MB)")
        } else {
            DeckLog.w("Transfer", "Could not fully remove ${dest.absolutePath}")
        }
    }

    /** Split volumes: only `.001` is an archive, the remaining parts are left behind. */
    private fun deleteSplitParts(archive: File) {
        if (!archive.name.lowercase().endsWith(".7z.001")) return
        val base = archive.name.dropLast(4)
        archive.parentFile?.listFiles()
            ?.filter { it.name.startsWith(base) && Regex("\\.7z\\.\\d{3}$").containsMatchIn(it.name) }
            ?.forEach { it.delete() }
    }

    private fun findObbFiles(root: File): List<File> =
        root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".obb", true) }
            .filterNot { it.absolutePath.contains("$OBB_STAGING${File.separator}") }
            .toList()

    /**
     * Picks the folder to push: the package-named folder when the release is laid
     * out that way, otherwise a staging folder holding only the OBB files (so the
     * APKs next to them are not copied into /sdcard/Android/obb).
     */
    private fun resolveObbDir(dest: File, packageName: String, obbFiles: List<File>): File? {
        if (obbFiles.isEmpty()) return null
        val parents = obbFiles.mapNotNull { it.parentFile }.distinct()
        val single = parents.singleOrNull()
        if (single != null && single != dest && single.name == packageName) return single

        val staging = File(dest, OBB_STAGING)
        staging.deleteRecursively()
        staging.mkdirs()
        obbFiles.forEach { it.copyTo(File(staging, it.name), overwrite = true) }
        return staging
    }

    private fun chooseInstallerApk(apks: List<File>): File =
        apks.firstOrNull {
            !it.name.contains("split", ignoreCase = true) &&
                !it.name.startsWith("config", ignoreCase = true)
        } ?: apks.first()

    private fun detectPackageFromObb(root: File): String {
        val obb = root.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".obb", true) }
            ?: return ""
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
