package com.ftw.ring.camera

import android.content.Context

data class SyncAuthorization(val optedIn: Boolean = false, val endpoint: String = "")

class SyncAuthorizationStore(context: Context) {
    private val preferences = context.getSharedPreferences("ftw-ring-sync-authorization", Context.MODE_PRIVATE)
    fun read() = SyncAuthorization(preferences.getBoolean(KEY_OPT_IN, false), preferences.getString(KEY_ENDPOINT, "") ?: "")
    fun write(value: SyncAuthorization) = preferences.edit().putBoolean(KEY_OPT_IN, value.optedIn).putString(KEY_ENDPOINT, value.endpoint).apply()
    companion object { private const val KEY_OPT_IN = "opted_in"; private const val KEY_ENDPOINT = "endpoint" }
}
