package com.example.sensors

import android.graphics.Bitmap
import com.example.model.ActiveIdentifiedSubject
import com.example.model.VideoScanPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ScreenCaptureLiveState(
    val isActive: Boolean = false,
    val elapsedSec: Int = 0,
    val targetDurationSec: Int = 60,
    val faceDetected: Boolean = false,
    val faceCountOnScreen: Int = 0,
    val trackedSubjectLabel: String = "Scanning screen for subject…",
    val trackedTargetsSummary: String = "Awaiting face, eye & lip lock",
    val identifiedSubject: ActiveIdentifiedSubject? = null,
    val framesAnalyzed: Int = 0,
    val previewFrameSeq: Long = 0L,
    val liveObservations: List<String> = emptyList(),
    val probableOutcomeLabel: String = "Watching Screen…",
    val probableTruthPercent: Int = 50,
    val probableLiePercent: Int = 50,
    val audioSourceLabel: String = "App Audio",
    val floatingHudVisible: Boolean = false,
    val errorMessage: String? = null
)

object ScreenCaptureStateHolder {
    private val _liveState = MutableStateFlow(ScreenCaptureLiveState())
    val liveState: StateFlow<ScreenCaptureLiveState> = _liveState.asStateFlow()

    private val _identifiedSubject = MutableStateFlow<ActiveIdentifiedSubject?>(null)
    val identifiedSubject: StateFlow<ActiveIdentifiedSubject?> = _identifiedSubject.asStateFlow()

    private val _liveTrackingPreview = MutableStateFlow<Bitmap?>(null)
    val liveTrackingPreview: StateFlow<Bitmap?> = _liveTrackingPreview.asStateFlow()

    private val _completedPayload = MutableStateFlow<VideoScanPayload?>(null)
    val completedPayload: StateFlow<VideoScanPayload?> = _completedPayload.asStateFlow()

    fun setIdentifiedSubject(subject: ActiveIdentifiedSubject?) {
        _identifiedSubject.value = subject
        _liveState.update { it.copy(identifiedSubject = subject) }
    }

    fun updateState(transform: (ScreenCaptureLiveState) -> ScreenCaptureLiveState) {
        _liveState.update { current ->
            transform(current).copy(identifiedSubject = _identifiedSubject.value)
        }
    }

    fun updateTrackingPreview(preview: Bitmap?) {
        _liveTrackingPreview.value = preview
    }

    fun publishCompletedPayload(payload: VideoScanPayload) {
        _completedPayload.value = payload
    }

    fun consumeCompletedPayload(): VideoScanPayload? {
        val current = _completedPayload.value
        if (current != null) {
            _completedPayload.value = null
        }
        return current
    }

    fun clearError() {
        _liveState.update { it.copy(errorMessage = null) }
    }

    fun reset(errorMessage: String? = null) {
        _liveTrackingPreview.value = null
        _liveState.value = ScreenCaptureLiveState(
            identifiedSubject = _identifiedSubject.value,
            errorMessage = errorMessage
        )
    }
}
