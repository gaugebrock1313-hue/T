package com.example.ui.verification

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.image.ImageCodec
import com.example.core.verification.FaceVerificationAnalyzer
import com.example.core.verification.LiveFaceFeedback
import com.example.core.verification.LivenessStep
import com.example.data.remote.UiState
import com.example.data.remote.UserProfile
import com.example.data.remote.VerificationSubmission
import com.example.data.repository.KindredRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WizardStage {
    STEP_1_PHOTO_CONSENT,
    STEP_2_LIVE_SELFIE_LIVENESS,
    STEP_3_COMPARING_AND_ATTESTING,
    STEP_4_VERIFIED_RESULT
}

data class VerificationWizardState(
    val stage: WizardStage = WizardStage.STEP_1_PHOTO_CONSENT,
    val profileBitmap: Bitmap? = null,
    val profilePhotoVector: List<Float> = emptyList(),
    val profilePhotoHasFace: Boolean = false,
    val selfieBitmap: Bitmap? = null,
    val currentLivenessStep: LivenessStep = LivenessStep.CENTER_FACE,
    val completedChallenges: List<String> = emptyList(),
    val liveFeedback: LiveFaceFeedback? = null,
    val similarityScore: Double = 0.0,
    val verificationId: String? = null,
    val isProcessing: Boolean = false,
    val errorMessage: String? = null
)

class VerificationViewModel(
    private val repository: KindredRepository,
    private val analyzer: FaceVerificationAnalyzer,
    private val currentUserId: String
) : ViewModel() {

    private val _wizard = MutableStateFlow(VerificationWizardState())
    val wizard: StateFlow<VerificationWizardState> = _wizard.asStateFlow()

    val myProfile: StateFlow<UserProfile?> = repository.observeMyProfile(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val verificationHistory: StateFlow<UiState<List<VerificationSubmission>>> =
        repository.observeVerifications(currentUserId)
            .map<List<VerificationSubmission>, UiState<List<VerificationSubmission>>> { UiState.Success(it) }
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                emit(UiState.Error(fsErr?.message ?: error.message ?: "Failed to load verification history"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    fun setProfilePhoto(bitmap: Bitmap) {
        viewModelScope.launch {
            _wizard.update { it.copy(isProcessing = true, errorMessage = null) }
            val feedback = analyzer.analyzeBitmap(bitmap)
            _wizard.update {
                it.copy(
                    profileBitmap = bitmap,
                    profilePhotoVector = feedback.landmarkVector,
                    profilePhotoHasFace = feedback.faceDetected,
                    isProcessing = false,
                    errorMessage = if (!feedback.faceDetected) {
                        "No clear face detected in that photo. Please pick a front-facing portrait."
                    } else null
                )
            }
        }
    }

    fun startLivenessCameraStep() {
        val current = _wizard.value
        val existingUri = myProfile.value?.photoDataUri.orEmpty()
        if (current.profileBitmap == null && existingUri.isNotBlank()) {
            val decoded = ImageCodec.dataUriToBitmap(existingUri)
            if (decoded != null) {
                viewModelScope.launch {
                    val feedback = analyzer.analyzeBitmap(decoded)
                    _wizard.update {
                        it.copy(
                            profileBitmap = decoded,
                            profilePhotoVector = feedback.landmarkVector,
                            profilePhotoHasFace = feedback.faceDetected,
                            stage = WizardStage.STEP_2_LIVE_SELFIE_LIVENESS,
                            currentLivenessStep = LivenessStep.CENTER_FACE,
                            completedChallenges = emptyList(),
                            errorMessage = null
                        )
                    }
                }
                return
            }
        }
        _wizard.update {
            it.copy(
                stage = WizardStage.STEP_2_LIVE_SELFIE_LIVENESS,
                currentLivenessStep = LivenessStep.CENTER_FACE,
                completedChallenges = emptyList(),
                errorMessage = null
            )
        }
    }

    private var frameBusy = false

    fun onLiveCameraFrame(bitmap: Bitmap) {
        val state = _wizard.value
        if (state.stage != WizardStage.STEP_2_LIVE_SELFIE_LIVENESS || state.isProcessing || frameBusy) return
        frameBusy = true
        viewModelScope.launch {
            try {
                val feedback = analyzer.analyzeBitmap(bitmap)
                _wizard.update { it.copy(liveFeedback = feedback) }

                if (!feedback.faceDetected) {
                    frameBusy = false
                    return@launch
                }

                when (state.currentLivenessStep) {
                    LivenessStep.CENTER_FACE -> {
                        if (feedback.centered && feedback.leftEyeOpenProb > 0.35f && feedback.rightEyeOpenProb > 0.35f) {
                            _wizard.update {
                                it.copy(
                                    currentLivenessStep = LivenessStep.TURN_LEFT,
                                    completedChallenges = (it.completedChallenges + "CENTER").distinct()
                                )
                            }
                        }
                    }
                    LivenessStep.TURN_LEFT -> {
                        if (feedback.headYawDeg > 8f || feedback.headYawDeg < -8f) {
                            _wizard.update {
                                it.copy(
                                    currentLivenessStep = LivenessStep.SMILE_CAPTURE,
                                    completedChallenges = (it.completedChallenges + "POSE_SHIFT").distinct()
                                )
                            }
                        }
                    }
                    LivenessStep.SMILE_CAPTURE -> {
                        if (feedback.smileProbability >= 0.45f) {
                            finalizeSelfieCapture(bitmap, feedback)
                        }
                    }
                }
            } finally {
                frameBusy = false
            }
        }
    }

    fun captureSelfieManually(bitmap: Bitmap) {
        viewModelScope.launch {
            val feedback = analyzer.analyzeBitmap(bitmap)
            if (!feedback.faceDetected) {
                _wizard.update {
                    it.copy(errorMessage = "Face not clearly visible. Look directly at the camera in good light.")
                }
                return@launch
            }
            finalizeSelfieCapture(bitmap, feedback)
        }
    }

    private suspend fun finalizeSelfieCapture(selfieBitmap: Bitmap, selfieFeedback: LiveFaceFeedback) {
        val profileBitmap = _wizard.value.profileBitmap ?: selfieBitmap
        val profileVec = _wizard.value.profilePhotoVector
        val similarity = analyzer.compareGeometry(profileVec, selfieFeedback.landmarkVector)
        val steps = (_wizard.value.completedChallenges + "SMILE_CAPTURE").distinct()

        _wizard.update {
            it.copy(
                stage = WizardStage.STEP_3_COMPARING_AND_ATTESTING,
                selfieBitmap = selfieBitmap,
                similarityScore = similarity,
                completedChallenges = steps,
                isProcessing = true,
                errorMessage = null
            )
        }

        val selfieBytes = ImageCodec.bitmapToCompressedJpeg(selfieBitmap, 65_000)
        val profileBytes = ImageCodec.bitmapToCompressedJpeg(profileBitmap, 65_000)
        val profileDataUri = ImageCodec.bitmapToDataUri(profileBitmap, 75_000)

        repository.submitSelfieVerification(
            similarityScore = similarity,
            selfieBytes = selfieBytes,
            profilePhotoBytes = profileBytes,
            profilePhotoDataUri = profileDataUri,
            challengeSteps = steps
        ).onSuccess { verifId ->
            _wizard.update {
                it.copy(
                    stage = WizardStage.STEP_4_VERIFIED_RESULT,
                    verificationId = verifId,
                    isProcessing = false
                )
            }
        }.onFailure { err ->
            _wizard.update {
                it.copy(
                    stage = WizardStage.STEP_2_LIVE_SELFIE_LIVENESS,
                    isProcessing = false,
                    errorMessage = err.localizedMessage ?: "Verification submission failed"
                )
            }
        }
    }

    fun resetWizard() {
        _wizard.value = VerificationWizardState()
    }

    override fun onCleared() {
        super.onCleared()
        analyzer.close()
    }
}
