package com.example.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.R
import com.example.model.EyeTelemetry
import com.example.model.FacialMicroTelemetry
import com.example.model.ScanPhase
import com.example.model.VideoFrameTelemetry
import com.example.model.VideoImportMetadata
import com.example.model.VideoScanPayload
import com.example.model.VoiceBreathTelemetry
import com.example.ui.components.formatDurationClock
import com.example.ui.theme.ActiveVeriSenseTheme
import com.example.viewmodel.MAX_SCAN_DURATION_SEC
import com.example.viewmodel.MIN_SCAN_DURATION_SEC
import com.example.viewmodel.buildLiveAiObservations
import com.example.viewmodel.computeProbableOutcome
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "ScreenCaptureService"
private const val CHANNEL_ID = "verisense_screen_watch"
private const val NOTIFICATION_ID = 4401
private const val AUDIO_SAMPLE_RATE = 16_000
private const val MAX_AUDIO_PCM_BYTES = 16_000 * 2 * 300 // up to 5 min @ 16kHz mono PCM16 (~9.6 MB)
private const val FRAME_ANALYSIS_INTERVAL_MS = 750L
private const val MAX_SCREEN_KEYFRAMES = 12
private const val MAX_SCREEN_EYE_CROPS = 2
private const val MAX_SCREEN_MOUTH_CROPS = 6

class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_SCREEN_WATCH"
        const val ACTION_STOP_AND_ANALYZE = "com.example.action.STOP_AND_ANALYZE_SCREEN"
        const val ACTION_CANCEL = "com.example.action.CANCEL_SCREEN_WATCH"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_DURATION_SEC = "extra_duration_sec"
        const val EXTRA_QUESTION_CONTEXT = "extra_question_context"
        const val EXTRA_ENABLE_FLOATING_HUD = "extra_enable_floating_hud"

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            durationSec: Int,
            questionContext: String,
            enableFloatingHud: Boolean
        ): Intent {
            return Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
                putExtra(EXTRA_DURATION_SEC, durationSec.coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC))
                putExtra(EXTRA_QUESTION_CONTEXT, questionContext.take(300))
                putExtra(EXTRA_ENABLE_FLOATING_HUD, enableFloatingHud)
            }
        }

        fun createStopAndAnalyzeIntent(context: Context): Intent {
            return Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP_AND_ANALYZE
            }
        }

        fun createCancelIntent(context: Context): Intent {
            return Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_CANCEL
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val videoAnalyzer = VideoFileAnalyzer()
    private val faceRecognitionEngine = FacialRecognitionEngine()
    private val isStopping = AtomicBoolean(false)
    private val isProcessingFrame = AtomicBoolean(false)
    private var enrolledFaceProfiles: List<com.example.model.EnrolledFaceProfile> = emptyList()
    private var liveFaceAutoMatchEnabled: Boolean = true
    private var lastScreenFaceMatchMs: Long = 0L

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null
    private var faceDetector: FaceDetector? = null

    private var timerJob: Job? = null
    private var audioJob: Job? = null
    private var audioRecord: AudioRecord? = null

    // Optional floating HUD overlay views (only attached if SYSTEM_ALERT_WINDOW is granted)
    private var windowManager: WindowManager? = null
    private var floatingRoot: View? = null
    private var hudHeaderText: TextView? = null
    private var hudPreviewImage: ImageView? = null
    private var hudWhoText: TextView? = null
    private var hudTrackingText: TextView? = null
    private var hudSeeingText: TextView? = null
    private var hudOutcomeText: TextView? = null
    private var hudTogglePreviewBtn: TextView? = null
    private var hudCardDrawable: GradientDrawable? = null
    private var isFloatingPreviewExpanded: Boolean = true
    private var previewSeqCounter: Long = 0L

    // Session configuration and accumulators
    private var sessionStartMs: Long = 0L
    private var targetDurationSec: Int = 60
    private var questionContext: String = ""
    private var lastFrameAnalyzedMs: Long = 0L
    private var captureWidth: Int = 720
    private var captureHeight: Int = 1280

    private val lock = Any()
    private var totalSampledFrames = 0
    private var facesDetectedFrames = 0
    private var blinkClosureFrames = 0
    private var nonDuchenneSmileFrames = 0
    private var peakBrow = 0f
    private var peakLip = 0f
    private var peakAsymmetry = 0f
    private var maxYaw = 0f
    private var smoothedStress = -1f
    private var prevHeadCenterX = Float.NaN
    private var prevHeadCenterY = Float.NaN
    private var prevLipAperture = Float.NaN

    private val pupilRatios = mutableListOf<Float>()
    private val headMicroTremors = mutableListOf<Float>()
    private val lipArticulationDeltas = mutableListOf<Float>()
    private val gazeZones = linkedSetOf<String>()
    private val visemeStates = linkedSetOf<String>()
    private val observedCues = linkedSetOf<String>()
    private val frameTimeline = mutableListOf<VideoFrameTelemetry>()
    private val sampledKeyframes = mutableListOf<Bitmap>()
    private val binocularEyeCrops = mutableListOf<Bitmap>()
    private val mouthCrops = mutableListOf<Bitmap>()
    private val pcmOutput = ByteArrayOutputStream()
    @Volatile private var latestVoiceTelemetry = VoiceBreathTelemetry()
    @Volatile private var audioSourceLabel = "Screen Audio"

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system or user")
            if (!isStopping.get()) {
                finishSession(publishForAnalysis = totalSampledFrames > 0)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startScreenWatch(intent)
            ACTION_STOP_AND_ANALYZE -> finishSession(publishForAnalysis = true)
            ACTION_CANCEL -> finishSession(publishForAnalysis = false)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startScreenWatch(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            ScreenCaptureStateHolder.reset("Screen capture permission was not granted.")
            stopSelf()
            return
        }

        targetDurationSec = intent.getIntExtra(EXTRA_DURATION_SEC, 60)
            .coerceIn(MIN_SCAN_DURATION_SEC, MAX_SCAN_DURATION_SEC)
        questionContext = intent.getStringExtra(EXTRA_QUESTION_CONTEXT).orEmpty().take(300)
        val enableFloatingHud = intent.getBooleanExtra(EXTRA_ENABLE_FLOATING_HUD, true)

        isStopping.set(false)
        resetAccumulators()
        sessionStartMs = System.currentTimeMillis()

        // Android 14+ requirement: call startForeground with FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        // BEFORE calling MediaProjectionManager.getMediaProjection().
        val initialNotif = buildLiveNotification(
            elapsedSec = 0,
            targetSec = targetDurationSec,
            seeing = listOf("Watching screen for speaker…"),
            outcomeLabel = "Watching Screen…",
            truthPct = 50,
            liePct = 50
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    initialNotif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, initialNotif)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter foreground service for MediaProjection", e)
            ScreenCaptureStateHolder.reset("Could not start live screen watch service.")
            stopSelf()
            return
        }

        try {
            val mgr = getSystemService(MediaProjectionManager::class.java)
            val projection = mgr?.getMediaProjection(resultCode, resultData)
            if (projection == null) {
                ScreenCaptureStateHolder.reset("Screen capture session could not be created.")
                stopSelf()
                return
            }
            mediaProjection = projection
            projection.registerCallback(projectionCallback, mainHandler)

            val metrics = resources.displayMetrics
            val rawW = metrics.widthPixels.coerceAtLeast(360)
            val rawH = metrics.heightPixels.coerceAtLeast(640)
            val scale = min(1f, 720f / max(rawW, rawH).toFloat())
            captureWidth = ((rawW * scale).toInt() / 2 * 2).coerceAtLeast(240)
            captureHeight = ((rawH * scale).toInt() / 2 * 2).coerceAtLeast(320)

            val prefs = AppPreferences(applicationContext)
            liveFaceAutoMatchEnabled = prefs.getLiveFaceAutoMatchEnabled()
            enrolledFaceProfiles = if (liveFaceAutoMatchEnabled) {
                prefs.getEnrolledFaceProfiles()
            } else {
                emptyList()
            }
            lastScreenFaceMatchMs = 0L

            faceDetector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .build()
            )

            val thread = HandlerThread("VeriSenseScreenFrames").apply { start() }
            imageThread = thread
            val handler = Handler(thread.looper)
            imageHandler = handler

            val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
            reader.setOnImageAvailableListener({ r -> onScreenImageAvailable(r) }, handler)
            imageReader = reader

            virtualDisplay = projection.createVirtualDisplay(
                "VeriSenseScreenWatch",
                captureWidth,
                captureHeight,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            val canDrawOverlay = Settings.canDrawOverlays(this)
            val hudShown = if (enableFloatingHud && canDrawOverlay) {
                attachFloatingHudOverlay()
            } else {
                false
            }

            ScreenCaptureStateHolder.updateState {
                ScreenCaptureLiveState(
                    isActive = true,
                    elapsedSec = 0,
                    targetDurationSec = targetDurationSec,
                    faceDetected = false,
                    framesAnalyzed = 0,
                    liveObservations = listOf("Switch to YouTube or News…"),
                    probableOutcomeLabel = "Watching Screen…",
                    probableTruthPercent = 50,
                    probableLiePercent = 50,
                    audioSourceLabel = audioSourceLabel,
                    floatingHudVisible = hudShown,
                    errorMessage = null
                )
            }

            startAudioCaptureLoop(projection)
            startSessionTimerLoop()
        } catch (e: Exception) {
            Log.e(TAG, "Failed initializing MediaProjection pipeline", e)
            ScreenCaptureStateHolder.reset(e.localizedMessage ?: "Failed to start screen capture.")
            cleanupResources()
            stopSelf()
        }
    }

    private fun startSessionTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            for (sec in 1..targetDurationSec) {
                delay(1_000L)
                if (!isActive || isStopping.get()) return@launch
                ScreenCaptureStateHolder.updateState { state ->
                    state.copy(elapsedSec = sec, audioSourceLabel = audioSourceLabel)
                }
                val live = ScreenCaptureStateHolder.liveState.value
                updateLiveNotificationAndHud(live)
            }
            if (!isStopping.get()) {
                finishSession(publishForAnalysis = true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCaptureLoop(projection: MediaProjection) {
        val hasAudioPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPerm) {
            audioSourceLabel = "Visual Only (Mic Off)"
            return
        }

        audioJob?.cancel()
        audioJob = serviceScope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(AUDIO_SAMPLE_RATE / 4)

            var record: AudioRecord? = null
            var usingPlaybackCapture = false

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .build()
                    val format = AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AUDIO_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build()
                    val candidate = AudioRecord.Builder()
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(minBuf * 2)
                        .setAudioPlaybackCaptureConfig(config)
                        .build()
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        record = candidate
                        usingPlaybackCapture = true
                        audioSourceLabel = "Internal App Audio"
                    } else {
                        candidate.release()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "AudioPlaybackCapture unavailable; falling back to device mic", e)
                }
            }

            if (record == null) {
                record = createMicFallbackAudioRecord(minBuf)
            }
            if (record == null) {
                audioSourceLabel = "Visual Only"
                return@launch
            }

            audioRecord = record
            try {
                record.startRecording()
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord start failed", e)
                try {
                    record.release()
                } catch (_: Exception) {
                }
                audioRecord = null
                return@launch
            }

            val chunk = ShortArray(1600) // 100 ms chunks @ 16kHz
            var silentChunks = 0
            var switchedToMic = false
            val recentWindow = ShortArray(AUDIO_SAMPLE_RATE) // 1 second rolling vocal analysis
            var recentPos = 0

            while (isActive && !isStopping.get()) {
                val activeRec = audioRecord ?: break
                val read = try {
                    activeRec.read(chunk, 0, chunk.size)
                } catch (_: Exception) {
                    break
                }
                if (read <= 0) continue

                var peakAbs = 0
                for (i in 0 until read) {
                    val a = abs(chunk[i].toInt())
                    if (a > peakAbs) peakAbs = a
                }

                // If DRM/app blocks internal playback capture (all zeros for >3s), fall back to mic
                if (usingPlaybackCapture && !switchedToMic) {
                    if (peakAbs < 20) {
                        silentChunks++
                        if (silentChunks >= 35) {
                            switchedToMic = true
                            usingPlaybackCapture = false
                            try {
                                activeRec.stop()
                                activeRec.release()
                            } catch (_: Exception) {
                            }
                            val fallback = createMicFallbackAudioRecord(minBuf)
                            if (fallback != null) {
                                audioRecord = fallback
                                try {
                                    fallback.startRecording()
                                } catch (_: Exception) {
                                    break
                                }
                            } else {
                                break
                            }
                            continue
                        }
                    } else {
                        silentChunks = 0
                    }
                }

                synchronized(pcmOutput) {
                    if (pcmOutput.size() + read * 2 <= MAX_AUDIO_PCM_BYTES) {
                        val bytes = ByteArray(read * 2)
                        for (i in 0 until read) {
                            val s = chunk[i].toInt()
                            bytes[i * 2] = (s and 0xFF).toByte()
                            bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                        }
                        pcmOutput.write(bytes)
                    }
                }

                for (i in 0 until read) {
                    recentWindow[recentPos++] = chunk[i]
                    if (recentPos >= recentWindow.size) {
                        val metrics = videoAnalyzer.analyzePcmVoiceMetrics(recentWindow, AUDIO_SAMPLE_RATE)
                        latestVoiceTelemetry = VoiceBreathTelemetry(
                            isVoiceDetected = metrics.avgPitchHz > 0f,
                            pitchHz = metrics.avgPitchHz,
                            pitchDeltaPercent = metrics.peakPitchDeltaPercent,
                            vocalJitterPercent = metrics.avgVocalJitterPercent,
                            spectralTension = metrics.peakSpectralTension
                        )
                        recentPos = 0
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createMicFallbackAudioRecord(minBuf: Int): AudioRecord? {
        return try {
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                audioSourceLabel = "Speaker Mic Audio"
                rec
            } else {
                rec.release()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Mic fallback unavailable", e)
            null
        }
    }

    private fun onScreenImageAvailable(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        val now = System.currentTimeMillis()
        if (isStopping.get() ||
            now - lastFrameAnalyzedMs < FRAME_ANALYSIS_INTERVAL_MS ||
            !isProcessingFrame.compareAndSet(false, true)
        ) {
            image.close()
            return
        }
        lastFrameAnalyzedMs = now

        val bitmap = try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val paddedWidth = image.width + (rowPadding / pixelStride)
            val rawBmp = createBitmap(paddedWidth, image.height)
            rawBmp.copyPixelsFromBuffer(buffer)
            if (paddedWidth != image.width) {
                val cropped = Bitmap.createBitmap(rawBmp, 0, 0, image.width, image.height)
                rawBmp.recycle()
                cropped
            } else {
                rawBmp
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed extracting screen frame bitmap", e)
            null
        } finally {
            image.close()
        }

        if (bitmap == null) {
            isProcessingFrame.set(false)
            return
        }

        val detector = faceDetector
        if (detector == null) {
            bitmap.recycle()
            isProcessingFrame.set(false)
            return
        }

        val elapsedMs = (now - sessionStartMs).coerceAtLeast(0L)
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { faces ->
                processDetectedScreenFace(bitmap, faces, elapsedMs)
            }
            .addOnFailureListener {
                bitmap.recycle()
            }
            .addOnCompleteListener {
                isProcessingFrame.set(false)
            }
    }

    private fun processDetectedScreenFace(
        frameBitmap: Bitmap,
        faces: List<Face>,
        elapsedMs: Long
    ) {
        val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
        val scaledForKey = videoAnalyzer.scaleBitmapMaxSide(frameBitmap, 640)
        val tsLabel = videoAnalyzer.formatVideoTimestamp(elapsedMs)
        val voice = latestVoiceTelemetry

        var liveEye = EyeTelemetry(faceDetected = false)
        var liveFacial = FacialMicroTelemetry()
        var currentObservations = listOf("Watching screen for speaker…")
        var probableOutcome = computeProbableOutcome(0, faceDetected = false, scanPhase = ScanPhase.SCANNING)
        var trackedLeftEyeRect: Rect? = null
        var trackedRightEyeRect: Rect? = null
        var trackedMouthRect: Rect? = null
        var trackedGazeZone = "Center"
        var trackedViseme = "REST"
        var trackedPupilDelta = 0f
        var trackedBrow = 0f
        var trackedLipComp = 0f
        var storedScaledForKey = false
        var evictedKeyframe: Bitmap? = null

        synchronized(lock) {
            totalSampledFrames++
            if (primaryFace != null) {
                facesDetectedFrames++
                val leftEyeRect = videoAnalyzer.contourBounds(
                    primaryFace.getContour(FaceContour.LEFT_EYE)?.points.orEmpty()
                )
                val rightEyeRect = videoAnalyzer.contourBounds(
                    primaryFace.getContour(FaceContour.RIGHT_EYE)?.points.orEmpty()
                )
                trackedLeftEyeRect = leftEyeRect
                trackedRightEyeRect = rightEyeRect
                val leftPupil = leftEyeRect?.let { videoAnalyzer.estimatePupilFromBitmap(frameBitmap, it) }
                val rightPupil = rightEyeRect?.let { videoAnalyzer.estimatePupilFromBitmap(frameBitmap, it) }
                val avgPupilRatio = listOfNotNull(leftPupil?.dilationRatio, rightPupil?.dilationRatio)
                    .takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.34f
                pupilRatios.add(avgPupilRatio)

                val baselinePupil = videoAnalyzer.computeMedian(pupilRatios) ?: 0.34f
                val pupilDeltaPct = if (baselinePupil > 0.01f) {
                    ((avgPupilRatio - baselinePupil) / baselinePupil * 100f).coerceIn(-40f, 40f)
                } else {
                    0f
                }
                trackedPupilDelta = pupilDeltaPct

                val gazeX = listOfNotNull(leftPupil?.offsetX, rightPupil?.offsetX)
                    .takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
                val gazeY = listOfNotNull(leftPupil?.offsetY, rightPupil?.offsetY)
                    .takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
                val yaw = primaryFace.headEulerAngleY
                val absYaw = abs(yaw)
                if (absYaw > maxYaw) maxYaw = absYaw

                val gazeZone = videoAnalyzer.classifyVideoGazeZone(gazeX, gazeY, yaw)
                trackedGazeZone = gazeZone
                gazeZones.add(gazeZone)

                val brow = videoAnalyzer.computeBrowTension(primaryFace, leftEyeRect, rightEyeRect)
                val lipInfo = videoAnalyzer.computeVideoLipInfo(primaryFace)
                trackedBrow = brow
                trackedLipComp = lipInfo.compression
                trackedMouthRect = lipInfo.bounds
                trackedViseme = lipInfo.viseme
                if (brow > peakBrow) peakBrow = brow
                if (lipInfo.compression > peakLip) peakLip = lipInfo.compression
                if (lipInfo.asymmetry > peakAsymmetry) peakAsymmetry = lipInfo.asymmetry
                visemeStates.add(lipInfo.viseme)

                val leftOpen = primaryFace.leftEyeOpenProbability ?: 1f
                val rightOpen = primaryFace.rightEyeOpenProbability ?: 1f
                val eyeOpenAvg = (leftOpen + rightOpen) / 2f
                if (eyeOpenAvg < 0.35f) blinkClosureFrames++

                val smileProb = primaryFace.smilingProbability ?: 0f
                if (smileProb >= 0.55f && eyeOpenAvg >= 0.78f && brow >= 0.36f) {
                    nonDuchenneSmileFrames++
                    observedCues.add("Non-Duchenne Masking Smile")
                }

                val faceW = primaryFace.boundingBox.width().toFloat().coerceAtLeast(1f)
                val cx = primaryFace.boundingBox.exactCenterX()
                val cy = primaryFace.boundingBox.exactCenterY()
                var headTremor = 0f
                if (!prevHeadCenterX.isNaN() && !prevHeadCenterY.isNaN()) {
                    val shift = kotlin.math.hypot((cx - prevHeadCenterX).toDouble(), (cy - prevHeadCenterY).toDouble()).toFloat()
                    headTremor = (shift / faceW * 2.5f).coerceIn(0f, 1f)
                    headMicroTremors.add(headTremor)
                }
                prevHeadCenterX = cx
                prevHeadCenterY = cy

                if (!prevLipAperture.isNaN()) {
                    lipArticulationDeltas.add(abs(lipInfo.aperture - prevLipAperture))
                }
                prevLipAperture = lipInfo.aperture

                if (brow >= 0.48f) observedCues.add("Brow Furrow (AU4)")
                if (lipInfo.compression >= 0.48f) observedCues.add("Lip Press (AU24)")
                if (lipInfo.asymmetry >= 0.22f) observedCues.add("Asymmetric Mouth (AU14)")
                if (abs(pupilDeltaPct) >= 8f) observedCues.add("Pupil Dilation Shift")
                if (gazeZone != "Center") observedCues.add("Gaze $gazeZone")

                frameTimeline.add(
                    VideoFrameTelemetry(
                        timestampLabel = tsLabel,
                        pupilDeltaPercent = pupilDeltaPct,
                        gazeZone = gazeZone,
                        headYawDeg = yaw,
                        browTension = brow,
                        lipCompression = lipInfo.compression,
                        mouthAsymmetry = lipInfo.asymmetry,
                        viseme = lipInfo.viseme,
                        smileProbability = smileProb,
                        eyeOpenAvg = eyeOpenAvg
                    )
                )

                // Keep up to 12 evenly distributed keyframes without leaking replaced/unused bitmaps
                if (!isStopping.get()) {
                    if (sampledKeyframes.size < MAX_SCREEN_KEYFRAMES) {
                        sampledKeyframes.add(scaledForKey)
                        storedScaledForKey = true
                    } else if (totalSampledFrames % 3 == 0) {
                        val dropIdx = 1 + (totalSampledFrames % (MAX_SCREEN_KEYFRAMES - 2))
                        evictedKeyframe = sampledKeyframes[dropIdx]
                        sampledKeyframes[dropIdx] = scaledForKey
                        storedScaledForKey = true
                    }
                }

                // Collect up to 2 binocular eye crops
                if (!isStopping.get() && binocularEyeCrops.size < MAX_SCREEN_EYE_CROPS && leftEyeRect != null && rightEyeRect != null) {
                    val combined = Rect(
                        min(leftEyeRect.left, rightEyeRect.left),
                        min(leftEyeRect.top, rightEyeRect.top),
                        max(leftEyeRect.right, rightEyeRect.right),
                        max(leftEyeRect.bottom, rightEyeRect.bottom)
                    )
                    videoAnalyzer.cropPaddedBitmap(frameBitmap, combined, 0.35f)?.let {
                        binocularEyeCrops.add(it)
                    }
                }

                // Collect up to 6 macro mouth crops
                if (!isStopping.get() && mouthCrops.size < MAX_SCREEN_MOUTH_CROPS && lipInfo.bounds != null) {
                    videoAnalyzer.cropPaddedBitmap(frameBitmap, lipInfo.bounds, 0.42f)?.let {
                        mouthCrops.add(it)
                    }
                }

                liveEye = EyeTelemetry(
                    faceDetected = true,
                    pupilDilationRatio = avgPupilRatio,
                    pupilBaselineDeltaPercent = pupilDeltaPct,
                    gazeZone = gazeZone,
                    gazeOffsetX = gazeX,
                    gazeOffsetY = gazeY,
                    saccadeVelocity = if (gazeZone != "Center") 2.6f else 0.6f
                )
                liveFacial = FacialMicroTelemetry(
                    browTension = brow,
                    lipCompression = lipInfo.compression,
                    lipAperture = lipInfo.aperture,
                    mouthAsymmetry = lipInfo.asymmetry,
                    visemeState = lipInfo.viseme,
                    headMicroTremor = headTremor
                )

                val rawStress = computeScreenStressIndex(pupilDeltaPct, gazeZone, brow, lipInfo.compression, lipInfo.asymmetry, voice)
                smoothedStress = if (smoothedStress < 0f) {
                    rawStress.toFloat()
                } else {
                    smoothedStress * 0.78f + rawStress * 0.22f
                }
                currentObservations = buildLiveAiObservations(liveEye, liveFacial, voice)
                probableOutcome = computeProbableOutcome(
                    stressIndex = smoothedStress.toInt().coerceIn(0, 100),
                    faceDetected = true,
                    scanPhase = ScanPhase.SCANNING
                )
            } else {
                // Keep a fallback screen keyframe if none captured yet
                if (!isStopping.get() && sampledKeyframes.isEmpty()) {
                    sampledKeyframes.add(scaledForKey)
                    storedScaledForKey = true
                }
            }
        }

        // Render live annotated AI Vision preview showing WHO & WHAT is being tracked on screen
        val palette = ActiveVeriSenseTheme.palette
        val trackingAccent = when {
            !liveEye.faceDetected -> palette.primaryArgb
            probableOutcome.liePercent >= 66 -> palette.crimsonArgb
            probableOutcome.liePercent >= 50 -> palette.secondaryArgb
            probableOutcome.liePercent >= 34 -> palette.amberArgb
            else -> palette.emeraldArgb
        }
        // Run throttled on-device facial recognition on live screen speakers (YouTube/News)
        if (primaryFace != null && liveFaceAutoMatchEnabled && enrolledFaceProfiles.isNotEmpty()) {
            val nowMatchMs = System.currentTimeMillis()
            if (nowMatchMs - lastScreenFaceMatchMs >= 1_500L) {
                lastScreenFaceMatchMs = nowMatchMs
                val screenEmbedding = faceRecognitionEngine.extractFaceprintFromDetectedFace(
                    face = primaryFace,
                    bitmap = frameBitmap
                )
                if (screenEmbedding != null) {
                    val topMatch = FacialRecognitionEngine.searchDatabase(
                        queryEmbedding = screenEmbedding,
                        database = enrolledFaceProfiles,
                        minThreshold = FACE_LIVE_AUTO_LOCK_THRESHOLD,
                        maxResults = 1
                    ).firstOrNull()
                    if (topMatch != null) {
                        ScreenCaptureStateHolder.setIdentifiedSubject(
                            topMatch.profile.toActiveIdentifiedSubject(topMatch.matchPercent)
                        )
                    }
                }
            }
        }

        val identifiedName = ScreenCaptureStateHolder.identifiedSubject.value?.fullName?.trim().orEmpty()
        val annotatedPreview = renderAnnotatedTrackingPreview(
            frameBitmap = frameBitmap,
            allFaceBoxes = faces.map { it.boundingBox },
            primaryFaceBox = primaryFace?.boundingBox,
            leftEyeRect = trackedLeftEyeRect,
            rightEyeRect = trackedRightEyeRect,
            mouthRect = trackedMouthRect,
            gazeZone = trackedGazeZone,
            viseme = trackedViseme,
            outcomeLabel = if (liveEye.faceDetected) {
                "${probableOutcome.label} (T ${probableOutcome.truthPercent}% / L ${probableOutcome.liePercent}%)"
            } else {
                "Scanning screen…"
            },
            accentColor = trackingAccent,
            secondaryColor = palette.secondaryArgb,
            identifiedSubjectName = identifiedName
        )

        evictedKeyframe?.let { old ->
            if (old !== scaledForKey && old !== frameBitmap && !old.isRecycled) {
                old.recycle()
            }
        }
        if (!storedScaledForKey && scaledForKey !== frameBitmap && !scaledForKey.isRecycled) {
            scaledForKey.recycle()
        }
        if (!(storedScaledForKey && scaledForKey === frameBitmap) && !frameBitmap.isRecycled) {
            frameBitmap.recycle()
        }

        val subjectLabel = when {
            primaryFace == null && identifiedName.isNotBlank() -> "ID LOCK: $identifiedName • Scanning video…"
            primaryFace == null -> "No face locked — play YouTube or News"
            identifiedName.isNotBlank() && faces.size == 1 -> "ID LOCK: $identifiedName (1 face locked)"
            identifiedName.isNotBlank() -> "ID LOCK: $identifiedName (${faces.size} faces visible)"
            faces.size == 1 -> "Speaker #1 Locked (1 face on screen)"
            else -> "Primary Speaker Locked (${faces.size} faces visible)"
        }
        val targetsSummary = if (primaryFace != null) {
            buildList {
                add(String.format(Locale.US, "Pupils %+.0f%%", trackedPupilDelta))
                add("Gaze $trackedGazeZone")
                if (trackedMouthRect != null) add("Lips $trackedViseme")
                if (trackedBrow >= 0.45f) add("Brow AU4")
                if (trackedLipComp >= 0.45f) add("Lip Press AU24")
                if (voice.isVoiceDetected) add(String.format(Locale.US, "Voice %.0fHz", voice.pitchHz))
            }.joinToString(" • ")
        } else {
            "Scanning video frame for face, pupils & lips ($audioSourceLabel)"
        }

        val elapsedSec = ((System.currentTimeMillis() - sessionStartMs) / 1000L).toInt()
            .coerceIn(0, targetDurationSec)
        previewSeqCounter++
        ScreenCaptureStateHolder.updateTrackingPreview(annotatedPreview)
        ScreenCaptureStateHolder.updateState { prev ->
            prev.copy(
                isActive = true,
                elapsedSec = elapsedSec,
                faceDetected = liveEye.faceDetected,
                faceCountOnScreen = faces.size,
                trackedSubjectLabel = subjectLabel,
                trackedTargetsSummary = targetsSummary,
                framesAnalyzed = totalSampledFrames,
                previewFrameSeq = previewSeqCounter,
                liveObservations = currentObservations,
                probableOutcomeLabel = if (liveEye.faceDetected) probableOutcome.label else prev.probableOutcomeLabel,
                probableTruthPercent = if (liveEye.faceDetected) probableOutcome.truthPercent else prev.probableTruthPercent,
                probableLiePercent = if (liveEye.faceDetected) probableOutcome.liePercent else prev.probableLiePercent,
                audioSourceLabel = audioSourceLabel
            )
        }
        updateLiveNotificationAndHud(ScreenCaptureStateHolder.liveState.value, annotatedPreview)
    }

    private fun computeScreenStressIndex(
        pupilDeltaPct: Float,
        gazeZone: String,
        brow: Float,
        lipComp: Float,
        asymmetry: Float,
        voice: VoiceBreathTelemetry
    ): Int {
        val pupilScore = (abs(pupilDeltaPct) / 18f).coerceIn(0f, 1f) * 28f
        val gazeScore = if (gazeZone != "Center") 16f else 3f
        val microScore = ((brow * 0.45f + lipComp * 0.40f + asymmetry * 0.6f).coerceIn(0f, 1f)) * 30f
        val voiceScore = (
            (abs(voice.pitchDeltaPercent) / 22f).coerceIn(0f, 1f) * 0.5f +
                (voice.vocalJitterPercent / 12f).coerceIn(0f, 1f) * 0.3f +
                voice.spectralTension * 0.2f
            ) * 26f
        return (pupilScore + gazeScore + microScore + voiceScore).toInt().coerceIn(0, 100)
    }

    private fun finishSession(publishForAnalysis: Boolean) {
        if (!isStopping.compareAndSet(false, true)) return
        timerJob?.cancel()
        audioJob?.cancel()

        val payload = if (publishForAnalysis) buildCompletedPayload() else null
        cleanupResources()

        if (payload != null) {
            ScreenCaptureStateHolder.publishCompletedPayload(payload)
            ScreenCaptureStateHolder.reset()
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            try {
                startActivity(launchIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to foreground MainActivity automatically", e)
            }
        } else {
            ScreenCaptureStateHolder.reset()
        }

        stopSelf()
    }

    private fun buildCompletedPayload(): VideoScanPayload? {
        val elapsedMs = (System.currentTimeMillis() - sessionStartMs).coerceAtLeast(1_000L)
        val pcmBytes = synchronized(pcmOutput) { pcmOutput.toByteArray() }
        val pcmShorts = if (pcmBytes.size >= 2) {
            ShortArray(pcmBytes.size / 2) { idx ->
                val lo = pcmBytes[idx * 2].toInt() and 0xFF
                val hi = pcmBytes[idx * 2 + 1].toInt()
                ((hi shl 8) or lo).toShort()
            }
        } else {
            ShortArray(0)
        }
        val voiceMetrics = if (pcmShorts.size >= 1024) {
            videoAnalyzer.analyzePcmVoiceMetrics(pcmShorts, AUDIO_SAMPLE_RATE)
        } else {
            VideoVoiceMetrics()
        }
        val wavBytes = if (pcmShorts.size >= 1600) {
            videoAnalyzer.encodeMono16BitWav(pcmShorts, AUDIO_SAMPLE_RATE)
        } else {
            null
        }

        synchronized(lock) {
            if (sampledKeyframes.isEmpty() && wavBytes == null) return null

            val baselinePupil = videoAnalyzer.computeMedian(pupilRatios) ?: 0.34f
            val peakPupilDelta = frameTimeline.maxByOrNull { abs(it.pupilDeltaPercent) }?.pupilDeltaPercent ?: 0f
            val avgTremor = headMicroTremors.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f
            val avgArticulation = lipArticulationDeltas.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f

            val meta = VideoImportMetadata(
                uri = "content://verisense.screen.capture/live".toUri(),
                displayName = "Live Screen Watch (${formatDurationClock((elapsedMs / 1000L).toInt())})",
                mimeType = "video/mp4",
                durationMs = elapsedMs,
                sizeBytes = (wavBytes?.size ?: 0).toLong(),
                width = captureWidth,
                height = captureHeight,
                thumbnail = sampledKeyframes.firstOrNull(),
                supportsFullVideoUpload = false
            )

            return VideoScanPayload(
                metadata = meta,
                questionContext = questionContext.ifBlank {
                    "Live on-screen video playback (e.g., YouTube / News broadcast)"
                },
                inlineVideoBytes = null,
                extractedAudioWavBytes = wavBytes,
                sampledKeyframes = sampledKeyframes.toList(),
                binocularEyeCrops = binocularEyeCrops.toList(),
                mouthCrops = mouthCrops.toList(),
                facesDetectedFrames = facesDetectedFrames,
                totalSampledFrames = totalSampledFrames.coerceAtLeast(sampledKeyframes.size),
                baselinePupilRatio = baselinePupil,
                peakPupilDeltaPercent = peakPupilDelta,
                peakBrowTension = peakBrow,
                peakLipCompression = peakLip,
                peakMouthAsymmetry = peakAsymmetry,
                visemeStates = visemeStates.toList(),
                gazeZonesObserved = gazeZones.toList(),
                blinkClosureFrames = blinkClosureFrames,
                avgHeadMicroTremor = avgTremor,
                avgLipArticulationRate = avgArticulation,
                nonDuchenneSmileFrames = nonDuchenneSmileFrames,
                avgVoicePitchHz = voiceMetrics.avgPitchHz,
                peakPitchDeltaPercent = voiceMetrics.peakPitchDeltaPercent,
                avgVocalJitterPercent = voiceMetrics.avgVocalJitterPercent,
                peakSpectralTension = voiceMetrics.peakSpectralTension,
                maxHeadYawDeg = maxYaw,
                frameTimeline = frameTimeline.takeLast(12),
                observedCues = observedCues.toList()
            )
        }
    }

    private fun resetAccumulators() {
        synchronized(lock) {
            totalSampledFrames = 0
            facesDetectedFrames = 0
            blinkClosureFrames = 0
            nonDuchenneSmileFrames = 0
            peakBrow = 0f
            peakLip = 0f
            peakAsymmetry = 0f
            maxYaw = 0f
            smoothedStress = -1f
            prevHeadCenterX = Float.NaN
            prevHeadCenterY = Float.NaN
            prevLipAperture = Float.NaN
            pupilRatios.clear()
            headMicroTremors.clear()
            lipArticulationDeltas.clear()
            gazeZones.clear()
            visemeStates.clear()
            observedCues.clear()
            frameTimeline.clear()
            sampledKeyframes.clear()
            binocularEyeCrops.clear()
            mouthCrops.clear()
        }
        synchronized(pcmOutput) { pcmOutput.reset() }
        latestVoiceTelemetry = VoiceBreathTelemetry()
    }

    private fun cleanupResources() {
        removeFloatingHudOverlay()
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        try {
            imageThread?.quitSafely()
        } catch (_: Exception) {
        }
        imageThread = null
        imageHandler = null

        try {
            faceDetector?.close()
        } catch (_: Exception) {
        }
        faceDetector = null

        try {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null

        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        isStopping.set(true)
        timerJob?.cancel()
        audioJob?.cancel()
        cleanupResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Live Screen Watch",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows live AI deception cues and probable verdict while watching videos on screen."
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildLiveNotification(
        elapsedSec: Int,
        targetSec: Int,
        seeing: List<String>,
        outcomeLabel: String,
        truthPct: Int,
        liePct: Int
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val analyzePending = PendingIntent.getService(
            this,
            102,
            createStopAndAnalyzeIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancelPending = PendingIntent.getService(
            this,
            103,
            createCancelIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val seeingSummary = seeing.take(3).joinToString(" • ").ifBlank { "Scanning screen…" }
        val title = "VeriSense Watch • ${formatDurationClock(elapsedSec)} / ${formatDurationClock(targetSec)}"
        val shortBody = "$outcomeLabel (T $truthPct% / L $liePct%)"
        val bigBody = "AI Seeing: $seeingSummary\nProbable Outcome: $outcomeLabel (Truth $truthPct% / Lie $liePct%)"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(shortBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigBody))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop & Analyze", analyzePending)
            .addAction(0, "Cancel", cancelPending)
            .build()
    }

    private fun updateLiveNotificationAndHud(
        state: ScreenCaptureLiveState,
        previewBitmap: Bitmap? = ScreenCaptureStateHolder.liveTrackingPreview.value
    ) {
        if (!state.isActive || isStopping.get()) return
        val nm = getSystemService(NotificationManager::class.java)
        try {
            nm?.notify(
                NOTIFICATION_ID,
                buildLiveNotification(
                    elapsedSec = state.elapsedSec,
                    targetSec = state.targetDurationSec,
                    seeing = state.liveObservations,
                    outcomeLabel = state.probableOutcomeLabel,
                    truthPct = state.probableTruthPercent,
                    liePct = state.probableLiePercent
                )
            )
        } catch (_: Exception) {
        }

        mainHandler.post {
            if (floatingRoot == null) return@post
            val palette = ActiveVeriSenseTheme.palette
            val accentColor = when {
                !state.faceDetected -> palette.primaryArgb
                state.probableLiePercent >= 66 -> palette.crimsonArgb
                state.probableLiePercent >= 50 -> palette.secondaryArgb
                state.probableLiePercent >= 34 -> palette.amberArgb
                else -> palette.emeraldArgb
            }
            hudCardDrawable?.setColor((palette.voidBgArgb and 0x00FFFFFF) or (0xEA shl 24))
            hudCardDrawable?.setStroke(dpToPx(1.5f), accentColor)
            hudHeaderText?.setTextColor(palette.primaryArgb)
            hudWhoText?.setTextColor(palette.primaryArgb)
            hudTogglePreviewBtn?.setTextColor(palette.primaryArgb)
            hudHeaderText?.text = getString(
                R.string.hud_live_header_fmt,
                formatDurationClock(state.elapsedSec),
                formatDurationClock(state.targetDurationSec)
            )
            if (previewBitmap != null && !previewBitmap.isRecycled) {
                hudPreviewImage?.setImageBitmap(previewBitmap)
            }
            hudWhoText?.text = getString(R.string.hud_who_fmt, state.trackedSubjectLabel)
            hudTrackingText?.text = getString(R.string.hud_tracking_fmt, state.trackedTargetsSummary)
            val seeingSummary = state.liveObservations.take(2).joinToString(" • ")
                .ifBlank { getString(R.string.hud_scanning_screen) }
            hudSeeingText?.text = getString(R.string.hud_seeing_fmt, seeingSummary)
            hudOutcomeText?.setTextColor(accentColor)
            hudOutcomeText?.text = if (state.faceDetected) {
                getString(
                    R.string.hud_outcome_fmt,
                    state.probableOutcomeLabel.uppercase(),
                    state.probableTruthPercent,
                    state.probableLiePercent
                )
            } else {
                getString(R.string.hud_play_video_prompt)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachFloatingHudOverlay(): Boolean {
        return try {
            val wm = getSystemService(WindowManager::class.java) ?: return false
            windowManager = wm
            val palette = ActiveVeriSenseTheme.palette

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                dpToPx(256f),
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dpToPx(12f)
                y = dpToPx(56f)
            }

            val bgColor = (palette.voidBgArgb and 0x00FFFFFF) or (0xEA shl 24)
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(14f).toFloat()
                setColor(bgColor)
                setStroke(dpToPx(1.5f), palette.primaryArgb)
            }
            hudCardDrawable = bg

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bg
                setPadding(dpToPx(10f), dpToPx(6f), dpToPx(10f), dpToPx(8f))
            }

            // Top row: live header + toggle preview window + dismiss (both >= 48dp touch targets)
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val headerTv = TextView(this).apply {
                text = getString(R.string.hud_live_header_initial)
                setTextColor(palette.primaryArgb)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                paint.isFakeBoldText = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            hudHeaderText = headerTv

            val toggleViewBtn = TextView(this).apply {
                text = getString(R.string.hud_toggle_mini)
                contentDescription = "Toggle live AI tracking preview window"
                setTextColor(palette.primaryArgb)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                minWidth = dpToPx(48f)
                minHeight = dpToPx(48f)
                setOnClickListener {
                    isFloatingPreviewExpanded = !isFloatingPreviewExpanded
                    hudPreviewImage?.visibility = if (isFloatingPreviewExpanded) View.VISIBLE else View.GONE
                    hudWhoText?.visibility = if (isFloatingPreviewExpanded) View.VISIBLE else View.GONE
                    hudTrackingText?.visibility = if (isFloatingPreviewExpanded) View.VISIBLE else View.GONE
                    text = getString(if (isFloatingPreviewExpanded) R.string.hud_toggle_mini else R.string.hud_toggle_view)
                }
            }
            hudTogglePreviewBtn = toggleViewBtn

            val closeBtn = TextView(this).apply {
                text = "✕"
                contentDescription = "Cancel live screen watch"
                setTextColor("#CBD5E1".toColorInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                minWidth = dpToPx(48f)
                minHeight = dpToPx(48f)
                setOnClickListener { finishSession(publishForAnalysis = false) }
            }
            topRow.addView(headerTv)
            topRow.addView(toggleViewBtn)
            topRow.addView(closeBtn)

            // Live annotated AI Vision tracking preview window (WHO & WHAT AI sees)
            val previewFrameBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(8f).toFloat()
                setColor("#FF050810".toColorInt())
                setStroke(dpToPx(1f), palette.primaryArgb)
            }
            val previewIv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = previewFrameBg
                clipToOutline = true
                contentDescription = "Live preview of who and what AI is tracking"
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dpToPx(132f)
                ).apply {
                    bottomMargin = dpToPx(6f)
                }
            }
            hudPreviewImage = previewIv

            val whoTv = TextView(this).apply {
                text = getString(R.string.hud_who_initial)
                setTextColor(palette.primaryArgb)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                paint.isFakeBoldText = true
                maxLines = 1
            }
            hudWhoText = whoTv

            val trackingTv = TextView(this).apply {
                text = getString(R.string.hud_tracking_initial)
                setTextColor("#CBD5E1".toColorInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                maxLines = 2
                setPadding(0, dpToPx(2f), 0, dpToPx(2f))
            }
            hudTrackingText = trackingTv

            val seeingTv = TextView(this).apply {
                text = getString(R.string.hud_seeing_initial)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                maxLines = 2
            }
            hudSeeingText = seeingTv

            val outcomeTv = TextView(this).apply {
                text = getString(R.string.hud_play_video_prompt)
                setTextColor(palette.emeraldArgb)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                paint.isFakeBoldText = true
                setPadding(0, dpToPx(3f), 0, dpToPx(6f))
            }
            hudOutcomeText = outcomeTv

            val analyzeBtnBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(10f).toFloat()
                setColor(palette.primaryArgb)
            }
            val analyzeBtn = TextView(this).apply {
                text = getString(R.string.hud_stop_analyze_caps)
                contentDescription = "Stop watching screen and run full AI deception analysis"
                setTextColor(palette.voidBgArgb)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                background = analyzeBtnBg
                minHeight = dpToPx(48f)
                setPadding(dpToPx(14f), dpToPx(8f), dpToPx(14f), dpToPx(8f))
                setOnClickListener { finishSession(publishForAnalysis = true) }
            }

            root.addView(topRow)
            root.addView(previewIv)
            root.addView(whoTv)
            root.addView(trackingTv)
            root.addView(seeingTv)
            root.addView(outcomeTv)
            root.addView(analyzeBtn)

            // Smooth drag gesture so user can move the floating tracking window away from video controls
            var startX = 0
            var startY = 0
            var touchX = 0f
            var touchY = 0f
            root.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - touchX).toInt()
                        params.y = startY + (event.rawY - touchY).toInt()
                        try {
                            wm.updateViewLayout(root, params)
                        } catch (_: Exception) {
                        }
                        true
                    }
                    else -> false
                }
            }

            wm.addView(root, params)
            floatingRoot = root
            isFloatingPreviewExpanded = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to attach floating HUD overlay; falling back to notification HUD", e)
            false
        }
    }

    private fun removeFloatingHudOverlay() {
        val view = floatingRoot ?: return
        floatingRoot = null
        hudHeaderText = null
        hudPreviewImage = null
        hudWhoText = null
        hudTrackingText = null
        hudSeeingText = null
        hudOutcomeText = null
        hudTogglePreviewBtn = null
        hudCardDrawable = null
        mainHandler.post {
            try {
                windowManager?.removeViewImmediate(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            resources.displayMetrics
        ).toInt()
    }
}

/**
 * Renders a crisp 320x192 annotated AI Vision tracking preview bitmap showing
 * WHO (subject face lock box + secondary face markers) and WHAT (eye/pupil targets,
 * lip-reading mouth box, gaze & live verdict HUD) the AI is actively tracking.
 */
internal fun renderAnnotatedTrackingPreview(
    frameBitmap: Bitmap,
    allFaceBoxes: List<Rect>,
    primaryFaceBox: Rect?,
    leftEyeRect: Rect?,
    rightEyeRect: Rect?,
    mouthRect: Rect?,
    gazeZone: String,
    viseme: String,
    outcomeLabel: String,
    accentColor: Int,
    secondaryColor: Int,
    identifiedSubjectName: String = ""
): Bitmap {
    val outW = 320
    val outH = 192
    val out = createBitmap(outW, outH)
    val canvas = Canvas(out)
    canvas.drawColor("#FF020812".toColorInt())

    val srcW = frameBitmap.width.coerceAtLeast(1)
    val srcH = frameBitmap.height.coerceAtLeast(1)

    // Smartly zoom around the locked subject while keeping surrounding context visible
    val srcCrop = if (primaryFaceBox != null && primaryFaceBox.width() > 8 && primaryFaceBox.height() > 8) {
        val cx = primaryFaceBox.exactCenterX()
        val cy = primaryFaceBox.exactCenterY()
        val targetAspect = outW.toFloat() / outH.toFloat()
        var cropH = (primaryFaceBox.height() * 2.25f).coerceAtLeast(srcH * 0.28f).coerceAtMost(srcH.toFloat())
        var cropW = cropH * targetAspect
        if (cropW > srcW.toFloat()) {
            cropW = srcW.toFloat()
            cropH = (cropW / targetAspect).coerceAtMost(srcH.toFloat())
        }
        val left = (cx - cropW / 2f).coerceIn(0f, (srcW - cropW).coerceAtLeast(0f))
        val top = (cy - cropH / 2f).coerceIn(0f, (srcH - cropH).coerceAtLeast(0f))
        Rect(
            left.toInt().coerceIn(0, srcW - 1),
            top.toInt().coerceIn(0, srcH - 1),
            (left + cropW).toInt().coerceIn(1, srcW),
            (top + cropH).toInt().coerceIn(1, srcH)
        )
    } else {
        // Full width center-crop matching preview aspect ratio when scanning for a face
        val targetAspect = outW.toFloat() / outH.toFloat()
        val cropW = srcW
        val cropH = (srcW / targetAspect).toInt().coerceIn(1, srcH)
        val top = ((srcH - cropH) / 2).coerceAtLeast(0)
        Rect(0, top, cropW, (top + cropH).coerceAtMost(srcH))
    }

    val dstRect = Rect(0, 0, outW, outH)
    canvas.drawBitmap(frameBitmap, srcCrop, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))

    val scaleX = outW.toFloat() / srcCrop.width().coerceAtLeast(1).toFloat()
    val scaleY = outH.toFloat() / srcCrop.height().coerceAtLeast(1).toFloat()

    fun mapRect(r: Rect): RectF {
        return RectF(
            (r.left - srcCrop.left) * scaleX,
            (r.top - srcCrop.top) * scaleY,
            (r.right - srcCrop.left) * scaleX,
            (r.bottom - srcCrop.top) * scaleY
        )
    }

    // Secondary faces on screen (dashed/dimmed indicator)
    val otherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.argb(170, 255, 200, 60)
    }
    allFaceBoxes.forEach { box ->
        if (box != primaryFaceBox) {
            val mapped = mapRect(box)
            canvas.drawRect(mapped, otherPaint)
        }
    }

    // Primary tracked face corner brackets + eyes + mouth tracking overlays
    if (primaryFaceBox != null) {
        val faceMapped = mapRect(primaryFaceBox)
        val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = accentColor
        }
        val corner = (min(faceMapped.width(), faceMapped.height()) * 0.22f).coerceIn(10f, 26f)
        // Top-left
        canvas.drawLine(faceMapped.left, faceMapped.top, faceMapped.left + corner, faceMapped.top, bracketPaint)
        canvas.drawLine(faceMapped.left, faceMapped.top, faceMapped.left, faceMapped.top + corner, bracketPaint)
        // Top-right
        canvas.drawLine(faceMapped.right, faceMapped.top, faceMapped.right - corner, faceMapped.top, bracketPaint)
        canvas.drawLine(faceMapped.right, faceMapped.top, faceMapped.right, faceMapped.top + corner, bracketPaint)
        // Bottom-left
        canvas.drawLine(faceMapped.left, faceMapped.bottom, faceMapped.left + corner, faceMapped.bottom, bracketPaint)
        canvas.drawLine(faceMapped.left, faceMapped.bottom, faceMapped.left, faceMapped.bottom - corner, bracketPaint)
        // Bottom-right
        canvas.drawLine(faceMapped.right, faceMapped.bottom, faceMapped.right - corner, faceMapped.bottom, bracketPaint)
        canvas.drawLine(faceMapped.right, faceMapped.bottom, faceMapped.right, faceMapped.bottom - corner, bracketPaint)

        // Eye & pupil target crosshairs
        val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.CYAN
        }
        val pupilDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        listOfNotNull(leftEyeRect, rightEyeRect).forEach { eyeR ->
            val m = mapRect(eyeR)
            canvas.drawRect(m, eyePaint)
            canvas.drawCircle(m.centerX(), m.centerY(), 2.8f, pupilDotPaint)
        }

        // Lip-reading mouth tracking target
        if (mouthRect != null) {
            val m = mapRect(mouthRect)
            val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = secondaryColor
            }
            canvas.drawRoundRect(m, 4f, 4f, mouthPaint)
        }
    }

    // Flock-camera style top identification plate baked onto the live tracking window when a subject name is locked
    val cleanName = identifiedSubjectName.trim()
    if (cleanName.isNotBlank()) {
        val tagText = "ID LOCK // ${cleanName.uppercase()}".take(34)
        val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#FF00E5FF".toColorInt()
            textSize = 11.5f
            isFakeBoldText = true
        }
        val textWidth = tagTextPaint.measureText(tagText)
        val plateRight = (textWidth + 18f).coerceAtMost(outW - 6f)
        val plateBg = Paint().apply {
            color = Color.argb(215, 2, 12, 24)
            style = Paint.Style.FILL
        }
        val plateStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryColor
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        val plateRect = RectF(6f, 5f, plateRight, 25f)
        canvas.drawRoundRect(plateRect, 5f, 5f, plateBg)
        canvas.drawRoundRect(plateRect, 5f, 5f, plateStroke)
        canvas.drawText(tagText, 13f, 19f, tagTextPaint)
    }

    // Bottom translucent HUD telemetry bar baked cleanly into the preview frame
    val barBg = Paint().apply {
        color = Color.argb(190, 2, 10, 20)
        style = Paint.Style.FILL
    }
    canvas.drawRect(0f, outH - 26f, outW.toFloat(), outH.toFloat(), barBg)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11.5f
        isFakeBoldText = true
    }
    val footer = if (primaryFaceBox != null) {
        "GAZE:$gazeZone • LIPS:$viseme • $outcomeLabel"
    } else {
        "J.A.R.V.I.S. SCANNING SCREEN • $outcomeLabel"
    }
    canvas.drawText(footer.take(46), 8f, outH - 9f, textPaint)

    return out
}
