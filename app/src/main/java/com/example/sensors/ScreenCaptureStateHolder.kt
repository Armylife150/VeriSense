package com.example.sensors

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
    val framesAnalyzed: Int = 0,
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

    private val _completedPayload = MutableStateFlow<VideoScanPayload?>(null)
    val completedPayload: StateFlow<VideoScanPayload?> = _completedPayload.asStateFlow()

    fun updateState(transform: (ScreenCaptureLiveState) -> ScreenCaptureLiveState) {
        _liveState.update(transform)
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
        _liveState.value = ScreenCaptureLiveState(errorMessage = errorMessage)
    }
}
