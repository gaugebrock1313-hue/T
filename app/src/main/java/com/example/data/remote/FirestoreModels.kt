package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val age: Long = 24L,
    val bio: String = "",
    val cityLabel: String = "",
    val approxLat: Double = 0.0,
    val approxLng: Double = 0.0,
    val publicKeyB64: String = "",
    val photoDataUri: String = "",
    val interests: List<String> = emptyList(),
    val verified: Boolean = false,
    val verificationScore: Double = 0.0,
    val lastVerificationId: String? = null,
    val discoverable: Boolean = true,
    val safetySummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserPrivateSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val liveSafetyShareEnabled: Boolean = true,
    val shareExactCityOnly: Boolean = true,
    val maxDistanceKm: Long = 80L,
    val batteryTier: String = "BALANCED",
    val offlineTravelEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VerificationSubmission(
    @DocumentId val id: String = "",
    val userId: String = "",
    val livenessPassed: Boolean = false,
    val landmarkSimilarity: Double = 0.0,
    val selfieDigestSha256: String = "",
    val profilePhotoDigestSha256: String = "",
    val challengeSteps: List<String> = emptyList(),
    val status: String = "VERIFIED",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SwipeRecord(
    @DocumentId val id: String = "",
    val targetUserId: String = "",
    val direction: String = "LIKE",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val title: String = "",
    val type: String = "DIRECT",
    val creatorId: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val wrappedKeys: Map<String, String> = emptyMap(),
    val lastMessagePreviewCiphertext: String = "",
    val lastMessagePreviewIv: String = "",
    val lastSenderId: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val memberUids: List<String> = emptyList(),
    val msgType: String = "TEXT",
    val ciphertextB64: String = "",
    val ivB64: String = "",
    val mediaCiphertextB64: String = "",
    val mediaIvB64: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val memberUids: List<String> = emptyList(),
    val callType: String = "AUDIO",
    val status: String = "RINGING",
    val safetyCode: String = "",
    val durationSec: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
