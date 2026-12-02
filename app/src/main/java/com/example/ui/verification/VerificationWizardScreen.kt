package com.example.ui.verification

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.image.ImageCodec
import com.example.core.verification.LivenessStep
import com.example.data.remote.UiState
import com.example.ui.components.VerifiedShieldBadge
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerificationWizardScreen(
    viewModel: VerificationViewModel
) {
    val context = LocalContext.current
    val wizard by viewModel.wizard.collectAsStateWithLifecycle()
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val historyState by viewModel.verificationHistory.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showBackendProposalSheet by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) viewModel.startLivenessCameraStep()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let {
            ImageCodec.uriToBitmap(context, it, 640)?.let { bmp ->
                viewModel.setProfilePhoto(bmp)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Selfie Verification",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Text(
                        text = "Prevent fake profiles with real-time liveness & geometry checks.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                VerifiedShieldBadge(verified = myProfile?.verified == true)
            }

            // Stepper Progress
            val stepProgress = when (wizard.stage) {
                WizardStage.STEP_1_PHOTO_CONSENT -> 0.25f
                WizardStage.STEP_2_LIVE_SELFIE_LIVENESS -> 0.55f
                WizardStage.STEP_3_COMPARING_AND_ATTESTING -> 0.85f
                WizardStage.STEP_4_VERIFIED_RESULT -> 1.0f
            }
            LinearProgressIndicator(
                progress = { stepProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(MaterialTheme.shapes.small)
            )

            AnimatedContent(targetState = wizard.stage, label = "VerificationStage") { stage ->
                when (stage) {
                    WizardStage.STEP_1_PHOTO_CONSENT -> {
                        Step1PhotoAndConsentCard(
                            wizard = wizard,
                            existingPhotoUri = myProfile?.photoDataUri.orEmpty(),
                            onPickProfilePhoto = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onContinueToCamera = {
                                if (hasCameraPermission) {
                                    viewModel.startLivenessCameraStep()
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        )
                    }
                    WizardStage.STEP_2_LIVE_SELFIE_LIVENESS -> {
                        Step2LiveCameraCard(
                            wizard = wizard,
                            hasCameraPermission = hasCameraPermission,
                            onRequestCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                            onFrameAnalyzed = { bmp -> viewModel.onLiveCameraFrame(bmp) },
                            onManualCapture = { bmp -> viewModel.captureSelfieManually(bmp) },
                            onBack = { viewModel.resetWizard() }
                        )
                    }
                    WizardStage.STEP_3_COMPARING_AND_ATTESTING -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Comparing Facial Landmarks & Attesting...",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Computing normalized eye-nose-mouth ratios, SHA-256 frame digests, and writing atomic Firestore verification proof.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    WizardStage.STEP_4_VERIFIED_RESULT -> {
                        Step4VerifiedResultCard(
                            wizard = wizard,
                            onStartOver = { viewModel.resetWizard() }
                        )
                    }
                }
            }

            // Backend Logic Proposal Button Card
            Card(
                onClick = { showBackendProposalSheet = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_backend_proposal_button"),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Architecture,
                                contentDescription = "Backend comparison architecture",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Backend Comparison & Validation Architecture",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Inspect the 5-stage server-side pipeline for anti-spoofing, embedding comparison, and privacy TTL.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Verification Audit History
            when (val hist = historyState) {
                is UiState.Success -> if (hist.data.isNotEmpty()) {
                    Text(
                        text = "Verification Audit Trail",
                        style = MaterialTheme.typography.titleMedium
                    )
                    hist.data.take(3).forEach { entry ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${entry.status} • ${(entry.landmarkSimilarity * 100).toInt()}% match",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = "Challenges: ${entry.challengeSteps.joinToString(" → ")}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "SHA256: ${entry.selfieDigestSha256.take(18)}…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Verified audit entry",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
                else -> {}
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showBackendProposalSheet) {
        ModalBottomSheet(onDismissRequest = { showBackendProposalSheet = false }) {
            BackendVerificationProposalContent()
        }
    }
}

@Composable
private fun Step1PhotoAndConsentCard(
    wizard: VerificationWizardState,
    existingPhotoUri: String,
    onPickProfilePhoto: () -> Unit,
    onContinueToCamera: () -> Unit
) {
    val existingBitmap = remember(existingPhotoUri) {
        if (existingPhotoUri.isNotBlank()) ImageCodec.dataUriToBitmap(existingPhotoUri) else null
    }
    val previewBmp = wizard.profileBitmap ?: existingBitmap

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Step 1 of 3 • Reference Photo & Consent",
                style = MaterialTheme.typography.titleLarge
            )

            if (previewBmp != null) {
                Image(
                    bitmap = previewBmp.asImageBitmap(),
                    contentDescription = "Selected profile photo for verification",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(MaterialTheme.shapes.large),
                    contentScale = ContentScale.Crop
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.img_verification_guide),
                    contentDescription = "Selfie verification guide",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(MaterialTheme.shapes.large),
                    contentScale = ContentScale.Crop
                )
            }

            Text(
                text = "Choose a clear front-facing profile photo, then complete a 3-second live camera challenge (Center → Turn Left → Smile) so fake or stolen photos cannot pass.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (wizard.errorMessage != null) {
                Text(
                    text = wizard.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onPickProfilePhoto,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("pick_verify_photo_button")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Photo")
                }
                Button(
                    onClick = onContinueToCamera,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("start_live_selfie_button")
                ) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Live Selfie")
                }
            }
        }
    }
}

@Composable
private fun Step2LiveCameraCard(
    wizard: VerificationWizardState,
    hasCameraPermission: Boolean,
    onRequestCamera: () -> Unit,
    onFrameAnalyzed: (Bitmap) -> Unit,
    onManualCapture: (Bitmap) -> Unit,
    onBack: () -> Unit
) {
    var latestBitmap by remember { mutableStateOf<Bitmap?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Step 2 of 3 • ${wizard.currentLivenessStep.prompt}",
                    style = MaterialTheme.typography.titleLarge
                )
                TextButton(onClick = onBack) { Text("Back") }
            }

            // Challenge chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LivenessStep.entries.forEach { step ->
                    val done = (step == LivenessStep.CENTER_FACE && "CENTER" in wizard.completedChallenges) ||
                        (step == LivenessStep.TURN_LEFT && "POSE_SHIFT" in wizard.completedChallenges) ||
                        (step == LivenessStep.SMILE_CAPTURE && "SMILE_CAPTURE" in wizard.completedChallenges)
                    val active = wizard.currentLivenessStep == step
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.small,
                        color = when {
                            done -> MaterialTheme.colorScheme.secondaryContainer
                            active -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = step.prompt,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            color = when {
                                done -> MaterialTheme.colorScheme.onSecondaryContainer
                                active -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            Text(
                text = wizard.currentLivenessStep.instruction,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onRequestCamera,
                            modifier = Modifier.testTag("grant_camera_permission_button")
                        ) {
                            Text("Enable Camera for Live Selfie")
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .clip(MaterialTheme.shapes.large)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    CameraXSelfiePreview(
                        onBitmapFrame = { bmp ->
                            latestBitmap = bmp
                            onFrameAnalyzed(bmp)
                        }
                    )
                    // Oval Face Alignment Overlay
                    val ringColor = if (wizard.liveFeedback?.faceDetected == true) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        Color.White.copy(alpha = 0.7f)
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 210.dp, height = 270.dp)
                            .border(BorderStroke(3.dp, ringColor), CircleShape)
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp),
                        shape = MaterialTheme.shapes.small,
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        val fb = wizard.liveFeedback
                        val statusText = when {
                            fb == null -> "Initializing ML Kit face detector..."
                            !fb.faceDetected -> "Looking for face in frame..."
                            else -> "Face locked • Yaw ${fb.headYawDeg.toInt()}° • Smile ${(fb.smileProbability * 100).toInt()}%"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (wizard.errorMessage != null) {
                    Text(
                        text = wizard.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Button(
                    onClick = { latestBitmap?.let(onManualCapture) },
                    enabled = latestBitmap != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("manual_selfie_capture_button")
                ) {
                    Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Capture & Verify Now")
                }
            }
        }
    }
}

@Composable
private fun Step4VerifiedResultCard(
    wizard: VerificationWizardState,
    onStartOver: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = "Verified badge granted",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Profile Verified!",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Facial geometry similarity: ${(wizard.similarityScore * 100).toInt()}% • Liveness passed (${wizard.completedChallenges.joinToString(", ")})",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            wizard.verificationId?.let { vid ->
                Text(
                    text = "Attestation ID: $vid",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            OutlinedButton(
                onClick = onStartOver,
                modifier = Modifier.testTag("reverify_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Run Verification Again")
            }
        }
    }
}

@Composable
private fun BackendVerificationProposalContent() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Backend Image Comparison Proposal",
                style = MaterialTheme.typography.headlineMedium
            )
        }
        Text(
            text = "Production server-side pipeline (Cloud Run / Cloud Functions) complementing on-device ML Kit liveness:",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ProposalStageCard(
            stage = "1. Ephemeral Signed Challenge Nonce",
            detail = "Backend issues a 90-second single-use liveness script (e.g. yaw-left + smile) bound to Firebase App Check & user UID to block replay attacks."
        )
        ProposalStageCard(
            stage = "2. Anti-Spoof & Frame Integrity Check",
            detail = "Server verifies camera metadata, screen-moire/glare heuristics, and multi-frame optical flow before running face matching."
        )
        ProposalStageCard(
            stage = "3. ArcFace / InsightFace 512-D Embedding Cosine Similarity",
            detail = "Extract 512-D face embeddings from the live selfie and uploaded profile photos; auto-approve if cosine similarity >= 0.82, queue manual review for 0.68–0.81, reject < 0.68."
        )
        ProposalStageCard(
            stage = "4. Sybil & Duplicate Account Prevention",
            detail = "Query a vector index (ScaNN / Vertex AI Vector Search) of hashed embeddings to detect ban evasion or multi-account bot farms without exposing raw photos."
        )
        ProposalStageCard(
            stage = "5. Atomic Attestation & Zero-Retention TTL",
            detail = "Cloud Function signs a Firestore VerificationSubmission + sets verified=true, then deletes the raw verification selfie after 24 hours."
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun ProposalStageCard(stage: String, detail: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = stage, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(text = detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CameraXSelfiePreview(
    onBitmapFrame: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { imageAnalysis ->
                        imageAnalysis.setAnalyzer(executor) { imageProxy ->
                            try {
                                val raw = imageProxy.toBitmap()
                                val rotation = imageProxy.imageInfo.rotationDegrees.toFloat()
                                val rotated = if (rotation != 0f) {
                                    val m = Matrix().apply { postRotate(rotation) }
                                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                                } else raw
                                onBitmapFrame(rotated)
                            } catch (_: Throwable) {
                            } finally {
                                imageProxy.close()
                            }
                        }
                    }

                val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }
        }
        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching {
                cameraProviderFuture.get().unbindAll()
            }
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}
