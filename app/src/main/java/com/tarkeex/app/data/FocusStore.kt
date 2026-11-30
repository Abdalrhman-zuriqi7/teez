package com.tarkeex.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "tarkeex_settings")

data class FocusSettings(
    val sessionEndTime: Long = 0L,
    val blockedPackages: Set<String> = emptySet(),
    val strictCommitment: Boolean = false
) {
    val isActive: Boolean get() = sessionEndTime > System.currentTimeMillis()
}

class FocusStore(private val context: Context) {
    private object Keys {
        val END = longPreferencesKey("session_end_time")
        val BLOCKED = stringSetPreferencesKey("blocked_packages")
        val COMMITMENT = booleanPreferencesKey("commitment_mode")
    }

    val settings: Flow<FocusSettings> = context.dataStore.data.map { p ->
        FocusSettings(p[Keys.END] ?: 0L, p[Keys.BLOCKED] ?: emptySet(), p[Keys.COMMITMENT] ?: false)
    }

    suspend fun saveBlocked(packages: Set<String>) {
        context.dataStore.edit { it[Keys.BLOCKED] = packages - context.packageName }
    }

    suspend fun startSession(durationMillis: Long) {
        require(durationMillis in 60_000L..604_800_000L) { "مدة الجلسة يجب أن تكون بين دقيقة و7 أيام" }
        context.dataStore.edit { it[Keys.END] = System.currentTimeMillis() + durationMillis }
    }

    suspend fun endSession() { context.dataStore.edit { it[Keys.END] = 0L } }
    suspend fun setCommitment(enabled: Boolean) { context.dataStore.edit { it[Keys.COMMITMENT] = enabled } }
}
