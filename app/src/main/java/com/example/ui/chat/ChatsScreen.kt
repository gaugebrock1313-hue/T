package com.example.ui.chat

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.image.ImageCodec
import com.example.data.local.CachedMessageEntity
import com.example.data.remote.UiState
import com.example.data.remote.UserProfile
import com.example.ui.components.E2eePill
import com.example.ui.components.ProfileAvatar

@Composable
fun ChatsScreen(
    viewModel: ChatsViewModel,
    currentUserId: String,
    snackbarHostState: SnackbarHostState
) {
    val conversationsState by viewModel.conversationsUiState.collectAsStateWithLifecycle()
    val selectedConversation by viewModel.selectedConversation.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val discoverablePeers by viewModel.discoverablePeers.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val notice by viewModel.chatNotice.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()

    var showCreateGroupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(notice) {
        notice?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearNotice()
        }
    }

    if (activeCall != null) {
        EncryptedCallOverlay(
            callState = activeCall!!,
            onToggleMute = { viewModel.toggleMute() },
            onToggleSpeaker = { viewModel.toggleSpeaker() },
            onEndCall = { viewModel.endCall() }
        )
        return
    }

    if (selectedConversation != null) {
        BackHandler { viewModel.selectConversation(null) }
        val itemMeta = (conversationsState as? UiState.Success)?.data
            ?.firstOrNull { it.conversation.id == selectedConversation!!.id }
        ChatDetailScreen(
            conversationTitle = selectedConversation!!.title,
            conversationType = selectedConversation!!.type,
            memberCount = selectedConversation!!.memberUids.size,
            safetyFingerprint = itemMeta?.safetyFingerprint ?: "VERIFIED-E2EE",
            messagesState = messagesState,
            currentUserId = currentUserId,
            isOnline = isOnline,
            onBack = { viewModel.selectConversation(null) },
            onSendMessage = { txt, bmp -> viewModel.sendMessage(txt, bmp) },
            onStartAudioCall = { viewModel.startFreeCall("AUDIO") },
            onStartVideoCall = { viewModel.startFreeCall("VIDEO") }
        )
        return
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateGroupDialog = true },
                modifier = Modifier.testTag("create_group_chat_fab"),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Filled.GroupAdd, contentDescription = "Create encrypted group chat")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Encrypted Chats",
                            style = MaterialTheme.typography.headlineLarge
                        )
                        Text(
                            text = "Free 1:1, Group & Audio/Video Calls • Cloud Synced",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    E2eePill()
                }

                when (val state = conversationsState) {
                    UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    is UiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(state.message, color = MaterialTheme.colorScheme.error)
                    }
                    is UiState.Success -> {
                        if (state.data.isEmpty()) {
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                                shape = MaterialTheme.shapes.extraLarge
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = "E2EE ready",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = "No Conversations Yet",
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        text = "Connect with someone in Discover or tap the Group button to start an end-to-end encrypted group chat.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(state.data, key = { it.conversation.id }) { item ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { viewModel.selectConversation(item.conversation) }
                                            .testTag("conversation_card_${item.conversation.id}"),
                                        shape = MaterialTheme.shapes.large
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            ProfileAvatar(
                                                photoDataUri = "",
                                                displayName = item.conversation.title,
                                                size = 50.dp
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = item.conversation.title,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (item.conversation.type == "GROUP") {
                                                        Surface(
                                                            shape = MaterialTheme.shapes.extraSmall,
                                                            color = MaterialTheme.colorScheme.secondaryContainer
                                                        ) {
                                                            Text(
                                                                text = "${item.conversation.memberUids.size} members",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = item.previewText,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Filled.Lock,
                                                contentDescription = "Encrypted thread",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupChatDialog(
            peers = discoverablePeers,
            onDismiss = { showCreateGroupDialog = false },
            onCreate = { title, selected ->
                showCreateGroupDialog = false
                viewModel.createGroupChat(title, selected)
            }
        )
    }
}

@Composable
private fun ChatDetailScreen(
    conversationTitle: String,
    conversationType: String,
    memberCount: Int,
    safetyFingerprint: String,
    messagesState: UiState<List<CachedMessageEntity>>,
    currentUserId: String,
    isOnline: Boolean,
    onBack: () -> Unit,
    onSendMessage: (String, Bitmap?) -> Unit,
    onStartAudioCall: () -> Unit,
    onStartVideoCall: () -> Unit
) {
    val context = LocalContext.current
    var draftText by remember { mutableStateOf("") }
    var attachedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showFingerprintDialog by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { attachedBitmap = ImageCodec.uriToBitmap(context, it, 640) }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            // Top Bar
            Surface(tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("chat_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to chats")
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showFingerprintDialog = true }
                    ) {
                        Text(
                            text = conversationTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "E2EE active",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (conversationType == "GROUP") {
                                    "Group E2EE ($memberCount) • Tap for safety key"
                                } else {
                                    "E2EE • Tap to verify safety key"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onStartAudioCall,
                        modifier = Modifier.size(48.dp).testTag("free_audio_call_button")
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = "Free encrypted audio call", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = onStartVideoCall,
                        modifier = Modifier.size(48.dp).testTag("free_video_call_button")
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = "Free encrypted video call", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            if (!isOnline) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Offline mode: Encrypted messages queued locally for sync.",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }

            // Message List
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (messagesState) {
                    UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    is UiState.Error -> Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(messagesState.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is UiState.Success -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(messagesState.data, key = { it.messageId }) { msg ->
                                val isMine = msg.senderId == currentUserId
                                MessageBubble(message = msg, isMine = isMine)
                            }
                        }
                    }
                }
            }

            // Attachment preview
            if (attachedBitmap != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            bitmap = attachedBitmap!!.asImageBitmap(),
                            contentDescription = "Selected encrypted photo",
                            modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Encrypted photo ready", style = MaterialTheme.typography.labelLarge)
                    }
                    TextButton(onClick = { attachedBitmap = null }) { Text("Remove") }
                }
            }

            // Input bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.size(48.dp).testTag("attach_encrypted_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddPhotoAlternate,
                        contentDescription = "Share encrypted photo",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    placeholder = { Text("Encrypted message (100% free)...") },
                    modifier = Modifier.weight(1f).testTag("chat_message_input"),
                    maxLines = 3,
                    shape = MaterialTheme.shapes.large
                )
                FilledIconButton(
                    onClick = {
                        onSendMessage(draftText, attachedBitmap)
                        draftText = ""
                        attachedBitmap = null
                    },
                    modifier = Modifier.size(48.dp).testTag("send_message_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send encrypted message")
                }
            }
        }
    }

    if (showFingerprintDialog) {
        AlertDialog(
            onDismissRequest = { showFingerprintDialog = false },
            title = { Text("E2EE Safety Fingerprint") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Compare this SHA-256 ECDH safety number with your connection to verify zero interception:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = safetyFingerprint,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFingerprintDialog = false }) { Text("Done") }
            }
        )
    }
}

@Composable
private fun MessageBubble(message: CachedMessageEntity, isMine: Boolean) {
    val bmp = remember(message.mediaDataUri) {
        if (message.mediaDataUri.isNotBlank()) ImageCodec.dataUriToBitmap(message.mediaDataUri) else null
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!isMine) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Encrypted shared photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .padding(vertical = 6.dp)
                            .clip(MaterialTheme.shapes.medium),
                        contentScale = ContentScale.Crop
                    )
                }
                Text(
                    text = message.plaintextBody,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (message.syncStatus == "PENDING_SYNC") {
                    Text(
                        text = "Queued offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isMine) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateGroupChatDialog(
    peers: List<UserProfile>,
    onDismiss: () -> Unit,
    onCreate: (String, List<UserProfile>) -> Unit
) {
    var title by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<UserProfile>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Encrypted Group Chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Group Name (e.g. Kyoto Foodies)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("group_title_input")
                )
                Text(
                    text = if (peers.isEmpty()) "No other discoverable members available yet." else "Select members (each gets a wrapped group key):",
                    style = MaterialTheme.typography.bodyMedium
                )
                peers.take(8).forEach { peer ->
                    val checked = selected.any { it.userId == peer.userId }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selected.removeAll { it.userId == peer.userId }
                                else selected.add(peer)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text(peer.displayName, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, selected.toList()) },
                enabled = title.isNotBlank() && selected.isNotEmpty(),
                modifier = Modifier.testTag("confirm_create_group_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EncryptedCallOverlay(
    callState: ActiveCallUiState,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onEndCall: () -> Unit
) {
    val mins = callState.elapsedSeconds / 60
    val secs = callState.elapsedSeconds % 60
    val timerText = "%02d:%02d".format(mins, secs)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Free Encrypted ${callState.session.callType} Call",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            ProfileAvatar(photoDataUri = "", displayName = callState.session.callerName, size = 110.dp)
            Text(
                text = timerText,
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "SAS Verification Code: ${callState.session.safetyCode}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                FilledIconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(58.dp).testTag("call_mute_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (callState.muted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Icon(
                        if (callState.muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                        contentDescription = "Toggle mute"
                    )
                }
                FilledIconButton(
                    onClick = onToggleSpeaker,
                    modifier = Modifier.size(58.dp).testTag("call_speaker_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (callState.speakerOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Toggle speaker")
                }
                FilledIconButton(
                    onClick = onEndCall,
                    modifier = Modifier.size(64.dp).testTag("call_end_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Filled.CallEnd, contentDescription = "End encrypted call")
                }
            }
        }
    }
}
