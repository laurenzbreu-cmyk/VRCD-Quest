package com.deliciousmeatpop.vrcd.service

/**
 * Runs in a separate process with shell (ADB) identity, started by Shizuku.
 * This replaces the removed Shizuku.newProcess API.
 */
class DeckUserService : IDeckService.Stub() {

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            "$code\u0001$output\u0001"
        } catch (t: Throwable) {
            "-1\u0001\u0001${t.message ?: t.toString()}"
        }
    }

    override fun destroy() {
        System.exit(0)
    }
}
