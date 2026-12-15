package com.deliciousmeatpop.vrcd.data

import android.content.Context
import org.json.JSONObject

/**
 * Persistent app settings. Mirrors the parts of VRCD's settings that matter on
 * a Quest: server credentials (base URI + archive password + optional API key)
 * plus transfer preferences.
 */
class SettingsStore private constructor(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("vrcd-settings", Context.MODE_PRIVATE)

    var baseUri: String
        get() = prefs.getString(KEY_BASE_URI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_BASE_URI, value.trim()).apply()

    var password: String
        get() = prefs.getString(KEY_PASSWORD, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PASSWORD, value.trim()).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var lastSyncAt: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC, value).apply()

    var downloadSpeedLimitKb: Int
        get() = prefs.getInt(KEY_SPEED_LIMIT, 0)
        set(value) = prefs.edit().putInt(KEY_SPEED_LIMIT, value).apply()

    var updateRepoOwner: String
        get() = prefs.getString(KEY_UPDATE_OWNER, DEFAULT_UPDATE_OWNER) ?: DEFAULT_UPDATE_OWNER
        set(value) = prefs.edit().putString(KEY_UPDATE_OWNER, value.trim()).apply()

    var updateRepoName: String
        get() = prefs.getString(KEY_UPDATE_REPO, DEFAULT_UPDATE_REPO) ?: DEFAULT_UPDATE_REPO
        set(value) = prefs.edit().putString(KEY_UPDATE_REPO, value.trim()).apply()

    var logEndpoint: String
        get() = prefs.getString(KEY_LOG_ENDPOINT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LOG_ENDPOINT, value.trim()).apply()

    var showIntro: Boolean
        get() = prefs.getBoolean(KEY_SHOW_INTRO, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_INTRO, value).apply()

    fun serverConfig(): ServerConfig = ServerConfig(baseUri, password, apiKey)

    fun saveServerConfig(config: ServerConfig) {
        prefs.edit()
            .putString(KEY_BASE_URI, config.baseUri.trim())
            .putString(KEY_PASSWORD, config.password.trim())
            .putString(KEY_API_KEY, config.apiKey.trim())
            .apply()
    }

    /**
     * Accepts the same JSON shape VRCD uses for a server config
     * ({"baseUri": "...", "password": "..."}) with an optional "apiKey".
     * Returns null when the text is not usable.
     */
    fun importServerJson(raw: String): ServerConfig? {
        return try {
            val json = JSONObject(raw)
            val baseUri = json.optString("baseUri").trim()
            val password = json.optString("password").trim()
            val apiKey = json.optString("apiKey").trim()
            if (baseUri.isEmpty() || password.isEmpty()) null
            else ServerConfig(baseUri, password, apiKey)
        } catch (_: Exception) {
            null
        }
    }

    fun exportServerJson(): String = JSONObject()
        .put("baseUri", baseUri)
        .put("password", password)
        .put("apiKey", apiKey)
        .toString(2)

    companion object {
        private const val KEY_BASE_URI = "baseUri"
        private const val KEY_PASSWORD = "password"
        private const val KEY_API_KEY = "apiKey"
        private const val KEY_LAST_SYNC = "lastSyncAt"
        private const val KEY_SPEED_LIMIT = "speedLimitKb"
        private const val KEY_UPDATE_OWNER = "updateRepoOwner"
        private const val KEY_UPDATE_REPO = "updateRepoName"
        private const val KEY_LOG_ENDPOINT = "logEndpoint"
        private const val KEY_SHOW_INTRO = "showIntro"

        // The desktop build's repo has no APK asset, so pointing the update check
        // there silently disabled it. This is the Quest port's own repo.
        private const val DEFAULT_UPDATE_OWNER = "laurenzbreu-cmyk"
        private const val DEFAULT_UPDATE_REPO = "VRCD-Quest"

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context).also { instance = it }
            }
    }
}
