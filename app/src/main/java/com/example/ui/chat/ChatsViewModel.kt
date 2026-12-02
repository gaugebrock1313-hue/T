package com.example.ui.chat

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.crypto.E2eeCryptoManager
import com.example.core.network.ConnectivityObserver
import com.example.data.local.CachedMessageEntity
import com.example.data.remote.CallSession
import com.example.data.remote.Conversation
import com.example.data.remote.UiState
import com.example.data.remote.UserProfile
import com.example.data.repository.KindredRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ConversationListItem(
    val conversation: Conversation,
    val previewText: String,
    val safetyFingerprint: String
)

data class ActiveCallUiState(
    val session: CallSession,
    val elapsedSeconds: Long,
    val muted: Boolean = false,
    val speakerOn: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatsViewModel(
    private val repository: KindredRepository,
    private val crypto: E2eeCryptoManager,
    private val connectivityObserver: ConnectivityObserver,
    private val currentUserId: String
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = connectivityObserver.isOnline

    val myProfile: StateFlow<UserProfile?> = repository.observeMyProfile(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val discoverablePeers: StateFlow<List<UserProfile>> =
        repository.observeDiscoverableProfiles(currentUserId)
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val remoteConversations: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                emit(UiState.Error(fsErr?.message ?: error.message ?: "Failed to load chats"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val cachedConversations = repository.observeCachedConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val conversationsUiState: StateFlow<UiState<List<ConversationListItem>>> = combine(
        remoteConversations,
        cachedConversations,
        discoverablePeers,
        isOnline
    ) { remote, cached, peers, online ->
        val myPub = crypto.getPublicKeyB64(currentUserId)
        val cachedPreviewMap = cached.associateBy { it.conversationId }

        val list: List<Conversation>? = when {
            online && remote is UiState.Success -> remote.data
            cached.isNotEmpty() -> cached.map { c ->
                Conversation(
                    id = c.conversationId,
                    title = c.title,
                    type = c.type,
                    creatorId = c.creatorId,
                    memberUids = c.memberUidsJoined.split(",").filter { it.isNotBlank() }
                )
            }
            else -> null
        }

        if (list != null) {
            val items = list.map { conv ->
                val peerUid = conv.memberUids.firstOrNull { it != currentUserId }
                val peerPub = peers.firstOrNull { it.userId == peerUid }?.publicKeyB64 ?: conv.id
                val fp = crypto.computeSafetyFingerprint(myPub, peerPub)
                val preview = cachedPreviewMap[conv.id]?.lastDecryptedPreview ?: "End-to-end encrypted"
                ConversationListItem(conv, preview, fp)
            }
            UiState.Success(items)
        } else if (remote is UiState.Error) {
            UiState.Error(remote.message)
        } else {
            UiState.Loading
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _selectedConversation = MutableStateFlow<Conversation?>(null)
    val selectedConversation: StateFlow<Conversation?> = _selectedConversation.asStateFlow()

    val messagesState: StateFlow<UiState<List<CachedMessageEntity>>> = _selectedConversation
        .flatMapLatest { conv ->
            if (conv == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                combine(
                    repository.observeMessages(currentUserId, conv)
                        .map<List<CachedMessageEntity>, UiState<List<CachedMessageEntity>>> { UiState.Success(it) }
                        .catch { error ->
                            val fsErr = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (fsErr == null && error is CancellationException) throw error
                            emit(UiState.Error(fsErr?.message ?: error.message ?: "Offline cache mode"))
                        },
                    repository.observeCachedMessages(conv.id)
                ) { remoteState, cachedMsgs ->
                    if (isOnline.value && remoteState is UiState.Success) {
                        val pendingLocal = cachedMsgs.filter { it.syncStatus == "PENDING_SYNC" }
                        UiState.Success((remoteState.data + pendingLocal).distinctBy { it.messageId })
                    } else if (cachedMsgs.isNotEmpty()) {
                        UiState.Success(cachedMsgs)
                    } else {
                        remoteState
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _activeCall = MutableStateFlow<ActiveCallUiState?>(null)
    val activeCall: StateFlow<ActiveCallUiState?> = _activeCall.asStateFlow()

    private val _chatNotice = MutableStateFlow<String?>(null)
    val chatNotice: StateFlow<String?> = _chatNotice.asStateFlow()

    fun selectConversation(conv: Conversation?) {
        _selectedConversation.value = conv
    }

    fun selectConversationById(conversationId: String) {
        val current = (conversationsUiState.value as? UiState.Success)?.data
            ?.firstOrNull { it.conversation.id == conversationId }?.conversation
        if (current != null) _selectedConversation.value = current
    }

    fun sendMessage(text: String, bitmap: Bitmap?) {
        val conv = _selectedConversation.value ?: return
        val senderName = myProfile.value?.displayName ?: "Member"
        viewModelScope.launch {
            repository.sendEncryptedMessage(
                conversation = conv,
                senderName = senderName,
                plaintext = text,
                attachedBitmap = bitmap,
                isOnline = isOnline.value
            ).onFailure { err ->
                _chatNotice.value = err.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun createGroupChat(title: String, selectedMembers: List<UserProfile>) {
        val myName = myProfile.value?.displayName ?: "Creator"
        viewModelScope.launch {
            repository.createGroupChat(title, myName, selectedMembers)
                .onSuccess {
                    _chatNotice.value = "Created encrypted group \"$title\" with per-member wrapped keys."
                }
                .onFailure { err ->
                    _chatNotice.value = err.localizedMessage ?: "Unable to create group chat"
                }
        }
    }

    fun startFreeCall(callType: String) {
        val conv = _selectedConversation.value ?: return
        val myName = myProfile.value?.displayName ?: "Caller"
        viewModelScope.launch {
            repository.startEncryptedCall(conv, myName, callType)
                .onSuccess { session ->
                    _activeCall.value = ActiveCallUiState(session = session, elapsedSeconds = 0L)
                    launchCallTimer(session.id)
                }
                .onFailure { err ->
                    _chatNotice.value = err.localizedMessage ?: "Call signaling requires connectivity."
                }
        }
    }

    private fun launchCallTimer(callId: String) {
        viewModelScope.launch {
            while (_activeCall.value?.session?.id == callId) {
                delay(1000L)
                _activeCall.value?.let { cur ->
                    if (cur.session.id == callId) {
                        _activeCall.value = cur.copy(elapsedSeconds = cur.elapsedSeconds + 1)
                    }
                }
            }
        }
    }

    fun toggleMute() {
        _activeCall.value = _activeCall.value?.let { it.copy(muted = !it.muted) }
    }

    fun toggleSpeaker() {
        _activeCall.value = _activeCall.value?.let { it.copy(speakerOn = !it.speakerOn) }
    }

    fun endCall() {
        val active = _activeCall.value ?: return
        _activeCall.value = null
        viewModelScope.launch {
            repository.endEncryptedCall(
                conversationId = active.session.conversationId,
                callId = active.session.id,
                durationSec = active.elapsedSeconds
            )
        }
    }

    fun clearNotice() {
        _chatNotice.value = null
    }
}
