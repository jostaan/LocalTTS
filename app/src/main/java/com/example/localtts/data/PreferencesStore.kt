package com.example.localtts.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "localtts_settings")

data class UserTtsSettings(
    val activeModelId: String? = null,
    val activeSpeakerId: Int = 0,
    val speechSpeed: Float = 1.0f
)

class PreferencesStore(context: Context) {
    private val appContext = context.applicationContext
    private val legacyPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val settingsFlow: Flow<UserTtsSettings> = appContext.dataStore.data.map { prefs ->
        UserTtsSettings(
            activeModelId = prefs[KEY_ACTIVE_MODEL_ID] ?: legacyPrefs.getString(KEY_SYNC_MODEL_ID, null),
            activeSpeakerId = prefs[KEY_ACTIVE_SPEAKER_ID] ?: legacyPrefs.getInt(KEY_SYNC_SPEAKER_ID, 0),
            speechSpeed = normalizeSpeed(prefs[KEY_SPEED] ?: legacyPrefs.getFloat(KEY_SYNC_SPEED, 1.0f))
        )
    }

    suspend fun setActiveModel(modelId: String?, speakerId: Int = 0) {
        appContext.dataStore.edit { prefs ->
            if (modelId == null) prefs.remove(KEY_ACTIVE_MODEL_ID) else prefs[KEY_ACTIVE_MODEL_ID] = modelId
            prefs[KEY_ACTIVE_SPEAKER_ID] = speakerId
        }
        legacyPrefs.edit()
            .putString(KEY_SYNC_MODEL_ID, modelId)
            .putInt(KEY_SYNC_SPEAKER_ID, speakerId)
            .apply()
    }

    suspend fun setActiveSpeakerId(speakerId: Int) {
        val safeSid = speakerId.coerceAtLeast(0)
        appContext.dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_SPEAKER_ID] = safeSid
        }
        legacyPrefs.edit().putInt(KEY_SYNC_SPEAKER_ID, safeSid).apply()
    }

    suspend fun setSpeechSpeed(speed: Float) {
        val normalized = normalizeSpeed(speed)
        appContext.dataStore.edit { prefs ->
            prefs[KEY_SPEED] = normalized
        }
        legacyPrefs.edit().putFloat(KEY_SYNC_SPEED, normalized).apply()
    }

    fun getSyncSpeed(): Float = normalizeSpeed(legacyPrefs.getFloat(KEY_SYNC_SPEED, 1.0f))
    fun getSyncModelId(): String? = legacyPrefs.getString(KEY_SYNC_MODEL_ID, null)
    fun getSyncSpeakerId(): Int = legacyPrefs.getInt(KEY_SYNC_SPEAKER_ID, 0).coerceAtLeast(0)

    companion object {
        const val PREFS_NAME = "tts_prefs"
        private const val KEY_SYNC_SPEED = "speed"
        private const val KEY_SYNC_MODEL_ID = "active_model_id"
        private const val KEY_SYNC_SPEAKER_ID = "active_speaker_id"

        private val KEY_ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        private val KEY_ACTIVE_SPEAKER_ID = intPreferencesKey("active_speaker_id")
        private val KEY_SPEED = floatPreferencesKey("speech_speed")

        fun normalizeSpeed(value: Float): Float {
            val step = ((value - 0.5f) * 10f).roundToInt().coerceIn(0, 15)
            return 0.5f + step / 10f
        }
    }
}
