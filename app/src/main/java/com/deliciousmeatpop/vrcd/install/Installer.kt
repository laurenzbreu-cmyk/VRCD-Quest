package com.deliciousmeatpop.vrcd.install

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.deliciousmeatpop.vrcd.data.InstalledApp
import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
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

    suspend fun installApk(context: Context, apk: File): Result<Unit> {
        if (!apk.exists()) return Result.failure(IllegalArgumentException("APK not found: ${apk.name}"))
        return when (ShizukuManager.state()) {
            ShizukuState.GRANTED -> installViaShizuku(apk)
            else -> openInstallerIntent(context, apk)
        }
    }

    private suspend fun installViaShizuku(apk: File): Result<Unit> {
        return try {
            val path = apk.absolutePath.replace("\"", "\\\"")
            val result = ShizukuManager.exec("pm install -r -g \"$path\"")
            val output = result.output()
            if (result.ok && !output.contains("Failure", ignoreCase = true)) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException(output.ifBlank { "pm install failed" }))
            }
        } catch (t: Throwable) {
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
            Result.success(Unit)
        } catch (t: Throwable) {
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
        if (!srcDir.isDirectory) {
            return Result.failure(IllegalArgumentException("OBB folder not found: ${srcDir}"))
        }
        val target = "/sdcard/Android/obb/$packageName"
        val src = srcDir.absolutePath.replace("\"", "\\\"")
        val cmd = buildString {
            append("mkdir -p \"/sdcard/Android/obb\" && ")
            append("rm -rf \"$target\" && ")
            append("mkdir -p \"$target\" && ")
            append("cp -r \"$src/.\" \"$target/\"")
        }
        return try {
            val result = ShizukuManager.exec(cmd)
            if (!result.ok) {
                Result.failure(IllegalStateException(result.output().ifBlank { "OBB copy failed" }))
            } else {
                val localBytes = srcDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                val remote = ShizukuManager.exec(
                    "find \"$target\" -type f -exec stat -c %s {} + | awk '{s+=\$1} END {print s+0}'"
                )
                val remoteBytes = remote.stdout.trim().toLongOrNull()
                if (remoteBytes != null && remoteBytes < localBytes) {
                    Result.failure(
                        IllegalStateException(
                            "OBB verification failed: expected $localBytes bytes, found $remoteBytes"
                        )
                    )
                } else {
                    Result.success(Unit)
                }
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun openApp(context: Context, packageName: String): Result<Unit> {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            return try {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
        if (ShizukuManager.state() != ShizukuState.GRANTED) {
            return Result.failure(IllegalStateException("No launch intent for $packageName"))
        }
        val result = ShizukuManager.exec(
            "monkey -p $packageName -c android.intent.category.LAUNCHER 1"
        )
        return if (result.ok) Result.success(Unit)
        else Result.failure(IllegalStateException(result.output()))
    }

    suspend fun uninstall(packageName: String): Result<Unit> {
        return if (ShizukuManager.state() == ShizukuState.GRANTED) {
            val result = ShizukuManager.exec("pm uninstall $packageName")
            if (result.ok && result.stdout.contains("Success")) Result.success(Unit)
            else Result.failure(IllegalStateException(result.output()))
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
}
