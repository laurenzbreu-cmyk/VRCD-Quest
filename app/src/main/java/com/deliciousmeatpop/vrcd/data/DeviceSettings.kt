package com.deliciousmeatpop.vrcd.data

import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import com.deliciousmeatpop.vrcd.shizuku.ShizukuState
import com.deliciousmeatpop.vrcd.util.shellQuote

/**
 * Quest system settings that the desktop build changes over ADB. With Shizuku
 * the same `settings` commands run on the headset itself.
 */
object DeviceSettings {

    /** Same limit the platform uses for the global username setting. */
    private const val MAX_NAME_LENGTH = 32

    /**
     * Display name shown in VR multiplayer games
     * (`settings get global username`).
     */
    suspend fun multiplayerName(): Result<String> {
        if (ShizukuManager.state() != ShizukuState.GRANTED) {
            return Result.failure(IllegalStateException("Shizuku required"))
        }
        return try {
            val result = ShizukuManager.exec("settings get global username")
            if (!result.ok) {
                Result.failure(
                    IllegalStateException(result.output().ifBlank { "settings get failed" })
                )
            } else {
                val value = result.stdout.trim().removeSurrounding("\"").trim()
                Result.success(if (value == "null") "" else value)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun setMultiplayerName(raw: String): Result<Unit> {
        val name = raw.trim()
        if (name.isEmpty()) {
            return Result.failure(IllegalArgumentException("Name is empty"))
        }
        if (name.length > MAX_NAME_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Name is longer than $MAX_NAME_LENGTH characters")
            )
        }
        if (name.any { it == '\n' || it == '\r' || it == '\u0000' }) {
            return Result.failure(IllegalArgumentException("Name contains invalid characters"))
        }
        if (ShizukuManager.state() != ShizukuState.GRANTED) {
            return Result.failure(IllegalStateException("Shizuku required"))
        }
        return try {
            val result = ShizukuManager.exec(
                "settings put global username ${shellQuote(name)}"
            )
            val output = result.output()
            if (result.ok && !output.contains("Exception", ignoreCase = true)) {
                Result.success(Unit)
            } else {
                Result.failure(
                    IllegalStateException(output.ifBlank { "settings put failed" })
                )
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
