package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ProcessingEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore by preferencesDataStore(name = "audio2midi_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val OFFLINE_MODE_ENABLED = booleanPreferencesKey("offline_mode_enabled")
        val PREFERRED_ENGINE = stringPreferencesKey("preferred_engine")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val offlineModeEnabled: Flow<Boolean> = context.studioDataStore.data.map { prefs ->
        prefs[Keys.OFFLINE_MODE_ENABLED] ?: false
    }

    val preferredEngine: Flow<ProcessingEngine> = context.studioDataStore.data.map { prefs ->
        val raw = prefs[Keys.PREFERRED_ENGINE]
        ProcessingEngine.entries.find { it.name == raw } ?: ProcessingEngine.HYBRID_AI
    }

    val darkTheme: Flow<Boolean> = context.studioDataStore.data.map { prefs ->
        prefs[Keys.DARK_THEME] ?: true
    }

    suspend fun setOfflineMode(enabled: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.OFFLINE_MODE_ENABLED] = enabled
        }
    }

    suspend fun setPreferredEngine(engine: ProcessingEngine) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_ENGINE] = engine.name
        }
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = isDark
        }
    }
}
