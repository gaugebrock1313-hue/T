package com.example.ui.discover

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.image.ImageCodec
import com.example.data.remote.UiState
import com.example.data.remote.UserProfile
import com.example.ui.components.E2eePill
import com.example.ui.components.OfflineTravelBanner
import com.example.ui.components.VerifiedShieldBadge
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    snackbarHostState: SnackbarHostState,
    onNavigateToVerify: () -> Unit,
    onOpenChat: (String) -> Unit
) {
    val feedState by viewModel.discoveryFeed.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val pendingOutbox by viewModel.pendingOutboxCount.collectAsStateWithLifecycle()
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val bannerEvent by viewModel.bannerEvent.collectAsStateWithLifecycle()

    var showFilterSheet by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.refreshFuzzyLocation()
    }

    LaunchedEffect(bannerEvent) {
        bannerEvent?.let { evt ->
            snackbarHostState.showSnackbar(evt.message)
            evt.conversationId?.let { onOpenChat(it) }
            viewModel.clearBannerEvent()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            // Editorial Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Discover",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Within ${prefs.maxDistanceKm} km • Free E2EE",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = { locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("refresh_location_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MyLocation,
                            contentDescription = "Update privacy-fuzzed location",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { showFilterSheet = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("open_distance_filters_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Distance and safety filters",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            if (myProfile != null && myProfile?.verified == false) {
                Surface(
                    onClick = onNavigateToVerify,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("verify_prompt_banner"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Verify selfie",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Complete Live Selfie Verification",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Earn your verified badge & boost trust in discovery.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            OfflineTravelBanner(
                visible = !isOnline || prefs.offlineTravelEnabled,
                pendingCount = pendingOutbox,
                isOnline = isOnline,
                onSyncNow = { viewModel.flushOutboxNow() }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                when (val state = feedState) {
                    UiState.Loading -> {
                        CircularProgressIndicator()
                    }
                    is UiState.Error -> {
                        DiscoveryEmptyState(
                            title = "Offline Travel Cache Ready",
                            subtitle = state.message,
                            maxDistanceKm = prefs.maxDistanceKm,
                            onWidenRadius = { viewModel.updateMaxDistance(500) },
                            onUpdateLocation = { locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
                        )
                    }
                    is UiState.Success -> {
                        if (state.data.isEmpty()) {
                            DiscoveryEmptyState(
                                title = "No More Profiles Nearby",
                                subtitle = "Real verified members who sign in within ${prefs.maxDistanceKm} km appear here automatically. Try expanding to Global Travel (500 km).",
                                maxDistanceKm = prefs.maxDistanceKm,
                                onWidenRadius = { viewModel.updateMaxDistance(500) },
                                onUpdateLocation = { locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
                            )
                        } else {
                            val topItem = state.data.first()
                            SwipeableProfileCard(
                                item = topItem,
                                onSwipeLeft = { viewModel.swipe(topItem.profile, "PASS") },
                                onSwipeRight = { viewModel.swipe(topItem.profile, "LIKE") },
                                onSuperConnect = { viewModel.swipe(topItem.profile, "SUPER") }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Distance & Discovery Safety",
                    style = MaterialTheme.typography.headlineMedium
                )
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Maximum Distance", style = MaterialTheme.typography.titleMedium)
                        Text("${prefs.maxDistanceKm} km", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = prefs.maxDistanceKm.toFloat(),
                        onValueChange = { viewModel.updateMaxDistance(it.roundToInt()) },
                        valueRange = 5f..500f,
                        modifier = Modifier.testTag("distance_radius_slider")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Selfie-Verified Profiles Only", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Hide accounts that haven't completed real-time liveness checks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.verifiedOnly,
                        onCheckedChange = { viewModel.updateVerifiedOnly(it) },
                        modifier = Modifier.testTag("verified_only_switch")
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwipeableProfileCard(
    item: DiscoveryCardItem,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onSuperConnect: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val offsetX = remember(item.profile.userId) { Animatable(0f) }
    val offsetY = remember(item.profile.userId) { Animatable(0f) }
    val bitmap = remember(item.profile.photoDataUri) {
        if (item.profile.photoDataUri.isNotBlank()) ImageCodec.dataUriToBitmap(item.profile.photoDataUri) else null
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                .rotate(offsetX.value / 42f)
                .pointerInput(item.profile.userId) {
                    detectDragGestures(
                        onDragEnd = {
                            scope.launch {
                                when {
                                    offsetX.value > 220f -> {
                                        offsetX.animateTo(900f, spring())
                                        onSwipeRight()
                                    }
                                    offsetX.value < -220f -> {
                                        offsetX.animateTo(-900f, spring())
                                        onSwipeLeft()
                                    }
                                    else -> {
                                        launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                        launch { offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                    }
                                }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                offsetX.snapTo(offsetX.value + dragAmount.x)
                                offsetY.snapTo(offsetY.value + dragAmount.y * 0.35f)
                            }
                        }
                    )
                }
                .testTag("discovery_profile_card"),
            shape = MaterialTheme.shapes.extraLarge,
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "${item.profile.displayName} profile photo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.secondaryContainer
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.profile.displayName.take(1).uppercase(),
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                // Scrim for legible typography over photo
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.84f)
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    VerifiedShieldBadge(verified = item.profile.verified)
                    E2eePill()
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${item.profile.displayName}, ${item.profile.age}",
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = "Distance",
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = item.distanceLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                    }
                    if (item.profile.bio.isNotBlank()) {
                        Text(
                            text = item.profile.bio,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 3
                        )
                    }
                    if (item.profile.interests.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item.profile.interests.take(5).forEach { tag ->
                                AssistChip(
                                    onClick = {},
                                    label = { Text(tag, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Swipe Action Buttons (minimum 48dp+ touch targets)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledIconButton(
                onClick = onSwipeLeft,
                modifier = Modifier
                    .size(58.dp)
                    .testTag("swipe_pass_button"),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Pass profile", modifier = Modifier.size(26.dp))
            }

            FilledIconButton(
                onClick = onSuperConnect,
                modifier = Modifier
                    .size(54.dp)
                    .testTag("swipe_super_button"),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f),
                    contentColor = MaterialTheme.colorScheme.onBackground
                )
            ) {
                Icon(Icons.Filled.Star, contentDescription = "Priority encrypted connect", modifier = Modifier.size(24.dp))
            }

            FilledIconButton(
                onClick = onSwipeRight,
                modifier = Modifier
                    .size(64.dp)
                    .testTag("swipe_like_button"),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Filled.Favorite, contentDescription = "Connect for free E2EE chat", modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun DiscoveryEmptyState(
    title: String,
    subtitle: String,
    maxDistanceKm: Int,
    onWidenRadius: () -> Unit,
    onUpdateLocation: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_offline_travel),
                contentDescription = "Global travel discovery",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(MaterialTheme.shapes.large),
                contentScale = ContentScale.Crop
            )
            Icon(
                imageVector = Icons.Filled.Explore,
                contentDescription = "Discovery compass",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp)
            )
            Text(text = title, style = MaterialTheme.typography.headlineMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (maxDistanceKm < 500) {
                    Button(
                        onClick = onWidenRadius,
                        modifier = Modifier.testTag("widen_radius_button")
                    ) {
                        Text("Global (500 km)")
                    }
                }
                OutlinedButton(
                    onClick = onUpdateLocation,
                    modifier = Modifier.testTag("empty_update_location_button")
                ) {
                    Text("Refresh Location")
                }
            }
        }
    }
}
