package com.example.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.location.DistanceUtils
import com.example.core.location.LocationTracker
import com.example.core.network.ConnectivityObserver
import com.example.data.preferences.LocalUserPreferences
import com.example.data.preferences.UserSettingsStore
import com.example.data.remote.SwipeRecord
import com.example.data.remote.UiState
import com.example.data.remote.UserProfile
import com.example.data.repository.KindredRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DiscoveryCardItem(
    val profile: UserProfile,
    val distanceKm: Double,
    val distanceLabel: String
)

data class DiscoverBannerEvent(
    val message: String,
    val conversationId: String? = null
)

class DiscoverViewModel(
    private val repository: KindredRepository,
    private val settingsStore: UserSettingsStore,
    private val connectivityObserver: ConnectivityObserver,
    private val locationTracker: LocationTracker,
    private val currentUserId: String,
    private val defaultDisplayName: String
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

    private val remoteProfilesState: StateFlow<UiState<List<UserProfile>>> =
        repository.observeDiscoverableProfiles(currentUserId)
            .map<List<UserProfile>, UiState<List<UserProfile>>> { UiState.Success(it) }
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                val root = fsErr ?: error
                emit(UiState.Error(root.message ?: "Unable to load profiles"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val swipesFlow: StateFlow<List<SwipeRecord>> =
        repository.observeMySwipes(currentUserId)
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val cachedProfilesFlow = repository.observeCachedProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val discoveryFeed: StateFlow<UiState<List<DiscoveryCardItem>>> = combine(
        remoteProfilesState,
        cachedProfilesFlow,
        swipesFlow,
        myProfile,
        preferences,
        isOnline
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val remoteState = values[0] as UiState<List<UserProfile>>
        @Suppress("UNCHECKED_CAST")
        val cached = values[1] as List<com.example.data.local.CachedProfileEntity>
        @Suppress("UNCHECKED_CAST")
        val swipes = values[2] as List<SwipeRecord>
        val me = values[3] as UserProfile?
        val prefs = values[4] as LocalUserPreferences
        val online = values[5] as Boolean

        val swipedIds = swipes.map { it.targetUserId }.toSet() +
            cached.filter { it.swipedDirection != null }.map { it.userId }.toSet()

        val sourceProfiles: List<UserProfile> = when {
            online && remoteState is UiState.Success -> remoteState.data
            else -> cached.map {
                UserProfile(
                    id = it.userId,
                    userId = it.userId,
                    displayName = it.displayName,
                    age = it.age,
                    bio = it.bio,
                    cityLabel = it.cityLabel,
                    approxLat = it.approxLat,
                    approxLng = it.approxLng,
                    publicKeyB64 = it.publicKeyB64,
                    photoDataUri = it.photoDataUri,
                    interests = it.interestsJoined.split(",").filter { s -> s.isNotBlank() },
                    verified = it.verified,
                    verificationScore = it.verificationScore,
                    discoverable = true
                )
            }
        }

        if (online && remoteState is UiState.Loading && cached.isEmpty()) {
            UiState.Loading
        } else if (online && remoteState is UiState.Error && cached.isEmpty()) {
            UiState.Error(remoteState.message)
        } else {
            val myLat = me?.approxLat ?: 0.0
            val myLng = me?.approxLng ?: 0.0
            val filtered = sourceProfiles
                .asSequence()
                .filter { it.userId != currentUserId && it.userId !in swipedIds }
                .filter { !prefs.verifiedOnly || it.verified }
                .map { profile ->
                    val km = DistanceUtils.haversineKm(myLat, myLng, profile.approxLat, profile.approxLng)
                    val label = if (myLat == 0.0 && myLng == 0.0 || (profile.approxLat == 0.0 && profile.approxLng == 0.0)) {
                        profile.cityLabel.ifBlank { "Global Travel Mode" }
                    } else {
                        DistanceUtils.formatDistance(km)
                    }
                    DiscoveryCardItem(profile, km, label)
                }
                .filter {
                    myLat == 0.0 || it.profile.approxLat == 0.0 || it.distanceKm <= prefs.maxDistanceKm
                }
                .sortedWith(compareByDescending<DiscoveryCardItem> { it.profile.verified }.thenBy { it.distanceKm })
                .toList()
            UiState.Success(filtered)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _bannerEvent = MutableStateFlow<DiscoverBannerEvent?>(null)
    val bannerEvent: StateFlow<DiscoverBannerEvent?> = _bannerEvent.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureProfileInitialized(defaultDisplayName)
        }
    }

    fun swipe(target: UserProfile, direction: String) {
        viewModelScope.launch {
            val onlineNow = isOnline.value && !preferences.value.offlineTravelEnabled
            val result = repository.recordSwipe(myProfile.value, target, direction, onlineNow)
            result.onSuccess { convId ->
                when (direction) {
                    "LIKE", "SUPER" -> {
                        val msg = if (!onlineNow) {
                            "Saved ${target.displayName} offline — will connect & encrypt when signal returns."
                        } else if (convId != null) {
                            "Connected with ${target.displayName}! Free E2EE chat & calls unlocked."
                        } else {
                            "Liked ${target.displayName}"
                        }
                        _bannerEvent.value = DiscoverBannerEvent(msg, convId)
                    }
                }
            }.onFailure { err ->
                _bannerEvent.value = DiscoverBannerEvent(err.localizedMessage ?: "Failed to record swipe")
            }
        }
    }

    fun updateMaxDistance(km: Int) {
        viewModelScope.launch { settingsStore.updateMaxDistanceKm(km) }
    }

    fun updateVerifiedOnly(enabled: Boolean) {
        viewModelScope.launch { settingsStore.updateVerifiedOnly(enabled) }
    }

    fun refreshFuzzyLocation() {
        viewModelScope.launch {
            val me = myProfile.value ?: return@launch
            val fuzzy = locationTracker.getFuzzyLocation(preferences.value.shareExactCityOnly)
            if (fuzzy == null) {
                _bannerEvent.value = DiscoverBannerEvent("Grant coarse location permission to match by distance.")
                return@launch
            }
            repository.updateProfile(
                displayName = me.displayName,
                age = me.age,
                bio = me.bio,
                cityLabel = fuzzy.cityLabel,
                approxLat = fuzzy.approxLat,
                approxLng = fuzzy.approxLng,
                interests = me.interests,
                discoverable = me.discoverable
            ).onSuccess {
                _bannerEvent.value = DiscoverBannerEvent("Privacy-fuzzed location updated (~${fuzzy.fuzzedRadiusKm.toInt()} km grid).")
            }
        }
    }

    fun flushOutboxNow() {
        viewModelScope.launch {
            val count = repository.flushPendingOutbox(currentUserId)
            if (count > 0) {
                _bannerEvent.value = DiscoverBannerEvent("Synced $count offline action(s) to cloud.")
            }
        }
    }

    fun clearBannerEvent() {
        _bannerEvent.value = null
    }
}
