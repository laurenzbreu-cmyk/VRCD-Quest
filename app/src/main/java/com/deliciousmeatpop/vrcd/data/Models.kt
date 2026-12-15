package com.deliciousmeatpop.vrcd.data

import java.io.File

data class ServerConfig(
    val baseUri: String = "",
    val password: String = "",
    val apiKey: String = ""
) {
    val isConfigured: Boolean get() = baseUri.isNotBlank() && password.isNotBlank()
}

data class GameInfo(
    val name: String,
    val packageName: String,
    val version: String = "",
    val size: String = "",
    val lastUpdated: String = "",
    val releaseName: String = "",
    val downloads: Double = 0.0,
    val description: String = "",
    val thumbnailPath: String = "",
    val notePath: String = ""
) {
    /**
     * Unique per release, not per package: the library lists several releases of
     * the same game, so a package-only id would collide in the transfer queue and
     * in Compose's LazyColumn keys (which throws on duplicates).
     */
    val id: String
        get() = buildString {
            append(packageName.ifBlank { name })
            if (releaseName.isNotBlank()) append('#').append(releaseName)
        }
}

enum class TransferStage(val label: String) {
    QUEUED("QUEUED"),
    DOWNLOADING("DOWNLOADING"),
    EXTRACTING("EXTRACTING"),
    INSTALLING("INSTALLING"),
    COMPLETED("COMPLETED"),
    ERROR("ERROR")
}

data class TransferItem(
    val id: String,
    val gameName: String,
    val packageName: String,
    val stage: TransferStage = TransferStage.QUEUED,
    val progress: Int = 0,
    val detail: String = "",
    val bytesPerSecond: Long = 0L,
    val etaSeconds: Long = -1L,
    val error: String? = null,
    val downloadPath: String = ""
)

data class ShellResult(val exitCode: Int, val stdout: String, val stderr: String) {
    val ok: Boolean get() = exitCode == 0

    fun output(): String = buildString {
        if (stdout.isNotBlank()) append(stdout.trim())
        if (stderr.isNotBlank()) {
            if (isNotEmpty()) append('\n')
            append(stderr.trim())
        }
    }
}

data class InstalledApp(
    val label: String,
    val packageName: String,
    val versionName: String?,
    val isSystem: Boolean
)

data class LibraryResult(
    val games: List<GameInfo>,
    val extractedDir: File
)
