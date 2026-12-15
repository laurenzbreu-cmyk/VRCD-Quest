package com.deliciousmeatpop.vrcd.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.deliciousmeatpop.vrcd.data.ShellResult
import com.deliciousmeatpop.vrcd.service.DeckUserService
import com.deliciousmeatpop.vrcd.service.IDeckService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

enum class ShizukuState { UNAVAILABLE, NOT_GRANTED, GRANTED }

/**
 * Thin wrapper around Shizuku: on-device ADB-level shell without a PC.
 *
 * Shizuku 13 removed `Shizuku.newProcess`, so privileged commands run in a
 * UserService process (see [DeckUserService]) that Shizuku starts with shell
 * identity.
 */
object ShizukuManager {

    /** Bumped by the activity when a permission request returns, so UIs can refresh. */
    val permissionRevision = MutableStateFlow(0)

    private var appContext: Context? = null
    private val serviceRef = MutableStateFlow<IDeckService?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            serviceRef.value = IDeckService.Stub.asInterface(binder)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceRef.value = null
        }
    }

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        bindIfPossible()
    }

    fun state(): ShizukuState = try {
        when {
            !Shizuku.pingBinder() -> ShizukuState.UNAVAILABLE
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuState.GRANTED
            else -> ShizukuState.NOT_GRANTED
        }
    } catch (_: Throwable) {
        ShizukuState.UNAVAILABLE
    }

    fun requestPermission(requestCode: Int = 0) {
        try {
            Shizuku.requestPermission(requestCode)
        } catch (_: Throwable) {
            // Shizuku not running / listener not registered
        }
    }

    fun bindIfPossible() {
        val context = appContext ?: return
        if (state() != ShizukuState.GRANTED || serviceRef.value != null) return
        runCatching { Shizuku.bindUserService(userServiceArgs(context), connection) }
    }

    fun unbind() {
        val context = appContext ?: return
        runCatching { Shizuku.unbindUserService(userServiceArgs(context), connection, true) }
        serviceRef.value = null
    }

    private fun userServiceArgs(context: Context) =
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, DeckUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("deck")
            .debuggable(false)
            .version(1)

    suspend fun exec(command: String): ShellResult = withContext(Dispatchers.IO) {
        val service = awaitService()
        decode(service.exec(command))
    }

    private suspend fun awaitService(): IDeckService {
        serviceRef.value?.let { return it }
        check(state() == ShizukuState.GRANTED) {
            "Shizuku is not running or permission was not granted"
        }
        bindIfPossible()
        // withTimeout would throw a TimeoutCancellationException, which callers
        // mistake for a user cancellation. Report it as a plain error instead.
        return withTimeoutOrNull(20_000) { serviceRef.filterNotNull().first() }
            ?: error("Shizuku user service did not start within 20s")
    }

    private fun decode(raw: String): ShellResult {
        val parts = raw.split('\u0001', limit = 3)
        val code = parts.getOrNull(0)?.toIntOrNull() ?: -1
        return ShellResult(code, parts.getOrNull(1) ?: "", parts.getOrNull(2) ?: "")
    }
}
