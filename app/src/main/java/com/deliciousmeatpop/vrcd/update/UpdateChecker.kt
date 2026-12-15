package com.deliciousmeatpop.vrcd.update

import android.content.Context
import com.deliciousmeatpop.vrcd.data.SettingsStore
import com.deliciousmeatpop.vrcd.install.Installer
import com.deliciousmeatpop.vrcd.logs.DeckLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String?,
    val htmlUrl: String,
    val size: Long
)

/**
 * GitHub-Releases based update check, same idea as the desktop build:
 * on launch, ask, then download and hand the APK to the installer.
 */
class UpdateChecker(
    private val context: Context,
    private val settings: SettingsStore
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun currentVersion(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
    } catch (_: Exception) {
        "0.0.0"
    }

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val owner = settings.updateRepoOwner
        val repo = settings.updateRepoName
        if (owner.isBlank() || repo.isBlank()) return@withContext null
        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "VRCyberDeck-Quest")
            .build()
        try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val json = JSONObject(response.body?.string() ?: return@withContext null)
                val tag = json.optString("tag_name").removePrefix("v").removePrefix("V")
                if (tag.isBlank() || compareVersions(tag, currentVersion()) <= 0) {
                    return@withContext null
                }
                val assets = json.optJSONArray("assets") ?: JSONArray()
                var apkUrl: String? = null
                var size = 0L
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url")
                        size = asset.optLong("size")
                    }
                }
                val info = UpdateInfo(
                    version = tag,
                    notes = json.optString("body"),
                    apkUrl = apkUrl,
                    htmlUrl = json.optString("html_url"),
                    size = size
                ).takeIf { apkUrl != null }
                DeckLog.i(
                    "Update",
                    if (info != null) "Update available: v${info.version}" else "No update (current v${currentVersion()})"
                )
                info
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadAndInstall(
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val url = info.apkUrl
                ?: return@withContext Result.failure(IllegalStateException("No APK asset in release"))
            DeckLog.i("Update", "Downloading update from $url")
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "updates")
                .apply { mkdirs() }
            val apk = File(dir, "vrcd-${info.version}.apk")
            download(url, apk, onProgress)
            DeckLog.i("Update", "Downloaded ${apk.absolutePath}")
            val installResult = Installer.installApk(context, apk)
            installResult.fold(
                {
                    DeckLog.i("Update", "Update install started for ${info.version}")
                },
                { t ->
                    DeckLog.e("Update", "Update install failed: ${t.message}")
                }
            )
            installResult
        } catch (t: Throwable) {
            DeckLog.e("Update", "Update download failed: ${t.message}")
            Result.failure(t)
        }
    }

    private fun download(url: String, dest: File, onProgress: (Int) -> Unit) {
        val request = Request.Builder().url(url).header("User-Agent", "VRCyberDeck-Quest").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            val body = response.body ?: throw IOException("Empty response for $url")
            val total = body.contentLength()
            val tmp = File(dest.parentFile, dest.name + ".partial")
            body.byteStream().use { input ->
                FileOutputStream(tmp, false).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100))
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

    companion object {
        fun compareVersions(a: String, b: String): Int {
            val left = a.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
            val right = b.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
            for (i in 0 until maxOf(left.size, right.size)) {
                val x = left.getOrElse(i) { 0 }
                val y = right.getOrElse(i) { 0 }
                if (x != y) return x.compareTo(y)
            }
            return 0
        }
    }
}
