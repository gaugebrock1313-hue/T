package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.R
import com.example.core.crypto.E2eeCryptoManager
import com.example.core.image.ImageCodec
import com.example.data.local.CachedConversationEntity
import com.example.data.local.CachedMessageEntity
import com.example.data.local.CachedProfileEntity
import com.example.data.local.KindredDao
import com.example.data.local.KindredDatabase
import com.example.data.local.PendingOutboxEntity
import com.example.data.preferences.LocalUserPreferences
import com.example.data.remote.CallSession
import com.example.data.remote.ChatMessage
import com.example.data.remote.Conversation
import com.example.data.remote.OperationType
import com.example.data.remote.SwipeRecord
import com.example.data.remote.UserProfile
import com.example.data.remote.VerificationSubmission
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.crypto.SecretKey

class KindredRepository(
    private val db: FirebaseFirestore,
    private val dao: KindredDao,
    private val crypto: E2eeCryptoManager
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        KindredDatabase.getInstance(context.applicationContext).kindredDao(),
        E2eeCryptoManager(context.applicationContext)
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Kindred.")
    }

    fun getPublicKeyB64(userId: String): String = crypto.getPublicKeyB64(userId)

    fun observeCachedProfiles(): Flow<List<CachedProfileEntity>> = dao.observeCachedProfiles()

    fun observeCachedConversations(): Flow<List<CachedConversationEntity>> = dao.observeConversations()

    fun observeCachedMessages(conversationId: String): Flow<List<CachedMessageEntity>> =
        dao.observeMessages(conversationId)

    fun observePendingOutboxCount(userId: String): Flow<Int> = dao.observePendingCount(userId)

    fun observeMyProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "User mismatch" }
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { snap -> snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    fun observeVerifications(userId: String): Flow<List<VerificationSubmission>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "User mismatch" }
        val colRef = db.collection("users").document(uid).collection("verifications")
        emitAll(
            colRef.orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(VerificationSubmission::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, colRef.path)
                    }
                    throw error
                }
        )
    }

    fun observeDiscoverableProfiles(userId: String): Flow<List<UserProfile>> = flow {
        val uid = requireUserId()
        val query = db.collection("users").whereEqualTo("discoverable", true)
        emitAll(
            query.snapshots()
                .map { snap ->
                    val list = snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.userId != uid && it.userId.isNotBlank() }
                    cacheProfilesLocally(list)
                    list
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, "users")
                    }
                    throw error
                }
        )
    }

    fun observeMySwipes(userId: String): Flow<List<SwipeRecord>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/swipes"
        emitAll(
            db.collection("users").document(uid).collection("swipes")
                .snapshots()
                .map { snap ->
                    snap.toObjects(SwipeRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("conversations")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    val items = snap.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    cacheConversationsLocally(uid, items)
                    items
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, "conversations")
                    }
                    throw error
                }
        )
    }

    fun observeMessages(userId: String, conversation: Conversation): Flow<List<CachedMessageEntity>> = flow {
        val uid = requireUserId()
        val path = "conversations/${conversation.id}/messages"
        emitAll(
            db.collection("conversations")
                .document(conversation.id)
                .collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    val remote = snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                    val key = resolveConversationKey(uid, conversation)
                    val mapped = remote.map { msg ->
                        val plain = crypto.decryptText(msg.ciphertextB64, msg.ivB64, key)
                            ?: "[Encrypted message - verify key]"
                        val mediaUri = if (msg.mediaCiphertextB64.isNotBlank() && msg.mediaIvB64.isNotBlank()) {
                            runCatching {
                                val raw = crypto.decryptBytes(msg.mediaCiphertextB64, msg.mediaIvB64, key)
                                "data:image/jpeg;base64," + android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP)
                            }.getOrDefault("")
                        } else ""
                        CachedMessageEntity(
                            messageId = msg.id,
                            conversationId = conversation.id,
                            senderId = msg.senderId,
                            senderName = msg.senderName,
                            msgType = msg.msgType,
                            plaintextBody = plain,
                            mediaDataUri = mediaUri,
                            syncStatus = "SYNCED",
                            createdAtMillis = (msg.createdAt?.seconds ?: (System.currentTimeMillis() / 1000)) * 1000L
                        )
                    }
                    dao.upsertMessages(mapped)
                    mapped
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeActiveCalls(userId: String, conversationId: String): Flow<List<CallSession>> = flow {
        val uid = requireUserId()
        val path = "conversations/$conversationId/calls"
        emitAll(
            db.collection("conversations")
                .document(conversationId)
                .collection("calls")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureProfileInitialized(defaultName: String): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val snap = ref.get().await()
            val pubKey = crypto.getPublicKeyB64(uid)
            if (!snap.exists()) {
                val safeName = defaultName.trim().ifBlank { "Traveler" }.take(40).let {
                    if (it.length < 2) "Traveler" else it
                }
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "age" to 25L,
                    "bio" to "Privacy-first explorer on Kindred.",
                    "cityLabel" to "Location Private",
                    "approxLat" to 0.0,
                    "approxLng" to 0.0,
                    "publicKeyB64" to pubKey,
                    "interests" to listOf("Travel", "Music", "Coffee"),
                    "verified" to false,
                    "verificationScore" to 0.0,
                    "discoverable" to true,
                    "safetySummary" to "E2EE Active",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            } else if (snap.getString("publicKeyB64") != pubKey) {
                ref.update(
                    mapOf(
                        "publicKeyB64" to pubKey,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        displayName: String,
        age: Long,
        bio: String,
        cityLabel: String,
        approxLat: Double,
        approxLng: Double,
        interests: List<String>,
        discoverable: Boolean,
        photoDataUri: String? = null
    ): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val safeName = displayName.trim().take(40)
            require(safeName.length >= 2) { "Display name must be at least 2 characters." }
            val safeAge = age.coerceIn(18L, 110L)
            val updates = mutableMapOf<String, Any>(
                "displayName" to safeName,
                "age" to safeAge,
                "bio" to bio.trim().take(300),
                "cityLabel" to cityLabel.trim().take(80),
                "approxLat" to approxLat.coerceIn(-90.0, 90.0),
                "approxLng" to approxLng.coerceIn(-180.0, 180.0),
                "interests" to interests.map { it.trim().take(32) }.filter { it.isNotEmpty() }.take(8),
                "discoverable" to discoverable,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!photoDataUri.isNullOrBlank() && photoDataUri.length <= 155_000) {
                updates["photoDataUri"] = photoDataUri
            }
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun syncPrivateSettings(prefs: LocalUserPreferences): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("private").document("settings")
            path = ref.path
            val existing = ref.get().await()
            if (!existing.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "liveSafetyShareEnabled" to prefs.liveSafetyShareEnabled,
                        "shareExactCityOnly" to prefs.shareExactCityOnly,
                        "maxDistanceKm" to prefs.maxDistanceKm.toLong().coerceIn(5L, 500L),
                        "batteryTier" to prefs.batteryTier.name,
                        "offlineTravelEnabled" to prefs.offlineTravelEnabled,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "liveSafetyShareEnabled" to prefs.liveSafetyShareEnabled,
                        "shareExactCityOnly" to prefs.shareExactCityOnly,
                        "maxDistanceKm" to prefs.maxDistanceKm.toLong().coerceIn(5L, 500L),
                        "batteryTier" to prefs.batteryTier.name,
                        "offlineTravelEnabled" to prefs.offlineTravelEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically records a real-time selfie verification audit record and flips `verified = true`
     * on the user's profile (enforced by `existsAfter` in firestore.rules).
     */
    suspend fun submitSelfieVerification(
        similarityScore: Double,
        selfieBytes: ByteArray,
        profilePhotoBytes: ByteArray,
        profilePhotoDataUri: String?,
        challengeSteps: List<String>
    ): Result<String> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val verificationId = "verif_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val verifRef = db.collection("users").document(uid)
                .collection("verifications").document(verificationId)
            val userRef = db.collection("users").document(uid)
            path = verifRef.path

            val selfieHash = crypto.sha256Hex(selfieBytes)
            val profileHash = crypto.sha256Hex(profilePhotoBytes)
            val clampedScore = similarityScore.coerceIn(0.0, 1.0)
            val steps = challengeSteps.take(6).ifEmpty { listOf("CENTER", "TURN_LEFT", "SMILE") }

            val batch = db.batch()
            batch.set(
                verifRef,
                mapOf(
                    "userId" to uid,
                    "livenessPassed" to true,
                    "landmarkSimilarity" to clampedScore,
                    "selfieDigestSha256" to selfieHash,
                    "profilePhotoDigestSha256" to profileHash,
                    "challengeSteps" to steps,
                    "status" to "VERIFIED",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            val userUpdates = mutableMapOf<String, Any>(
                "verified" to true,
                "verificationScore" to clampedScore,
                "lastVerificationId" to verificationId,
                "safetySummary" to "Selfie Liveness Verified",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!profilePhotoDataUri.isNullOrBlank() && profilePhotoDataUri.length <= 155_000) {
                userUpdates["photoDataUri"] = profilePhotoDataUri
            }
            batch.update(userRef, userUpdates)
            batch.commit().await()
            Result.success(verificationId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun recordSwipe(
        myProfile: UserProfile?,
        target: UserProfile,
        direction: String,
        isOnline: Boolean
    ): Result<String?> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        dao.markProfileSwiped(target.userId, direction)

        if (!isOnline) {
            dao.enqueueOutbox(
                PendingOutboxEntity(
                    ownerUserId = uid,
                    actionType = "SWIPE",
                    targetId = target.userId,
                    payloadPrimary = direction,
                    payloadSecondary = target.displayName,
                    payloadExtra = target.publicKeyB64,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
            return Result.success(null)
        }

        return pushSwipeOnline(uid, myProfile?.displayName ?: "You", target.userId, target.displayName, target.publicKeyB64, direction)
    }

    private suspend fun pushSwipeOnline(
        uid: String,
        myName: String,
        targetUid: String,
        targetName: String,
        targetPubKey: String,
        direction: String
    ): Result<String?> {
        var path = "users/$uid/swipes/$targetUid"
        return try {
            db.collection("users").document(uid)
                .collection("swipes").document(targetUid)
                .set(
                    mapOf(
                        "targetUserId" to targetUid,
                        "direction" to direction,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()

            if (direction == "LIKE" || direction == "SUPER") {
                val sorted = listOf(uid, targetUid).sorted()
                val convId = "dm_${sorted[0].take(14)}_${sorted[1].take(14)}"
                val convRef = db.collection("conversations").document(convId)
                path = convRef.path
                val existing = convRef.get().await()
                if (!existing.exists()) {
                    val sessionKey = crypto.generateGroupSessionKey()
                    val myPub = crypto.getPublicKeyB64(uid)
                    val wrapped = mutableMapOf<String, String>()
                    wrapped[uid] = crypto.wrapSessionKeyForMember(uid, myPub, convId, sessionKey)
                    if (targetPubKey.isNotBlank()) {
                        wrapped[targetUid] = crypto.wrapSessionKeyForMember(uid, targetPubKey, convId, sessionKey)
                    }
                    convRef.set(
                        mapOf(
                            "title" to targetName.take(60),
                            "type" to "DIRECT",
                            "creatorId" to uid,
                            "memberUids" to sorted,
                            "memberNames" to mapOf(uid to myName.take(40), targetUid to targetName.take(40)),
                            "wrappedKeys" to wrapped,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                return Result.success(convId)
            }
            Result.success(null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createGroupChat(
        title: String,
        myName: String,
        members: List<UserProfile>
    ): Result<String> {
        var path = "conversations"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(60)
            require(cleanTitle.isNotEmpty()) { "Group title cannot be empty." }
            val distinctMembers = members.filter { it.userId != uid }.distinctBy { it.userId }.take(24)
            require(distinctMembers.isNotEmpty()) { "Select at least 1 other member for a group chat." }

            val convId = "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val convRef = db.collection("conversations").document(convId)
            path = convRef.path

            val sessionKey = crypto.generateGroupSessionKey()
            val myPub = crypto.getPublicKeyB64(uid)
            val allUids = listOf(uid) + distinctMembers.map { it.userId }
            val memberNames = mutableMapOf(uid to myName.take(40))
            val wrappedKeys = mutableMapOf(uid to crypto.wrapSessionKeyForMember(uid, myPub, convId, sessionKey))

            distinctMembers.forEach { member ->
                memberNames[member.userId] = member.displayName.take(40)
                if (member.publicKeyB64.isNotBlank()) {
                    wrappedKeys[member.userId] = crypto.wrapSessionKeyForMember(
                        uid,
                        member.publicKeyB64,
                        convId,
                        sessionKey
                    )
                }
            }

            convRef.set(
                mapOf(
                    "title" to cleanTitle,
                    "type" to "GROUP",
                    "creatorId" to uid,
                    "memberUids" to allUids,
                    "memberNames" to memberNames,
                    "wrappedKeys" to wrappedKeys,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendEncryptedMessage(
        conversation: Conversation,
        senderName: String,
        plaintext: String,
        attachedBitmap: Bitmap?,
        isOnline: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Sign in required"))
        val cleanText = plaintext.trim()
        if (cleanText.isEmpty() && attachedBitmap == null) {
            return Result.failure(IllegalArgumentException("Message cannot be empty"))
        }

        val mediaUri = attachedBitmap?.let { ImageCodec.bitmapToDataUri(it, 75_000) } ?: ""
        val localMsgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val msgType = if (attachedBitmap != null) "PHOTO" else "TEXT"
        val bodyToEncrypt = cleanText.ifBlank { "Shared an encrypted photo" }

        if (!isOnline) {
            dao.upsertMessages(
                listOf(
                    CachedMessageEntity(
                        messageId = localMsgId,
                        conversationId = conversation.id,
                        senderId = uid,
                        senderName = senderName,
                        msgType = msgType,
                        plaintextBody = bodyToEncrypt,
                        mediaDataUri = mediaUri,
                        syncStatus = "PENDING_SYNC",
                        createdAtMillis = System.currentTimeMillis()
                    )
                )
            )
            dao.enqueueOutbox(
                PendingOutboxEntity(
                    ownerUserId = uid,
                    actionType = "MESSAGE",
                    targetId = conversation.id,
                    payloadPrimary = bodyToEncrypt,
                    payloadSecondary = mediaUri,
                    payloadExtra = "$localMsgId|$senderName",
                    createdAtMillis = System.currentTimeMillis()
                )
            )
            return Result.success(Unit)
        }

        return pushMessageOnline(
            uid = uid,
            senderName = senderName,
            conversation = conversation,
            messageId = localMsgId,
            bodyText = bodyToEncrypt,
            mediaDataUri = mediaUri
        )
    }

    private suspend fun pushMessageOnline(
        uid: String,
        senderName: String,
        conversation: Conversation,
        messageId: String,
        bodyText: String,
        mediaDataUri: String
    ): Result<Unit> {
        var path = "conversations/${conversation.id}/messages/$messageId"
        return try {
            val key = resolveConversationKey(uid, conversation)
            val encText = crypto.encryptText(bodyText, key)
            val msgType = if (mediaDataUri.isNotBlank()) "PHOTO" else "TEXT"

            val payload = mutableMapOf<String, Any>(
                "conversationId" to conversation.id,
                "senderId" to uid,
                "senderName" to senderName.take(50).ifBlank { "Member" },
                "memberUids" to conversation.memberUids,
                "msgType" to msgType,
                "ciphertextB64" to encText.ciphertextB64,
                "ivB64" to encText.ivB64,
                "createdAt" to FieldValue.serverTimestamp()
            )
            if (mediaDataUri.isNotBlank()) {
                val rawBytes = android.util.Base64.decode(
                    mediaDataUri.substringAfter("base64,", mediaDataUri),
                    android.util.Base64.NO_WRAP
                )
                val encMedia = crypto.encryptBytes(rawBytes, key)
                payload["mediaCiphertextB64"] = encMedia.ciphertextB64
                payload["mediaIvB64"] = encMedia.ivB64
            }

            val msgRef = db.collection("conversations").document(conversation.id)
                .collection("messages").document(messageId)
            val convRef = db.collection("conversations").document(conversation.id)

            val batch = db.batch()
            batch.set(msgRef, payload)
            batch.update(
                convRef,
                mapOf(
                    "lastMessagePreviewCiphertext" to encText.ciphertextB64,
                    "lastMessagePreviewIv" to encText.ivB64,
                    "lastSenderId" to uid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()

            dao.upsertMessages(
                listOf(
                    CachedMessageEntity(
                        messageId = messageId,
                        conversationId = conversation.id,
                        senderId = uid,
                        senderName = senderName,
                        msgType = msgType,
                        plaintextBody = bodyText,
                        mediaDataUri = mediaDataUri,
                        syncStatus = "SYNCED",
                        createdAtMillis = System.currentTimeMillis()
                    )
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun startEncryptedCall(
        conversation: Conversation,
        callerName: String,
        callType: String
    ): Result<CallSession> {
        var path = "conversations/${conversation.id}/calls"
        return try {
            val uid = requireUserId()
            val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val callRef = db.collection("conversations").document(conversation.id)
                .collection("calls").document(callId)
            path = callRef.path
            val safetyCode = "${(1000..9999).random()}-${(1000..9999).random()}"

            callRef.set(
                mapOf(
                    "conversationId" to conversation.id,
                    "callerId" to uid,
                    "callerName" to callerName.take(50).ifBlank { "Member" },
                    "memberUids" to conversation.memberUids,
                    "callType" to callType,
                    "status" to "ACTIVE",
                    "safetyCode" to safetyCode,
                    "durationSec" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(
                CallSession(
                    id = callId,
                    conversationId = conversation.id,
                    callerId = uid,
                    callerName = callerName,
                    memberUids = conversation.memberUids,
                    callType = callType,
                    status = "ACTIVE",
                    safetyCode = safetyCode,
                    durationSec = 0L
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun endEncryptedCall(
        conversationId: String,
        callId: String,
        durationSec: Long
    ): Result<Unit> {
        var path = "conversations/$conversationId/calls/$callId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("calls").document(callId)
                .update(
                    mapOf(
                        "status" to "ENDED",
                        "durationSec" to durationSec.coerceIn(0L, 86400L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun flushPendingOutbox(userId: String): Int {
        val entries = dao.getOutboxForUser(userId)
        if (entries.isEmpty()) return 0
        var syncedCount = 0
        val mySnap = runCatching { db.collection("users").document(userId).get().await() }.getOrNull()
        val myName = mySnap?.getString("displayName") ?: "Traveler"

        for (entry in entries) {
            when (entry.actionType) {
                "SWIPE" -> {
                    val res = pushSwipeOnline(
                        uid = userId,
                        myName = myName,
                        targetUid = entry.targetId,
                        targetName = entry.payloadSecondary,
                        targetPubKey = entry.payloadExtra,
                        direction = entry.payloadPrimary
                    )
                    if (res.isSuccess) {
                        dao.deleteOutbox(entry.outboxId)
                        syncedCount++
                    }
                }
                "MESSAGE" -> {
                    val convSnap = runCatching {
                        db.collection("conversations").document(entry.targetId).get().await()
                    }.getOrNull()
                    val conv = convSnap?.toObject(Conversation::class.java)
                    if (conv != null) {
                        val parts = entry.payloadExtra.split("|", limit = 2)
                        val msgId = parts.getOrElse(0) { "msg_${System.currentTimeMillis()}" }
                        val sName = parts.getOrElse(1) { myName }
                        val res = pushMessageOnline(
                            uid = userId,
                            senderName = sName,
                            conversation = conv,
                            messageId = msgId,
                            bodyText = entry.payloadPrimary,
                            mediaDataUri = entry.payloadSecondary
                        )
                        if (res.isSuccess) {
                            dao.deleteOutbox(entry.outboxId)
                            syncedCount++
                        }
                    }
                }
            }
        }
        return syncedCount
    }

    suspend fun resolveConversationKey(myUserId: String, conversation: Conversation): SecretKey {
        val wrapped = conversation.wrappedKeys[myUserId]
        if (!wrapped.isNullOrBlank()) {
            val creatorPub = runCatching {
                db.collection("users").document(conversation.creatorId).get().await().getString("publicKeyB64")
            }.getOrNull()
            if (!creatorPub.isNullOrBlank()) {
                crypto.unwrapSessionKey(myUserId, creatorPub, conversation.id, wrapped)?.let { return it }
            }
        }
        return crypto.deriveFallbackKey(conversation.id)
    }

    private suspend fun cacheProfilesLocally(profiles: List<UserProfile>) {
        val entities = profiles.map { p ->
            CachedProfileEntity(
                userId = p.userId,
                displayName = p.displayName,
                age = p.age,
                bio = p.bio,
                cityLabel = p.cityLabel,
                approxLat = p.approxLat,
                approxLng = p.approxLng,
                publicKeyB64 = p.publicKeyB64,
                photoDataUri = p.photoDataUri,
                interestsJoined = p.interests.joinToString(","),
                verified = p.verified,
                verificationScore = p.verificationScore,
                swipedDirection = null,
                updatedAtMillis = (p.updatedAt?.seconds ?: (System.currentTimeMillis() / 1000)) * 1000L
            )
        }
        dao.upsertProfiles(entities)
    }

    private suspend fun cacheConversationsLocally(myUserId: String, conversations: List<Conversation>) {
        val entities = conversations.map { c ->
            val preview = if (c.lastMessagePreviewCiphertext.isNotBlank() && c.lastMessagePreviewIv.isNotBlank()) {
                val key = resolveConversationKey(myUserId, c)
                crypto.decryptText(c.lastMessagePreviewCiphertext, c.lastMessagePreviewIv, key)
                    ?: "Encrypted message"
            } else {
                "End-to-end encrypted chat ready"
            }
            CachedConversationEntity(
                conversationId = c.id,
                title = c.title,
                type = c.type,
                creatorId = c.creatorId,
                memberUidsJoined = c.memberUids.joinToString(","),
                memberNamesEncoded = c.memberNames.entries.joinToString(";") { "${it.key}:${it.value}" },
                wrappedKeysEncoded = c.wrappedKeys.entries.joinToString(";") { "${it.key}:${it.value}" },
                lastDecryptedPreview = preview,
                updatedAtMillis = (c.updatedAt?.seconds ?: (System.currentTimeMillis() / 1000)) * 1000L
            )
        }
        dao.upsertConversations(entities)
    }
}
