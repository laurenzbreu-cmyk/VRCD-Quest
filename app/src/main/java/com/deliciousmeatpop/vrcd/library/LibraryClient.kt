package com.deliciousmeatpop.vrcd.library

import android.content.Context
import com.deliciousmeatpop.vrcd.data.GameInfo
import com.deliciousmeatpop.vrcd.data.LibraryResult
import com.deliciousmeatpop.vrcd.data.ServerConfig
import com.deliciousmeatpop.vrcd.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Talks to a VRCD library server (the same HTTP endpoint the desktop build
 * reaches through rclone's HTTP backend):
 *
 *   GET <baseUri>/meta.7z          password-protected library index
 *   GET <baseUri>/<md5(release)>/  directory with the release's split archives
 *
 * Authentication is the X-API-Key header, exactly like the original.
 */
class LibraryClient(
    private val context: Context,
    private val settings: SettingsStore
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val dataDir: File get() = File(context.filesDir, "vrp-data").apply { mkdirs() }
    private val cacheFile: File get() = File(dataDir, "games.json")

    fun sanitizeBaseUri(raw: String): String {
        var value = raw.trim()
        while (value.length >= 2 &&
            (value.first() == '"' || value.first() == '\'') &&
            value.last() == value.first()
        ) {
            value = value.substring(1, value.length - 1).trim()
        }
        return value.trimEnd('/')
    }

    suspend fun sync(onProgress: (Int, String) -> Unit = { _, _ -> }): LibraryResult =
        withContext(Dispatchers.IO) {
            val cfg = settings.serverConfig()
            require(cfg.baseUri.isNotBlank()) { "Server address is empty" }
            require(cfg.password.isNotBlank()) { "Server password is empty" }
            val base = sanitizeBaseUri(cfg.baseUri)

            val metaFile = File(dataDir, "meta.7z")
            onProgress(0, "Downloading library index")
            downloadToFile("$base/meta.7z", cfg.apiKey, metaFile) { done, total ->
                val pct = if (total > 0) ((done * 100) / total).toInt() else 0
                onProgress(pct, "Downloading library index")
            }

            onProgress(100, "Extracting library index")
            val extractDir = File(dataDir, "meta")
            extractDir.deleteRecursively()
            extractDir.mkdirs()
            val password = decodePassword(cfg.password)
            ArchiveExtractor.extract(metaFile, extractDir, password, null).getOrThrow()
            metaFile.delete()

            val gameList = findGameList(extractDir)
                ?: error("The library archive did not contain a game list")
            val games = parseGameList(gameList, extractDir)
            saveCached(games)
            settings.lastSyncAt = System.currentTimeMillis()
            onProgress(100, "Library synced: ${games.size} titles")
            LibraryResult(games, extractDir)
        }

    fun loadCached(): List<GameInfo> {
        if (!cacheFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(cacheFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                GameInfo(
                    name = o.optString("name"),
                    packageName = o.optString("packageName"),
                    version = o.optString("version"),
                    size = o.optString("size"),
                    lastUpdated = o.optString("lastUpdated"),
                    releaseName = o.optString("releaseName"),
                    downloads = o.optDouble("downloads", 0.0),
                    description = o.optString("description"),
                    thumbnailPath = o.optString("thumbnailPath"),
                    notePath = o.optString("notePath")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCached(games: List<GameInfo>) {
        val arr = JSONArray()
        games.forEach { g ->
            arr.put(
                JSONObject()
                    .put("name", g.name)
                    .put("packageName", g.packageName)
                    .put("version", g.version)
                    .put("size", g.size)
                    .put("lastUpdated", g.lastUpdated)
                    .put("releaseName", g.releaseName)
                    .put("downloads", g.downloads)
                    .put("description", g.description)
                    .put("thumbnailPath", g.thumbnailPath)
                    .put("notePath", g.notePath)
            )
        }
        cacheFile.parentFile?.mkdirs()
        val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(cacheFile)) {
            tmp.copyTo(cacheFile, overwrite = true)
            tmp.delete()
        }
    }

    data class RemoteFile(val name: String, val url: String, val size: Long)

    /** Downloads a release folder into [destDir] and returns the folder. */
    suspend fun downloadRelease(
        game: GameInfo,
        destDir: File,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val cfg = settings.serverConfig()
        val base = sanitizeBaseUri(cfg.baseUri)
        val releaseName = game.releaseName.ifBlank { game.name }
        val hash = md5(releaseName + "\n")
        val dirUrl = "$base/$hash/"

        destDir.mkdirs()
        val files = listDirectory(dirUrl, cfg.apiKey)
        if (files.isEmpty()) throw IOException("No files listed at $dirUrl")

        val total = files.sumOf { if (it.size > 0) it.size else 0L }
        var alreadyDone = 0L
        onProgress(0, total)

        for (file in files) {
            val name = file.name
            if (name.isBlank() || name.contains('/') || name.contains('\\') ||
                name == "." || name == ".."
            ) {
                throw IOException("Refusing unsafe file name from server: '$name'")
            }
            val dest = File(destDir, name)
            if (dest.exists() && file.size > 0 && dest.length() == file.size) {
                alreadyDone += dest.length()
                onProgress(alreadyDone, total)
                continue
            }
            val before = alreadyDone
            downloadResumable(file.url, cfg.apiKey, dest) { done ->
                onProgress(before + done, total)
            }
            alreadyDone += dest.length()
        }
        destDir
    }

    private fun listDirectory(dirUrl: String, apiKey: String): List<RemoteFile> {
        val request = Request.Builder().url(dirUrl).apply {
            if (apiKey.isNotBlank()) header("X-API-Key", apiKey)
        }.build()

        val html = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} while listing $dirUrl")
            }
            response.body?.string().orEmpty()
        }

        val baseUri = URI(dirUrl)
        val basePath = baseUri.path?.trimEnd('/') ?: return emptyList()
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RemoteFile>()

        val hrefs = Regex("href\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { it.groupValues[1] }
            .toList()

        for (href in hrefs) {
            if (href.startsWith("?") || href.startsWith("#")) continue
            val resolved = try {
                baseUri.resolve(href)
            } catch (_: Exception) {
                continue
            }
            if (resolved.scheme != baseUri.scheme) continue
            val path = resolved.path ?: continue
            if (path.trimEnd('/') == basePath) continue // the directory itself
            val parent = path.substringBeforeLast('/').trimEnd('/')
            if (parent != basePath) continue // not a direct child
            val name = URLDecoder.decode(path.substringAfterLast('/'), "UTF-8")
            if (name.isBlank() || !seen.add(name)) continue
            val size = headSize(resolved.toString(), apiKey)
            result.add(RemoteFile(name, resolved.toString(), size))
        }
        return result
    }

    private fun headSize(url: String, apiKey: String): Long {
        val head = try {
            val req = Request.Builder().url(url).head().apply {
                if (apiKey.isNotBlank()) header("X-API-Key", apiKey)
            }.build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.header("Content-Length")?.toLongOrNull() ?: -1L else -1L
            }
        } catch (_: Exception) {
            -1L
        }
        // Not every server answers HEAD. Without a size the progress bar stays at
        // 0 % and already-complete files are downloaded again, so fall back to a
        // one-byte ranged GET and read the size from Content-Range.
        return if (head >= 0) head else rangedSize(url, apiKey)
    }

    private fun rangedSize(url: String, apiKey: String): Long = try {
        val req = Request.Builder().url(url).header("Range", "bytes=0-0").apply {
            if (apiKey.isNotBlank()) header("X-API-Key", apiKey)
        }.build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                -1L
            } else {
                resp.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
                    ?: if (resp.code == 200) resp.header("Content-Length")?.toLongOrNull() ?: -1L else -1L
            }
        }
    } catch (_: Exception) {
        -1L
    }

    private fun downloadToFile(
        url: String,
        apiKey: String,
        dest: File,
        onProgress: (Long, Long) -> Unit
    ) {
        val request = Request.Builder().url(url).apply {
            if (apiKey.isNotBlank()) header("X-API-Key", apiKey)
        }.build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            val body = response.body ?: throw IOException("Empty response for $url")
            val total = body.contentLength()
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".partial")
            body.byteStream().use { input ->
                FileOutputStream(tmp, false).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        done += read
                        onProgress(done, total)
                    }
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun downloadResumable(
        url: String,
        apiKey: String,
        dest: File,
        onBytes: (Long) -> Unit
    ) {
        val partial = File(dest.parentFile, dest.name + ".partial")
        val existing = if (partial.exists()) partial.length() else 0L
        val request = Request.Builder().url(url).apply {
            if (apiKey.isNotBlank()) header("X-API-Key", apiKey)
            if (existing > 0) header("Range", "bytes=$existing-")
        }.build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            val append = existing > 0 && response.code == 206
            if (!append && partial.exists()) partial.delete()
            val start = if (append) existing else 0L
            val body = response.body ?: throw IOException("Empty response for $url")
            body.byteStream().use { input ->
                FileOutputStream(partial, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = start
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        done += read
                        onBytes(done)
                    }
                }
            }
        }

        if (dest.exists()) dest.delete()
        if (!partial.renameTo(dest)) {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        }
    }

    private fun findGameList(dir: File): File? =
        dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith("amelist.txt", ignoreCase = true) }

    private fun parseGameList(file: File, extractDir: File): List<GameInfo> {
        val lines = file.readLines()
        if (lines.isEmpty()) return emptyList()
        val columns = lines.first().split(';').map { it.trim() }
        fun index(name: String) = columns.indexOf(name)

        val nameIdx = index("Game Name")
        val pkgIdx = index("Package Name")
        val versionIdx = index("Version Code")
        val sizeIdx = index("Size (MB)")
        val updatedIdx = index("Last Updated")
        val releaseIdx = index("Release Name")
        val downloadsIdx = index("Downloads")
        val descriptionIdx = index("Description")

        val thumbnailDir = File(extractDir, ".meta/thumbnails")
        val games = ArrayList<GameInfo>()

        for (line in lines.drop(1)) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(';')
            if (parts.size < columns.size) continue
            fun value(i: Int) = if (i in parts.indices) parts[i].trim() else ""
            val name = value(nameIdx)
            val pkg = value(pkgIdx)
            if (name.isBlank() || pkg.isBlank()) continue
            val release = value(releaseIdx)
            val thumb = File(thumbnailDir, "$pkg.jpg")
            games.add(
                GameInfo(
                    name = name,
                    packageName = pkg,
                    version = value(versionIdx),
                    size = value(sizeIdx).let { if (it.isBlank()) "" else "$it MB" },
                    lastUpdated = value(updatedIdx),
                    releaseName = release,
                    downloads = value(downloadsIdx).toDoubleOrNull() ?: 0.0,
                    description = value(descriptionIdx),
                    thumbnailPath = if (thumb.exists()) thumb.absolutePath else "",
                    notePath = if (release.isNotBlank()) {
                        File(extractDir, ".meta/notes/$release.txt").absolutePath
                    } else ""
                )
            )
        }
        return games
    }

    private fun decodePassword(raw: String): String? {
        if (raw.isBlank()) return null
        return try {
            val decoded = Base64.getDecoder().decode(raw)
            String(decoded, Charsets.UTF_8)
        } catch (_: Exception) {
            raw
        }
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
