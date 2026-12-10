package com.deliciousmeatpop.vrcd.logs

import android.content.Context
import android.os.Build
import android.util.Log
import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Small in-memory log ring so logs exist even without logcat access. */
object DeckLog {
    private const val MAX_LINES = 500
    private val lines = ArrayDeque<String>()

    fun i(tag: String, message: String) = add("I", tag, message)
    fun w(tag: String, message: String) = add("W", tag, message)
    fun e(tag: String, message: String, throwable: Throwable? = null) {
        Log.e(tag, message, throwable)
        add("E", tag, message + (throwable?.let { " :: ${it.message}" } ?: ""))
    }

    private fun add(level: String, tag: String, message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(lines) {
            lines.addLast("$stamp $level/$tag: $message")
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    fun dump(): String = synchronized(lines) { lines.joinToString("\n") }
}

object LogService {

    suspend fun buildLog(context: Context): File = withContext(Dispatchers.IO) {
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        val builder = StringBuilder()
        builder.appendLine("== VR CyberDeck (Quest) log ==")
        builder.appendLine("time:    ${Date()}")
        builder.appendLine("app:     $version (${context.packageName})")
        builder.appendLine(
            "device:  ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        )
        builder.appendLine("shizuku: ${ShizukuManager.state()}")
        builder.appendLine()
        builder.appendLine("== app log ==")
        builder.appendLine(DeckLog.dump())

        if (ShizukuManager.state() == ShizukuState.GRANTED) {
            builder.appendLine()
            builder.appendLine("== logcat (last 3000 lines) ==")
            val logcat = runCatching { ShizukuManager.exec("logcat -d -t 3000") }.getOrNull()
            builder.appendLine(logcat?.stdout?.takeLast(60_000) ?: "(unavailable)")
        }

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "logs")
            .apply { mkdirs() }
        File(dir, "vrcd-log-$stamp.txt").apply { writeText(builder.toString()) }
    }

    suspend fun upload(file: File, endpoint: String): Result<String> = withContext(Dispatchers.IO) {
        if (endpoint.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No log endpoint configured"))
        }
        try {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    file.name,
                    file.asRequestBody("text/plain".toMediaType())
                )
                .build()
            val request = Request.Builder()
                .url(endpoint)
                .post(body)
                .header("User-Agent", "VRCyberDeck-Quest")
                .build()
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
                .newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        Result.failure(IllegalStateException("HTTP ${response.code}: ${text.take(200)}"))
                    } else {
                        Result.success(text.ifBlank { endpoint })
                    }
                }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
