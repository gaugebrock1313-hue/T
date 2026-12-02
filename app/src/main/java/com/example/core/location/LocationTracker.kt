package com.example.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.tasks.await
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

data class FuzzyLocation(
    val approxLat: Double,
    val approxLng: Double,
    val cityLabel: String,
    val fuzzedRadiusKm: Double
)

object DistanceUtils {
    private const val EARTH_RADIUS_KM = 6371.0

    fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        if (lat1 == 0.0 && lng1 == 0.0) return 0.0
        if (lat2 == 0.0 && lng2 == 0.0) return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Rounds coordinates to ~2.2km grid precision so exact user GPS coordinates
     * are never transmitted or persisted to the cloud.
     */
    fun roundToPrivacyGrid(lat: Double, lng: Double, gridStep: Double = 0.02): Pair<Double, Double> {
        val fuzzedLat = round(lat / gridStep) * gridStep
        val fuzzedLng = round(lng / gridStep) * gridStep
        return fuzzedLat to fuzzedLng
    }

    fun formatDistance(km: Double): String {
        return when {
            km < 1.0 -> "< 1 km away"
            km < 10.0 -> "${round(km * 10) / 10} km away"
            else -> "${km.toInt()} km away"
        }
    }
}

class LocationTracker(private val context: Context) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    fun hasCoarseLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    suspend fun getFuzzyLocation(shareExactCityOnly: Boolean): FuzzyLocation? {
        if (!hasCoarseLocationPermission()) return null
        val loc = runCatching {
            fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null).await()
                ?: fusedClient.lastLocation.await()
        }.getOrNull() ?: return null

        val gridStep = if (shareExactCityOnly) 0.05 else 0.02
        val (fLat, fLng) = DistanceUtils.roundToPrivacyGrid(loc.latitude, loc.longitude, gridStep)
        return FuzzyLocation(
            approxLat = fLat,
            approxLng = fLng,
            cityLabel = "Nearby (${"%.2f".format(fLat)}, ${"%.2f".format(fLng)})",
            fuzzedRadiusKm = if (shareExactCityOnly) 5.0 else 2.0
        )
    }
}
