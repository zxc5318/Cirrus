package com.cloudy.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cloudy.android.model.AppSettings
import com.cloudy.android.model.AudioEffectsState
import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.cloudySettingsDataStore by preferencesDataStore(name = "cloudy_settings")

class SettingsRepository(private val store: DataStore<Preferences>) : Closeable {
    constructor(context: Context) : this(context.applicationContext.cloudySettingsDataStore)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val settingsKey = stringPreferencesKey("settings_json")
    private val effectsKey = stringPreferencesKey("audio_effects_json")
    private val mutableSettings = MutableStateFlow(AppSettings())
    private val mutableAudioEffects = MutableStateFlow(AudioEffectsState())
    val settings: StateFlow<AppSettings> = mutableSettings.asStateFlow()
    val audioEffects: StateFlow<AudioEffectsState> = mutableAudioEffects.asStateFlow()

    init {
        scope.launch {
            store.data.catch { error ->
                if (error !is IOException) throw error
                emit(emptyPreferences())
            }.collect {
                // Read again under the lock: an older emission must not undo a completed update.
                mutex.withLock {
                    val current = try {
                        store.data.first()
                    } catch (_: IOException) {
                        emptyPreferences()
                    }
                    mutableSettings.value = decodeSettings(current[settingsKey])
                    mutableAudioEffects.value = decodeEffects(current[effectsKey])
                }
            }
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        mutex.withLock {
            val saved = store.edit { it[settingsKey] = json.encodeToString(transform(decodeSettings(it[settingsKey]))) }
            mutableSettings.value = decodeSettings(saved[settingsKey])
        }
    }

    suspend fun updateAudioEffects(transform: (AudioEffectsState) -> AudioEffectsState) {
        mutex.withLock {
            val saved = store.edit { it[effectsKey] = json.encodeToString(transform(decodeEffects(it[effectsKey]))) }
            mutableAudioEffects.value = decodeEffects(saved[effectsKey])
        }
    }

    private fun decodeSettings(raw: String?): AppSettings =
        runCatching { json.decodeFromString<AppSettings>(raw ?: "{}") }.getOrDefault(AppSettings())

    private fun decodeEffects(raw: String?): AudioEffectsState =
        runCatching { json.decodeFromString<AudioEffectsState>(raw ?: "{}") }.getOrDefault(AudioEffectsState())

    override fun close() { scope.cancel() }
}
