package com.deliciousmeatpop.vrcd.library

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts the archives used by the VRCD release pipeline (.7z including
 * split volumes and password-protected meta archives, .zip).
 */
object ArchiveExtractor {

    fun isArchive(file: File): Boolean {
        val n = file.name.lowercase()
        return n.endsWith(".7z") || n.endsWith(".7z.001") || n.endsWith(".zip")
    }

    fun extract(
        archive: File,
        destDir: File,
        password: String? = null,
        onProgress: ((Int) -> Unit)? = null
    ): Result<File> {
        return try {
            destDir.mkdirs()
            val name = archive.name.lowercase()
            when {
                name.endsWith(".7z") || name.endsWith(".7z.001") ->
                    extractSevenZip(archive, destDir, password, onProgress)
                name.endsWith(".zip") -> extractZip(archive, destDir, onProgress)
                else -> throw IllegalArgumentException("Unsupported archive: ${archive.name}")
            }
            Result.success(destDir)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun extractSevenZip(
        archive: File,
        destDir: File,
        password: String?,
        onProgress: ((Int) -> Unit)?
    ) {
        var source = archive
        var temp: File? = null
        try {
            if (archive.name.lowercase().endsWith(".7z.001")) {
                // Split volumes are a plain concatenation of the parts.
                val base = archive.name.dropLast(4)
                val dir = archive.parentFile ?: error("Archive has no parent dir")
                val parts = dir.listFiles()
                    ?.filter { it.name.startsWith(base) && Regex("\\.7z\\.\\d{3}$").containsMatchIn(it.name) }
                    ?.sortedBy { it.name }
                    ?: emptyList()
                if (parts.isEmpty()) throw IllegalStateException("No parts for ${archive.name}")
                temp = File.createTempFile("joined-", ".7z", destDir)
                FileOutputStream(temp).use { out ->
                    parts.forEach { part -> part.inputStream().use { it.copyTo(out) } }
                }
                source = temp
            }

            val pw = password?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
            SevenZFile(source, pw).use { sevenZ ->
                val buffer = ByteArray(64 * 1024)
                val archiveSize = source.length().coerceAtLeast(1)
                var extracted = 0L
                var count = 0
                while (true) {
                    val entry = sevenZ.nextEntry ?: break
                    val target = safeChild(destDir, entry.name) ?: continue
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out ->
                            while (true) {
                                val read = sevenZ.read(buffer)
                                if (read < 0) break
                                if (read > 0) {
                                    out.write(buffer, 0, read)
                                    extracted += read
                                }
                            }
                        }
                    }
                    count++
                    if (count % 10 == 0) {
                        onProgress?.invoke(((extracted * 100) / archiveSize).toInt().coerceIn(0, 99))
                    }
                }
                onProgress?.invoke(100)
            }
        } finally {
            temp?.delete()
        }
    }

    private fun extractZip(archive: File, destDir: File, onProgress: ((Int) -> Unit)?) {
        ZipFile(archive).use { zip ->
            val entries = zip.entries
            val archiveSize = archive.length().coerceAtLeast(1)
            var extracted = 0L
            var count = 0
            while (entries.hasMoreElements()) {
                val entry: ZipArchiveEntry = entries.nextElement()
                val target = safeChild(destDir, entry.name) ?: continue
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(target).use { out -> extracted += input.copyTo(out) }
                    }
                }
                count++
                if (count % 10 == 0) {
                    onProgress?.invoke(((extracted * 100) / archiveSize).toInt().coerceIn(0, 99))
                }
            }
            onProgress?.invoke(100)
        }
    }

    /** Prevents zip-slip: entries may never escape the destination folder. */
    private fun safeChild(destDir: File, entryName: String): File? {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        val target = File(destDir, normalized).canonicalFile
        val root = destDir.canonicalFile
        return if (target == root || target.path.startsWith(root.path + File.separator)) target else null
    }
}
