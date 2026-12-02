package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kindredDataStore by preferencesDataStore(name = "kindred_settings")

enum class BatteryNotificationTier(
    val label: String,
    val intervalMinutes: Long,
    val description: String
) {
    ECO("Eco Saver", 30L, "Batches encrypted sync every 30m only when battery is healthy."),
    BALANCED("Balanced", 15L, "Battery-aware 15m background checks with adaptive backoff."),
    REALTIME("Active Travel", 15L, "Fast foreground listeners + 15m constraint-guarded sync.")
}

data class LocalUserPreferences(
    val maxDistanceKm: Int = 80,
    val verifiedOnly: Boolean = false,
    val shareExactCityOnly: Boolean = true,
    val liveSafetyShareEnabled: Boolean = true,
    val offlineTravelEnabled: Boolean = false,
    val batteryTier: BatteryNotificationTier = BatteryNotificationTier.BALANCED
)

class UserSettingsStore(private val context: Context) {

    private object Keys {
        val MAX_DISTANCE_KM = intPreferencesKey("max_distance_km")
        val VERIFIED_ONLY = booleanPreferencesKey("verified_only")
        val SHARE_EXACT_CITY_ONLY = booleanPreferencesKey("share_exact_city_only")
        val LIVE_SAFETY_SHARE = booleanPreferencesKey("live_safety_share")
        val OFFLINE_TRAVEL = booleanPreferencesKey("offline_travel")
        val BATTERY_TIER = stringPreferencesKey("battery_tier")
    }

    val preferencesFlow: Flow<LocalUserPreferences> = context.kindredDataStore.data.map { prefs ->
        val rawTier = prefs[Keys.BATTERY_TIER] ?: BatteryNotificationTier.BALANCED.name
        val tier = BatteryNotificationTier.entries.firstOrNull { it.name == rawTier }
            ?: BatteryNotificationTier.BALANCED
        LocalUserPreferences(
            maxDistanceKm = prefs[Keys.MAX_DISTANCE_KM] ?: 80,
            verifiedOnly = prefs[Keys.VERIFIED_ONLY] ?: false,
            shareExactCityOnly = prefs[Keys.SHARE_EXACT_CITY_ONLY] ?: true,
            liveSafetyShareEnabled = prefs[Keys.LIVE_SAFETY_SHARE] ?: true,
            offlineTravelEnabled = prefs[Keys.OFFLINE_TRAVEL] ?: false,
            batteryTier = tier
        )
    }

    suspend fun updateMaxDistanceKm(km: Int) {
        context.kindredDataStore.edit { it[Keys.MAX_DISTANCE_KM] = km.coerceIn(5, 500) }
    }

    suspend fun updateVerifiedOnly(enabled: Boolean) {
        context.kindredDataStore.edit { it[Keys.VERIFIED_ONLY] = enabled }
    }

    suspend fun updateShareExactCityOnly(enabled: Boolean) {
        context.kindredDataStore.edit { it[Keys.SHARE_EXACT_CITY_ONLY] = enabled }
    }

    suspend fun updateLiveSafetyShare(enabled: Boolean) {
        context.kindredDataStore.edit { it[Keys.LIVE_SAFETY_SHARE] = enabled }
    }

    suspend fun updateOfflineTravelMode(enabled: Boolean) {
        context.kindredDataStore.edit { it[Keys.OFFLINE_TRAVEL] = enabled }
    }

    suspend fun updateBatteryTier(tier: BatteryNotificationTier) {
        context.kindredDataStore.edit { it[Keys.BATTERY_TIER] = tier.name }
    }
}
