package com.stretchbox.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.RatioPreset
import com.stretchbox.app.core.ResolutionValidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

private val Context.stretchBoxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stretchbox_preferences",
)

class ProfileRepository(context: Context) {
    private val dataStore: DataStore<Preferences> = context.applicationContext.stretchBoxDataStore

    private val safeData: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val profiles: Flow<Map<String, GameProfile>> = safeData
        .map { prefs -> parseProfiles(prefs[KEY_PROFILES_JSON].orEmpty()) }
        .distinctUntilChanged()

    val settings: Flow<EngineSettings> = safeData
        .map { prefs -> readSettings(prefs) }
        .distinctUntilChanged()

    suspend fun saveProfile(profile: GameProfile) {
        val pkg = profile.packageName.trim()
        if (pkg.isEmpty()) return
        val sanitized = sanitizeProfile(profile.copy(packageName = pkg))
        dataStore.edit { prefs ->
            val current = parseProfiles(prefs[KEY_PROFILES_JSON].orEmpty()).toMutableMap()
            current[pkg] = sanitized
            prefs[KEY_PROFILES_JSON] = serializeProfiles(current)
        }
    }

    suspend fun deleteProfile(packageName: String) {
        dataStore.edit { prefs ->
            val current = parseProfiles(prefs[KEY_PROFILES_JSON].orEmpty()).toMutableMap()
            if (current.remove(packageName) != null) {
                prefs[KEY_PROFILES_JSON] = serializeProfiles(current)
            }
        }
    }

    suspend fun setProfileEnabled(packageName: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = parseProfiles(prefs[KEY_PROFILES_JSON].orEmpty()).toMutableMap()
            val existing = current[packageName] ?: return@edit
            current[packageName] = existing.copy(enabled = enabled)
            prefs[KEY_PROFILES_JSON] = serializeProfiles(current)
        }
    }

    suspend fun updateSettings(transform: (EngineSettings) -> EngineSettings) {
        dataStore.edit { prefs ->
            val next = transform(readSettings(prefs)).clamped()
            prefs[KEY_AUTO_STRETCH_ENABLED] = next.autoStretchEnabled
            prefs[KEY_POLLING_INTERVAL_MS] = next.pollingIntervalMs
            prefs[KEY_DEFAULT_REVERT_DELAY_MS] = next.defaultRevertDelayMs
            prefs[KEY_BOOT_AUTO_RESET_ENABLED] = next.bootAutoResetEnabled
            prefs[KEY_FLOATING_HUD_ENABLED] = next.floatingHudEnabled
            prefs[KEY_DRY_RUN_MODE] = next.dryRunMode
        }
    }

    fun serializeProfiles(profiles: Map<String, GameProfile>): String =
        Companion.serializeProfiles(profiles)

    fun parseProfiles(json: String): Map<String, GameProfile> =
        Companion.parseProfiles(json)

    private fun readSettings(prefs: Preferences): EngineSettings = EngineSettings(
        autoStretchEnabled = prefs[KEY_AUTO_STRETCH_ENABLED] ?: false,
        pollingIntervalMs = prefs[KEY_POLLING_INTERVAL_MS] ?: 1500L,
        defaultRevertDelayMs = prefs[KEY_DEFAULT_REVERT_DELAY_MS] ?: 1500L,
        bootAutoResetEnabled = prefs[KEY_BOOT_AUTO_RESET_ENABLED] ?: true,
        floatingHudEnabled = prefs[KEY_FLOATING_HUD_ENABLED] ?: false,
        dryRunMode = prefs[KEY_DRY_RUN_MODE] ?: false,
    ).clamped()

    companion object {
        private val KEY_PROFILES_JSON = stringPreferencesKey("profiles_json")
        private val KEY_AUTO_STRETCH_ENABLED = booleanPreferencesKey("auto_stretch_enabled")
        private val KEY_POLLING_INTERVAL_MS = longPreferencesKey("polling_interval_ms")
        private val KEY_DEFAULT_REVERT_DELAY_MS = longPreferencesKey("default_revert_delay_ms")
        private val KEY_BOOT_AUTO_RESET_ENABLED = booleanPreferencesKey("boot_auto_reset_enabled")
        private val KEY_FLOATING_HUD_ENABLED = booleanPreferencesKey("floating_hud_enabled")
        private val KEY_DRY_RUN_MODE = booleanPreferencesKey("dry_run_mode")

        fun serializeProfiles(profiles: Map<String, GameProfile>): String {
            val array = JSONArray()
            profiles.values.forEach { profile ->
                val obj = JSONObject()
                obj.put("packageName", profile.packageName)
                obj.put("appName", profile.appName)
                obj.put("enabled", profile.enabled)
                obj.put("resolutionW", profile.resolutionW)
                obj.put("resolutionH", profile.resolutionH)
                obj.put("dpi", profile.dpi)
                obj.put("ratioPreset", profile.ratioPreset.name)
                obj.put("scalePercent", profile.scalePercent)
                obj.put("orientationLock", profile.orientationLock.name)
                obj.put("stretchMode", profile.stretchMode.name)
                obj.put("triggerResizeHack", profile.triggerResizeHack)
                obj.put("revertDelayMs", profile.revertDelayMs)
                array.put(obj)
            }
            return array.toString()
        }

        fun parseProfiles(json: String): Map<String, GameProfile> {
            if (json.isBlank()) return emptyMap()
            val array = try {
                JSONArray(json)
            } catch (_: JSONException) {
                return emptyMap()
            }

            val result = LinkedHashMap<String, GameProfile>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val packageName = obj.optNonNullString("packageName").trim()
                if (packageName.isEmpty()) continue

                val resolutionW = obj.optInt("resolutionW", 0)
                val resolutionH = obj.optInt("resolutionH", 0)
                val dpi = obj.optInt("dpi", 0)
                if (resolutionW <= 0 || resolutionH <= 0 || dpi <= 0) continue

                val rawAppName = obj.optNonNullString("appName", packageName)
                val profile = sanitizeProfile(
                    GameProfile(
                        packageName = packageName,
                        appName = rawAppName.ifBlank { packageName },
                        enabled = obj.optBoolean("enabled", false),
                        resolutionW = resolutionW,
                        resolutionH = resolutionH,
                        dpi = dpi,
                        ratioPreset = parseEnum(obj.optNonNullString("ratioPreset"), RatioPreset.RATIO_4_3),
                        scalePercent = obj.optInt("scalePercent", 100),
                        orientationLock = parseEnum(obj.optNonNullString("orientationLock"), OrientationLock.DEFAULT),
                        stretchMode = parseEnum(obj.optNonNullString("stretchMode"), StretchMode.WM_SIZE),
                        triggerResizeHack = obj.optBoolean("triggerResizeHack", false),
                        revertDelayMs = obj.optLong("revertDelayMs", 1500L),
                    ),
                )
                result[packageName] = profile
            }
            return result
        }

        private fun sanitizeProfile(profile: GameProfile): GameProfile = profile.copy(
            appName = profile.appName.ifBlank { profile.packageName },
            dpi = profile.dpi.coerceIn(ResolutionValidator.MIN_DPI, ResolutionValidator.MAX_DPI),
            scalePercent = profile.scalePercent.coerceIn(
                DisplayMetricsHelper.MIN_SCALE_PERCENT,
                DisplayMetricsHelper.MAX_SCALE_PERCENT,
            ),
            revertDelayMs = profile.revertDelayMs.coerceIn(
                EngineSettings.MIN_REVERT_DELAY_MS,
                EngineSettings.MAX_REVERT_DELAY_MS,
            ),
        )

        private fun JSONObject.optNonNullString(key: String, fallback: String = ""): String =
            if (isNull(key)) fallback else optString(key, fallback)

        private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T =
            enumValues<T>().firstOrNull { it.name == raw } ?: fallback
    }
}
