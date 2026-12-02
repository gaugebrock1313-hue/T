package com.example.ui.safety

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.image.ImageCodec
import com.example.core.location.LocationTracker
import com.example.core.network.ConnectivityObserver
import com.example.core.notifications.BatteryOptimizedNotifier
import com.example.data.preferences.BatteryNotificationTier
import com.example.data.preferences.LocalUserPreferences
import com.example.data.preferences.UserSettingsStore
import com.example.data.remote.UserProfile
import com.example.data.repository.KindredRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SafetyViewModel(
    private val repository: KindredRepository,
    private val settingsStore: UserSettingsStore,
    private val connectivityObserver: ConnectivityObserver,
    private val locationTracker: LocationTracker,
    private val currentUserId: String
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = connectivityObserver.isOnline

    val preferences: StateFlow<LocalUserPreferences> = settingsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LocalUserPreferences())

    val pendingOutboxCount: StateFlow<Int> = repository.observePendingOutboxCount(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    val myProfile: StateFlow<UserProfile?> = repository.observeMyProfile(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun saveProfileEdits(
        displayName: String,
        age: Long,
        bio: String,
        cityLabel: String,
        interestsRaw: String,
        discoverable: Boolean,
        newPhotoBitmap: Bitmap?
    ) {
        val current = myProfile.value ?: return
        viewModelScope.launch {
            val interests = interestsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(8)
            val dataUri = newPhotoBitmap?.let { ImageCodec.bitmapToDataUri(it, 75_000) }
            repository.updateProfile(
                displayName = displayName,
                age = age,
                bio = bio,
                cityLabel = cityLabel,
                approxLat = current.approxLat,
                approxLng = current.approxLng,
                interests = interests,
                discoverable = discoverable,
                photoDataUri = dataUri
            ).onSuccess {
                _statusMessage.value = "Profile synced securely to cloud."
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to update profile"
            }
        }
    }

    fun updateCoarseLocationNow() {
        val current = myProfile.value ?: return
        viewModelScope.launch {
            val fuzzy = locationTracker.getFuzzyLocation(preferences.value.shareExactCityOnly)
            if (fuzzy == null) {
                _statusMessage.value = "Coarse location permission is required to refresh your safety grid."
                return@launch
            }
            repository.updateProfile(
                displayName = current.displayName,
                age = current.age,
                bio = current.bio,
                cityLabel = fuzzy.cityLabel,
                approxLat = fuzzy.approxLat,
                approxLng = fuzzy.approxLng,
                interests = current.interests,
                discoverable = current.discoverable
            ).onSuccess {
                _statusMessage.value = "Location fuzzed to ~${fuzzy.fuzzedRadiusKm.toInt()} km safety grid."
            }
        }
    }

    fun setShareExactCityOnly(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateShareExactCityOnly(enabled)
            repository.syncPrivateSettings(preferences.value.copy(shareExactCityOnly = enabled))
        }
    }

    fun setLiveSafetyShare(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.updateLiveSafetyShare(enabled)
            repository.syncPrivateSettings(preferences.value.copy(liveSafetyShareEnabled = enabled))
        }
    }

    fun setOfflineTravelMode(enabled: Boolean, context: Context) {
        viewModelScope.launch {
            settingsStore.updateOfflineTravelMode(enabled)
            if (!enabled && isOnline.value) {
                BatteryOptimizedNotifier.enqueueImmediateOutboxFlush(context)
                repository.flushPendingOutbox(currentUserId)
                _statusMessage.value = "Travel mode disabled — syncing queued actions."
            } else if (enabled) {
                _statusMessage.value = "Offline Travel Mode active. Cached profiles & chats remain accessible."
            }
        }
    }

    fun setBatteryTier(tier: BatteryNotificationTier, context: Context) {
        viewModelScope.launch {
            settingsStore.updateBatteryTier(tier)
            BatteryOptimizedNotifier.scheduleBatteryAwareSync(context, tier)
            repository.syncPrivateSettings(preferences.value.copy(batteryTier = tier))
            _statusMessage.value = "Notification sync tuned to ${tier.label} (${tier.intervalMinutes}m)."
        }
    }

    fun triggerSampleBatteryAlert(context: Context) {
        BatteryOptimizedNotifier.postPrivacyPreservingNotification(
            context,
            "Kindred Encrypted Alert",
            "Battery-optimized sync healthy. Lockscreen content remains hidden."
        )
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
