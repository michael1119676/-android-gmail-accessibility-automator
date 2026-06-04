package com.example.neomailautomator.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "automation_settings",
)

class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.settingsDataStore

    val settingsFlow: Flow<AutomationSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            AutomationSettings(
                automationEnabled = preferences[Keys.AUTOMATION_ENABLED] ?: false,
                neoPackageName = preferences[Keys.NEO_PACKAGE_NAME] ?: "",
                detectionWindowSeconds = preferences[Keys.DETECTION_WINDOW_SECONDS] ?: 2,
                retryCount = preferences[Keys.RETRY_COUNT] ?: 1,
                returnDelayMillis = preferences[Keys.RETURN_DELAY_MILLIS] ?: 4_000L,
                performBackBeforeReturn = preferences[Keys.PERFORM_BACK_BEFORE_RETURN] ?: false,
                testMode = preferences[Keys.TEST_MODE] ?: false,
                cooldownSeconds = preferences[Keys.COOLDOWN_SECONDS] ?: 30,
                coordinateFallbackEnabled = preferences[Keys.COORDINATE_FALLBACK_ENABLED] ?: false,
                fallbackTapX = preferences[Keys.FALLBACK_TAP_X] ?: 0,
                fallbackTapY = preferences[Keys.FALLBACK_TAP_Y] ?: 0,
                penRecoveryEnabled = preferences[Keys.PEN_RECOVERY_ENABLED] ?: true,
                penCoordinateFallbackEnabled = preferences[Keys.PEN_COORDINATE_FALLBACK_ENABLED] ?: true,
                penRecoveryCooldownSeconds = preferences[Keys.PEN_RECOVERY_COOLDOWN_SECONDS] ?: 60,
                penConnectTapX = preferences[Keys.PEN_CONNECT_TAP_X] ?: 800,
                penConnectTapY = preferences[Keys.PEN_CONNECT_TAP_Y] ?: 2395,
            )
        }

    suspend fun setAutomationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTOMATION_ENABLED] = enabled }
    }

    suspend fun setTestMode(enabled: Boolean) {
        dataStore.edit { it[Keys.TEST_MODE] = enabled }
    }

    suspend fun setPerformBackBeforeReturn(enabled: Boolean) {
        dataStore.edit { it[Keys.PERFORM_BACK_BEFORE_RETURN] = enabled }
    }

    suspend fun setCoordinateFallbackEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.COORDINATE_FALLBACK_ENABLED] = enabled }
    }

    suspend fun setPenRecoveryEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PEN_RECOVERY_ENABLED] = enabled }
    }

    suspend fun setPenCoordinateFallbackEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PEN_COORDINATE_FALLBACK_ENABLED] = enabled }
    }

    suspend fun saveConfig(
        neoPackageName: String,
        detectionWindowSeconds: Int,
        retryCount: Int,
        returnDelaySeconds: Int,
        cooldownSeconds: Int,
        fallbackTapX: Int,
        fallbackTapY: Int,
        penRecoveryCooldownSeconds: Int,
        penConnectTapX: Int,
        penConnectTapY: Int,
    ) {
        dataStore.edit { preferences ->
            preferences[Keys.NEO_PACKAGE_NAME] = neoPackageName.trim()
            preferences[Keys.DETECTION_WINDOW_SECONDS] = detectionWindowSeconds.coerceIn(1, 10)
            preferences[Keys.RETRY_COUNT] = retryCount.coerceIn(0, 3)
            preferences[Keys.RETURN_DELAY_MILLIS] = returnDelaySeconds.coerceIn(1, 20) * 1_000L
            preferences[Keys.COOLDOWN_SECONDS] = cooldownSeconds.coerceIn(5, 300)
            preferences[Keys.FALLBACK_TAP_X] = fallbackTapX.coerceAtLeast(0)
            preferences[Keys.FALLBACK_TAP_Y] = fallbackTapY.coerceAtLeast(0)
            preferences[Keys.PEN_RECOVERY_COOLDOWN_SECONDS] = penRecoveryCooldownSeconds.coerceIn(10, 600)
            preferences[Keys.PEN_CONNECT_TAP_X] = penConnectTapX.coerceAtLeast(0)
            preferences[Keys.PEN_CONNECT_TAP_Y] = penConnectTapY.coerceAtLeast(0)
        }
    }

    private object Keys {
        val AUTOMATION_ENABLED = booleanPreferencesKey("automation_enabled")
        val NEO_PACKAGE_NAME = stringPreferencesKey("neo_package_name")
        val DETECTION_WINDOW_SECONDS = intPreferencesKey("detection_window_seconds")
        val RETRY_COUNT = intPreferencesKey("retry_count")
        val RETURN_DELAY_MILLIS = longPreferencesKey("return_delay_millis")
        val PERFORM_BACK_BEFORE_RETURN = booleanPreferencesKey("perform_back_before_return")
        val TEST_MODE = booleanPreferencesKey("test_mode")
        val COOLDOWN_SECONDS = intPreferencesKey("cooldown_seconds")
        val COORDINATE_FALLBACK_ENABLED = booleanPreferencesKey("coordinate_fallback_enabled")
        val FALLBACK_TAP_X = intPreferencesKey("fallback_tap_x")
        val FALLBACK_TAP_Y = intPreferencesKey("fallback_tap_y")
        val PEN_RECOVERY_ENABLED = booleanPreferencesKey("pen_recovery_enabled")
        val PEN_COORDINATE_FALLBACK_ENABLED = booleanPreferencesKey("pen_coordinate_fallback_enabled")
        val PEN_RECOVERY_COOLDOWN_SECONDS = intPreferencesKey("pen_recovery_cooldown_seconds")
        val PEN_CONNECT_TAP_X = intPreferencesKey("pen_connect_tap_x")
        val PEN_CONNECT_TAP_Y = intPreferencesKey("pen_connect_tap_y")
    }
}
