package com.deliciousmeatpop.vrcd.install

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import com.deliciousmeatpop.vrcd.data.InstalledApp
import com.deliciousmeatpop.vrcd.logs.DeckLog
import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import com.deliciousmeatpop.vrcd.util.shellQuote
import kotlinx.coroutines.delay
import java.io.File

/**
 * Installs APKs and pushes OBB data on the Quest itself.
 *
 * With Shizuku we get the same powers the PC build had over ADB:
 *  - `pm install` for silent installs (APK streamed over stdin)
 *  - shell file operations for /sdcard/Android/obb/<pkg>
 * Without Shizuku we fall back to the system package installer for APKs
 * (user confirmation) and OBB copying is unavailable.
 */
object Installer {

    private const val PM = "/system/bin/pm"
    private const val MONKEY = "/system/bin/monkey"
    private const val AM = "/system/bin/am"
    private const val CMD = "/system/bin/cmd"

    /** Anything that is not a plain Android package name is rejected. */
    private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")

    /** Package name read from the APK itself, not from the library CSV. */
    fun packageNameOf(context: Context, apk: File): String? = try {
        context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)?.packageName
    } catch (_: Throwable) {
        null
    }

    /** Waits until the system installer actually finished (fallback flow). */
    suspend fun awaitInstall(
        context: Context,
        packageName: String,
        timeoutMs: Long = 180_000
    ): Boolean {
        if (packageName.isBlank()) return false
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isInstalled(context, packageName)) return true
            delay(1000)
        }
        return false
    }

    suspend fun installApk(context: Context, apk: File): Result<Unit> {
        if (!apk.exists()) {
            DeckLog.e("Installer", "APK not found: ${apk.name}")
            return Result.failure(IllegalArgumentException("APK not found: ${apk.name}"))
        }
        return when (ShizukuManager.state()) {
            ShizukuState.GRANTED -> installViaShizuku(apk)
            else -> openInstallerIntent(context, apk)
        }
    }

    private suspend fun installViaShizuku(apk: File): Result<Unit> {
        return try {
            val result = ShizukuManager.exec("$PM install -r -g ${quote(apk.absolutePath)}")
            val output = result.output()
            if (result.ok && !output.contains("Failure", ignoreCase = true)) {
                DeckLog.i("Installer", "pm install ok for ${apk.name}")
                Result.success(Unit)
            } else {
                DeckLog.e("Installer", "pm install failed for ${apk.name}: $output")
                Result.failure(IllegalStateException(output.ifBlank { "pm install failed" }))
            }
        } catch (t: Throwable) {
            DeckLog.e("Installer", "pm install threw for ${apk.name}: ${t.message}")
            Result.failure(t)
        }
    }

    private fun openInstallerIntent(context: Context, apk: File): Result<Unit> {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            DeckLog.i("Installer", "Opened system installer for ${apk.name}")
            Result.success(Unit)
        } catch (t: Throwable) {
            DeckLog.e("Installer", "Could not open installer intent: ${t.message}")
            Result.failure(t)
        }
    }

    /**
     * Copies an extracted OBB folder to /sdcard/Android/obb/<packageName>.
     * The source must live in the app's external files dir so the shell user
     * can read it.
     */
    suspend fun pushObb(srcDir: File, packageName: String): Result<Unit> {
        if (ShizukuManager.state() != ShizukuState.GRANTED) {
            return Result.failure(IllegalStateException("Shizuku required for OBB installation"))
        }
        if (!PACKAGE_NAME.matches(packageName)) {
            return Result.failure(IllegalArgumentException("Invalid package name: $packageName"))
        }
        if (!srcDir.isDirectory) {
            return Result.failure(IllegalArgumentException("OBB folder not found: $srcDir"))
        }
        val target = "/sdcard/Android/obb/$packageName"
        val cmd = buildString {
            append("mkdir -p /sdcard/Android/obb && ")
            append("rm -rf ${quote(target)} && ")
            append("mkdir -p ${quote(target)} && ")
            append("cp -r ${quote(srcDir.absolutePath)}/. ${quote(target)}/")
        }
        return try {
            val result = ShizukuManager.exec(cmd)
            if (!result.ok) {
                Result.failure(IllegalStateException(result.output().ifBlank { "OBB copy failed" }))
            } else {
                verifyObb(srcDir, target)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun verifyObb(srcDir: File, target: String): Result<Unit> {
        val localBytes = srcDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val check = ShizukuManager.exec(
            "find ${quote(target)} -type f -exec stat -c %s {} + 2>/dev/null | " +
                "awk '{s+=\$1} END {print s+0}'"
        )
        val remoteBytes = check.stdout.trim().toLongOrNull()
        return when {
            // `awk` is not guaranteed on every image; do not fail a copy that ran
            // fine just because the size could not be read back.
            remoteBytes == null -> {
                DeckLog.w("Installer", "OBB size could not be verified for $target")
                Result.success(Unit)
            }
            remoteBytes < localBytes -> Result.failure(
                IllegalStateException(
                    "OBB verification failed: expected $localBytes bytes, found $remoteBytes"
                )
            )
            else -> Result.success(Unit)
        }
    }

    suspend fun openApp(context: Context, packageName: String): Result<Unit> {
        if (!PACKAGE_NAME.matches(packageName)) {
            return Result.failure(IllegalArgumentException("Invalid package name: $packageName"))
        }
        // 2D apps expose a regular launcher intent.
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            try {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return Result.success(Unit)
            } catch (_: Throwable) {
                // fall through to the shell strategies below
            }
        }
        if (ShizukuManager.state() != ShizukuState.GRANTED) {
            return Result.failure(
                IllegalStateException("No launch intent for $packageName (Shizuku not granted)")
            )
        }
        // Quest VR apps often only declare com.oculus.intent.category.VR, so a
        // plain launcher intent is missing. The VR shell is the reliable route.
        val attempts = listOf(
            "$AM start -n com.oculus.vrshell/.MainActivity -d ${quote("apk://$packageName")}",
            "$MONKEY -p ${quote(packageName)} -c android.intent.category.LAUNCHER 1"
        )
        var lastError = ""
        for (command in attempts) {
            val result = ShizukuManager.exec(command)
            val output = result.output()
            if (result.ok && !looksFailed(output)) return Result.success(Unit)
            lastError = output
        }
        // Last resort: ask the package manager for the entry activity and start it.
        val resolved = ShizukuManager.exec("$CMD package resolve-activity --brief ${quote(packageName)}")
        val component = resolved.stdout.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.contains('/') }
        if (component != null) {
            val result = ShizukuManager.exec("$AM start -n ${quote(component)}")
            if (result.ok && !looksFailed(result.output())) return Result.success(Unit)
            lastError = result.output()
        }
        return Result.failure(
            IllegalStateException(lastError.ifBlank { "Could not launch $packageName" })
        )
    }

    private fun looksFailed(output: String): Boolean =
        output.contains("Error", ignoreCase = true) ||
            output.contains("Exception", ignoreCase = true) ||
            output.contains("No activities found", ignoreCase = true)

    suspend fun uninstall(packageName: String): Result<Unit> {
        if (!PACKAGE_NAME.matches(packageName)) {
            return Result.failure(IllegalArgumentException("Invalid package name: $packageName"))
        }
        return if (ShizukuManager.state() == ShizukuState.GRANTED) {
            val result = ShizukuManager.exec("$PM uninstall ${quote(packageName)}")
            if (result.ok && result.output().contains("Success")) Result.success(Unit)
            else Result.failure(IllegalStateException(result.output().ifBlank { "pm uninstall failed" }))
        } else {
            Result.failure(IllegalStateException("Shizuku required to uninstall silently"))
        }
    }

    fun listInstalledApps(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        return pm.getInstalledPackages(0).mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            val hasLaunch = pm.getLaunchIntentForPackage(info.packageName) != null
            if (!hasLaunch && !isSystem) return@mapNotNull null
            InstalledApp(
                label = pm.getApplicationLabel(appInfo).toString(),
                packageName = info.packageName,
                versionName = info.versionName,
                isSystem = isSystem
            )
        }.sortedWith(compareBy({ it.isSystem }, { it.label.lowercase() }))
    }

    fun isInstalled(context: Context, packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Exception) {
        false
    }

    /** Opens the system "install unknown apps" screen for this app. */
    fun openUnknownSourcesSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Throwable) {
            // Quest OS may not expose this screen
        }
    }

    /** Single-quoted shell argument; keeps odd characters out of `sh -c`. */
    private fun quote(value: String): String = shellQuote(value)
}
