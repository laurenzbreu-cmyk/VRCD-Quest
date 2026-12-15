package com.deliciousmeatpop.vrcd.service

/**
 * Runs in a separate process with shell (ADB) identity, started by Shizuku.
 * This replaces the removed Shizuku.newProcess API.
 */
class DeckUserService : IDeckService.Stub() {

    override fun exec(command: String): String {
        return try {
            // Absolute path: the user service process has no guaranteed PATH.
            val process = ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            // Binder transactions are capped at ~1 MB; `logcat -d` blows past that.
            val clipped = if (output.length > MAX_OUTPUT_CHARS) {
                output.takeLast(MAX_OUTPUT_CHARS)
            } else {
                output
            }
            "$code\u0001$clipped\u0001"
        } catch (t: Throwable) {
            "-1\u0001\u0001${t.message ?: t.toString()}"
        }
    }

    override fun destroy() {
        System.exit(0)
    }

    private companion object {
        const val MAX_OUTPUT_CHARS = 200_000
    }
}
