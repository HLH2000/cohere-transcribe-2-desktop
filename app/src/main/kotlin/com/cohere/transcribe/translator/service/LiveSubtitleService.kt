package com.cohere.transcribe.translator.service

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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cohere.transcribe.core.AutoVadNoiseLevel
import com.cohere.transcribe.core.AutoVadPace
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.LiveSpeechSegmenter
import com.cohere.transcribe.core.SegmenterEvent
import com.cohere.transcribe.core.SileroVadEngine
import com.cohere.transcribe.core.StickyLanguageTracker
import com.cohere.transcribe.core.TranscriptSanitizer
import com.cohere.transcribe.core.TranscriptionResult
import com.cohere.transcribe.core.pickText
import com.cohere.transcribe.translator.CohereTranslateApp
import com.cohere.transcribe.translator.MainActivity
import com.cohere.transcribe.translator.data.HistoryItem
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.LatencyMeasurement
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.translate.TranslatorBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Foreground Service powering real-time floating bilingual subtitles over YouTube and other apps.
 *
 * Supports:
 * - Android 10+ `AudioPlaybackCapture` (`USAGE_MEDIA`, `USAGE_GAME`, `USAGE_UNKNOWN`) without stealing audio focus.
 * - Microphone fallback for DRM-protected apps or external speaker translation.
 * - Neural Silero VAD v5 (with adaptive noise-floor Energy VAD fallback), pause/soft/hard splitting,
 *   sticky AUTO language lock, and pipelined ASR -> cached Translation so translation never blocks ASR.
 */
class LiveSubtitleService : Service() {
    private data class PendingTranslation(
        val asrResult: TranscriptionResult,
        val cleanRawText: String,
        val displayTranscript: String,
        val configuredSource: CohereLanguage,
        val effectiveSource: CohereLanguage,
        val readyNs: Long,
        val queueWaitMs: Long,
        val inputMode: InputMode,
        val captureSource: LiveCaptureSource,
        val reason: String,
        val itemId: String = java.util.UUID.randomUUID().toString(),
        val seq: Long = 0L
    )

    private data class PendingRefine(
        val itemId: String,
        val samples: FloatArray,
        val draftText: String,
        val draftIsSpeech: Boolean,
        val draftAvgLogProb: Float,
        val draftDetectedLang: String,
        val configuredSource: CohereLanguage,
        val effectiveSource: CohereLanguage,
        val readyNs: Long,
        val speechConfidence: Float,
        val snrDb: Float,
        val previousOverlapText: String = ""
    )

    private data class RefinedEntry(
        val isDeleted: Boolean = false,
        val finalText: String = "",
        val translatedText: String? = null,
        val backendLabel: String? = null,
        val inferenceTimeMs: Long = 0L,
        val latencyMs: Long = 0L,
        val rtf: Double = 0.0,
        val reason: String = ""
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var hub: AppEngineHub
    private var overlay: FloatingSubtitleOverlay? = null

    private var mediaProjection: MediaProjection? = null
    private var mediaProjectionCallback: MediaProjection.Callback? = null
    private var audioRecord: AudioRecord? = null
    private var readerJob: Job? = null
    private var workerJob: Job? = null
    private var refineJob: Job? = null
    private var translationJob: Job? = null
    @Volatile private var interimTranslationJob: Job? = null
    @Volatile private var asrRtfEma: Double = 0.25
    @Volatile private var lastInterimFastLane: Boolean = false
    @Volatile private var activeSegmenter: LiveSpeechSegmenter? = null
    @Volatile private var lastHardSplitCommittedText: String = ""
    @Volatile private var nextSegmentHasOverlap: Boolean = false
    private var lastPushedLightTheme: Boolean = false
    private var activeDualVad: AppEngineHub.DualVadHandle? = null

    private val isPaused = AtomicBoolean(false)
    private val stopFlag = AtomicBoolean(false)
    private val pendingInterim = AtomicReference<SegmenterEvent.InterimSnapshot?>(null)
    private val stickyTracker = StickyLanguageTracker()
    private val stickyLock = Any()
    private val agreementStabilizer = com.cohere.transcribe.core.LocalAgreementStabilizer()
    private val clauseTranslator = com.cohere.transcribe.core.IncrementalClauseTranslator()
    private val utteranceSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val pendingRefines = java.util.concurrent.ConcurrentHashMap<String, RefinedEntry>()
    private val committedLineIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var lastConfiguredSource: CohereLanguage = CohereLanguage.AUTO
    private var activeSource = LiveCaptureSource.SYSTEM_PLAYBACK

    private val finalChannel = Channel<Pair<SegmenterEvent.FinalSegment, Long>>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val refineChannel = Channel<PendingRefine>(
        capacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val translationChannel = Channel<PendingTranslation>(
        capacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val workerSignal = Channel<Unit>(capacity = Channel.CONFLATED)

    override fun onCreate() {
        super.onCreate()
        hub = (application as CohereTranslateApp).engineHub
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                val nowPaused = !isPaused.get()
                isPaused.set(nowPaused)
                if (nowPaused) {
                    pendingInterim.set(null)
                    interimTranslationJob?.cancel()
                }
                val strings = hub.currentStrings()
                hub.updateLiveOverlayState {
                    it.copy(
                        isPaused = nowPaused,
                        isVadSpeaking = if (nowPaused) false else it.isVadSpeaking,
                        vadSpeechProb = if (nowPaused) 0f else it.vadSpeechProb,
                        statusText = if (nowPaused) strings.statusPausedRecognition else strings.statusListeningDots,
                        isDownloadingNotice = false,
                        isTranslatingNotice = false
                    )
                }
                overlay?.update(hub.liveOverlayState.value)
                return START_STICKY
            }
            ACTION_START_SYSTEM_AUDIO -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    val strings = hub.currentStrings()
                    hub.updateLiveOverlayState {
                        it.copy(isRunning = false, errorMessage = strings.processFailed("MediaProjection"))
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                startSystemAudioCapture(resultCode, resultData)
            }
            ACTION_START_MICROPHONE -> {
                startMicrophoneCapture()
            }
            ACTION_SWITCH_TO_MICROPHONE -> {
                switchToMicrophoneInPlace()
            }
        }
        return START_STICKY
    }

    private fun startSystemAudioCapture(resultCode: Int, resultData: Intent) {
        stopWorkersAndAudio()
        activeSource = LiveCaptureSource.SYSTEM_PLAYBACK
        hub.prefs.liveCaptureSource = LiveCaptureSource.SYSTEM_PLAYBACK
        isPaused.set(false)
        stopFlag.set(false)
        val strings = hub.currentStrings()

        // Android 14/15/16 requires calling startForeground with MEDIA_PROJECTION BEFORE getMediaProjection()
        val notif = buildNotification("${strings.sourceSystemPill} • ${strings.statusListening}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            reportFatalError(strings.processFailed("Android 10+ required"))
            return
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { mpm.getMediaProjection(resultCode, resultData) }.getOrNull()
        if (projection == null) {
            reportFatalError(strings.processFailed("MediaProjection"))
            return
        }
        mediaProjection = projection

        // Register callback on main looper before creating capture config (Android 14+ requirement)
        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                if (mediaProjection === projection) {
                    stopCaptureAndSelf()
                }
            }
        }
        mediaProjectionCallback = cb
        projection.registerCallback(cb, Handler(Looper.getMainLooper()))

        ensureOverlay()
        hub.updateLiveOverlayState {
            LiveOverlayState(
                isRunning = true,
                isPaused = false,
                captureSource = LiveCaptureSource.SYSTEM_PLAYBACK,
                noHistoryMode = hub.prefs.noHistoryMode,
                statusText = strings.statusStartingSystem
            )
        }
        overlay?.update(hub.liveOverlayState.value)

        launchCapturePipeline {
            createPlaybackCaptureAudioRecord(projection)
        }
    }

    private fun startMicrophoneCapture() {
        stopWorkersAndAudio()
        activeSource = LiveCaptureSource.MICROPHONE
        hub.prefs.liveCaptureSource = LiveCaptureSource.MICROPHONE
        isPaused.set(false)
        stopFlag.set(false)
        val strings = hub.currentStrings()

        val notif = buildNotification("${strings.sourceMicPill} • ${strings.statusListening}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }

        ensureOverlay()
        hub.updateLiveOverlayState {
            LiveOverlayState(
                isRunning = true,
                isPaused = false,
                captureSource = LiveCaptureSource.MICROPHONE,
                noHistoryMode = hub.prefs.noHistoryMode,
                statusText = strings.statusStartingMic
            )
        }
        overlay?.update(hub.liveOverlayState.value)

        launchCapturePipeline {
            createMicrophoneAudioRecord()
        }
    }

    private fun switchToMicrophoneInPlace() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            hub.updateLiveOverlayState {
                it.copy(errorMessage = "缺少麥克風權限，請先回到主程式授權錄音權限")
            }
            overlay?.update(hub.liveOverlayState.value)
            return
        }
        hub.prefs.liveCaptureSource = LiveCaptureSource.MICROPHONE
        startMicrophoneCapture()
    }

    private fun requestSwitchToSystemAudio() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_REQUEST_SYSTEM_AUDIO_SWITCH, true)
        }
        runCatching { startActivity(intent) }
    }

    @SuppressLint("MissingPermission")
    private fun createPlaybackCaptureAudioRecord(projection: MediaProjection): AudioRecord {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            error("需要 Android 10 以上版本")
        }
        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid())
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SileroVadEngine.FRAME_SAMPLES * 4)

        return AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuf * 2)
            .setAudioPlaybackCaptureConfig(captureConfig)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun createMicrophoneAudioRecord(): AudioRecord {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SileroVadEngine.FRAME_SAMPLES * 4)

        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
    }

    private fun launchCapturePipeline(recordFactory: () -> AudioRecord) {
        val hasCohere = hub.engine != null
        val hasSv = hub.senseVoiceEngine != null
        if (!hasCohere && !hasSv) {
            reportFatalError("請先於主程式載入 Cohere Transcribe 2.0 或 SenseVoice-Small 模型")
            return
        }

        synchronized(stickyLock) {
            stickyTracker.reset()
            lastConfiguredSource = hub.prefs.sourceLanguage
        }
        agreementStabilizer.reset()
        clauseTranslator.clear()
        if (
            hub.prefs.translatorBackend == TranslatorBackend.BERGAMOT_MARIAN ||
            hub.prefs.translatorBackend == TranslatorBackend.HYBRID_DIRECT
        ) {
            serviceScope.launch(Dispatchers.IO) {
                hub.bergamotTranslator.warmUp(hub.prefs.sourceLanguage, hub.prefs.targetLanguage)
            }
        }

        translationJob = serviceScope.launch(Dispatchers.IO) {
            runTranslationWorker()
        }
        refineJob = serviceScope.launch(Dispatchers.Default) {
            runRefineWorker()
        }

        workerJob = serviceScope.launch(Dispatchers.Default) {
            runInferenceWorker()
        }

        readerJob = serviceScope.launch(Dispatchers.IO) {
            val initChant = hub.prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
            val silero = hub.openSileroVadOrNull()
            val fireRed = if (initChant) hub.openFireRedVadOrNull() else null
            val dualVad = AppEngineHub.DualVadHandle(hub, silero, fireRed)
            activeDualVad = dualVad
            val (segmenter, vadName) = hub.createDualSegmenter(dualVad)
            activeSegmenter = segmenter
            val initFastLane = shouldUseSenseVoiceFor(hub.prefs.sourceLanguage)
            lastInterimFastLane = initFastLane
            if (initFastLane) {
                segmenter.dynamicInterimCooldownMs = 280
            }

            val recorder = try {
                recordFactory()
            } catch (e: Exception) {
                reportFatalError("音訊擷取初始化失敗：${e.message}")
                return@launch
            }
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder.release() }
                reportFatalError("AudioRecord 初始化失敗，請確認錄音權限或裝置狀態")
                return@launch
            }
            audioRecord = recorder

            hub.updateLiveOverlayState {
                it.copy(
                    vadBackendName = vadName,
                    statusText = "監聽中"
                )
            }
            overlay?.update(hub.liveOverlayState.value)

            val pcmFrame = ShortArray(SileroVadEngine.FRAME_SAMPLES)
            val floatFrame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
            var consecutiveErrors = 0
            var consecutiveZeroFrames = 0
            var lastUiPushNs = 0L
            var lastConfigSyncNs = 0L
            var lastPushedHistoryLines = hub.prefs.overlayHistoryLines
            var lastPushedShowOriginal = hub.prefs.overlayShowOriginal
            var lastPushedAutoTranslate = hub.prefs.autoTranslate
            var lastPushedSpeaking = false
            var lastPushedDrmWarn = false

            try {
                recorder.startRecording()
                while (isActive && !stopFlag.get()) {
                    val read = recorder.read(pcmFrame, 0, pcmFrame.size)
                    if (read < 0) {
                        consecutiveErrors++
                        if (consecutiveErrors >= 15) {
                            reportFatalError("音訊讀取錯誤 (code=$read)")
                            break
                        }
                        continue
                    }
                    if (read == 0) continue
                    consecutiveErrors = 0

                    if (isPaused.get()) {
                        continue
                    }

                    var sumSq = 0.0
                    var peakAbs = 0
                    for (i in 0 until read) {
                        val s = pcmFrame[i]
                        val a = abs(s.toInt())
                        if (a > peakAbs) peakAbs = a
                        val v = s / 32768.0f
                        floatFrame[i] = v
                        sumSq += v.toDouble() * v.toDouble()
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    val level = (rms * 6.0f).coerceIn(0f, 1f)

                    // Strict DRM / silent playback capture detection (> ~6 seconds of exact zeros)
                    val drmWarn = if (activeSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                        if (peakAbs == 0) {
                            consecutiveZeroFrames++
                        } else {
                            consecutiveZeroFrames = 0
                        }
                        consecutiveZeroFrames >= 188
                    } else {
                        false
                    }

                    val nowNs = System.nanoTime()
                    if (lastConfigSyncNs == 0L || nowNs - lastConfigSyncNs >= 500_000_000L) {
                        lastConfigSyncNs = nowNs
                        val nextCfg = hub.currentVadConfig()
                        val prevChant = segmenter.config.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
                        val nextChant = nextCfg.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
                        segmenter.config = nextCfg
                        if (prevChant != nextChant) {
                            val updatedName = dualVad.activeLabel(nextChant)
                            hub.updateLiveOverlayState { it.copy(vadBackendName = updatedName) }
                            overlay?.update(hub.liveOverlayState.value)
                        }
                        val rtf = asrRtfEma
                        val isFast = !nextChant && (lastInterimFastLane || shouldUseSenseVoiceFor(hub.prefs.sourceLanguage))
                        segmenter.dynamicInterimCooldownMs = if (isFast) {
                            when {
                                rtf > 0.75 -> -1
                                rtf > 0.45 -> 1_100
                                rtf > 0.25 -> 450
                                else -> 280
                            }
                        } else {
                            when {
                                rtf > 0.75 -> -1
                                rtf > 0.45 -> 1_400
                                else -> 650
                            }
                        }
                    }

                    val events = segmenter.processSamples(floatFrame, read)
                    for (ev in events) {
                        when (ev) {
                            is SegmenterEvent.InterimSnapshot -> {
                                pendingInterim.set(ev)
                                workerSignal.trySend(Unit)
                            }
                            is SegmenterEvent.FinalSegment -> {
                                pendingInterim.set(null)
                                utteranceSeq.incrementAndGet()
                                agreementStabilizer.reset()
                                finalChannel.trySend(ev to System.nanoTime())
                                workerSignal.trySend(Unit)
                            }
                        }
                    }

                    if (nowNs - lastUiPushNs >= 120_000_000L) {
                        lastUiPushNs = nowNs
                        val tel = segmenter.autoVadTelemetry()
                        val lang = hub.uiLanguage.value.resolve()
                        val autoStatus = if (tel.activeProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT) {
                            val subZhTw = if (tel.chantSubModeSpoken) "講道速切" else "聖歌長句"
                            val subEn = if (tel.chantSubModeSpoken) "Spoken" else "Chant"
                            val subJa = if (tel.chantSubModeSpoken) "説教高速" else "聖歌長文"
                            val subKo = if (tel.chantSubModeSpoken) "강론 고속" else "성가 장문"
                            val subZhCn = if (tel.chantSubModeSpoken) "讲道速切" else "圣歌长句"
                            pickText(
                                lang,
                                "FireRedVAD 聖歌／禮儀 ($subZhTw) • 閾值 0.42 • ${tel.effectiveHangoverMs}ms • DRC+HPF 120Hz",
                                "FireRedVAD Chant/Liturgy ($subEn) • th 0.42 • ${tel.effectiveHangoverMs}ms • DRC+HPF 120Hz",
                                "FireRedVAD 聖歌・典礼 ($subJa) • 閾値 0.42 • ${tel.effectiveHangoverMs}ms • DRC+HPF",
                                "FireRedVAD 성가/전례 ($subKo) • 임계 0.42 • ${tel.effectiveHangoverMs}ms • DRC+HPF",
                                "FireRedVAD 圣歌／礼仪 ($subZhCn) • 阈值 0.42 • ${tel.effectiveHangoverMs}ms • DRC+HPF 120Hz"
                            )
                        } else if (tel.enabled) {
                            val regimeLabel = when (tel.regime) {
                                com.cohere.transcribe.core.AutoVadRegime.STUDIO_CLEAN -> pickText(lang, "棚內清晰", "Studio", "スタジオ", "스튜디오", "棚内清晰")
                                com.cohere.transcribe.core.AutoVadRegime.BGM_MUSIC -> pickText(lang, "BGM音樂", "BGM", "BGM", "BGM", "BGM音乐")
                                com.cohere.transcribe.core.AutoVadRegime.REVERB_CROWD -> pickText(lang, "混響人潮", "Reverb/Crowd", "残響/歓声", "잔향/군중", "混响人潮")
                                com.cohere.transcribe.core.AutoVadRegime.DYNAMIC_NOISY -> pickText(lang, "高動態噪音", "Dynamic", "高ダイナミック", "고다이나믹", "高动态噪音")
                            }
                            val paceLabel = when (tel.speechPace) {
                                AutoVadPace.FAST -> pickText(lang, "快語速", "Fast", "早口", "빠름", "快语速")
                                AutoVadPace.NORMAL -> pickText(lang, "一般語速", "Normal", "標準速度", "보통 속도", "一般语速")
                                AutoVadPace.DELIBERATE -> pickText(lang, "慢語速", "Slow", "ゆっくり", "느림", "慢语速")
                            }
                            val thText = String.format(java.util.Locale.US, "%.2f", tel.effectiveStartThreshold)
                            val rateText = String.format(java.util.Locale.US, "%.1f", tel.syllabicRateHz)
                            pickText(
                                lang,
                                "自動 VAD v4.0 • $regimeLabel • $paceLabel (${rateText}音節/s) • 閾值 $thText • ${tel.effectiveHangoverMs}ms",
                                "Auto-VAD v4.0 • $regimeLabel • $paceLabel (${rateText}syl/s) • th $thText • ${tel.effectiveHangoverMs}ms",
                                "自動 VAD v4.0 • $regimeLabel • $paceLabel (${rateText}音節/s) • 閾値 $thText • ${tel.effectiveHangoverMs}ms",
                                "자동 VAD v4.0 • $regimeLabel • $paceLabel (${rateText}음절/s) • 임계 $thText • ${tel.effectiveHangoverMs}ms",
                                "自动 VAD v4.0 • $regimeLabel • $paceLabel (${rateText}音节/s) • 阈值 $thText • ${tel.effectiveHangoverMs}ms"
                            )
                        } else {
                            ""
                        }
                        val speaking = segmenter.isSpeaking
                        hub.updateLiveOverlayState {
                            it.copy(
                                vadSpeechProb = segmenter.lastSpeechProb,
                                isVadSpeaking = speaking,
                                autoVadStatus = autoStatus,
                                audioLevel = level,
                                drmSilenceWarning = drmWarn
                            )
                        }
                        val historyLines = hub.prefs.overlayHistoryLines
                        val historyChanged = historyLines != lastPushedHistoryLines
                        if (historyChanged) {
                            lastPushedHistoryLines = historyLines
                            overlay?.setHistoryLines(historyLines)
                        }
                        val showOrigPref = hub.prefs.overlayShowOriginal
                        val showOrigChanged = showOrigPref != lastPushedShowOriginal
                        if (showOrigChanged) {
                            lastPushedShowOriginal = showOrigPref
                            overlay?.setShowOriginal(showOrigPref)
                        }
                        val autoTxPref = hub.prefs.autoTranslate
                        val autoTxChanged = autoTxPref != lastPushedAutoTranslate
                        if (autoTxChanged) {
                            lastPushedAutoTranslate = autoTxPref
                            overlay?.setAutoTranslate(autoTxPref)
                        }
                        val isLightPref = hub.isLightThemeNow()
                        val lightChanged = isLightPref != lastPushedLightTheme
                        if (lightChanged) {
                            lastPushedLightTheme = isLightPref
                            overlay?.setLightTheme(isLightPref)
                        }
                        if (speaking != lastPushedSpeaking || drmWarn != lastPushedDrmWarn || historyChanged || showOrigChanged || autoTxChanged || lightChanged) {
                            lastPushedSpeaking = speaking
                            lastPushedDrmWarn = drmWarn
                            overlay?.update(hub.liveOverlayState.value)
                        }
                    }
                }

                segmenter.flush()?.let { tail ->
                    finalChannel.trySend(tail to System.nanoTime())
                    workerSignal.trySend(Unit)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                reportFatalError("即時擷取中斷：${e.message}")
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                if (audioRecord === recorder) audioRecord = null
                runCatching { dualVad.close() }
                if (activeDualVad === dualVad) activeDualVad = null
            }
        }
    }

    private fun resolveEffectiveSource(): Pair<CohereLanguage, CohereLanguage> {
        val configured = hub.prefs.sourceLanguage
        if (!hub.prefs.enableStickyAutoLanguage || (configured == CohereLanguage.AUTO && hub.prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT)) {
            synchronized(stickyLock) {
                stickyTracker.reset()
                lastConfiguredSource = configured
            }
            return configured to configured
        }
        val effective = synchronized(stickyLock) {
            if (configured != lastConfiguredSource) {
                stickyTracker.reset()
                lastConfiguredSource = configured
            }
            stickyTracker.effectiveLanguage(configured)
        }
        return configured to effective
    }

    private suspend fun runInferenceWorker() {
        val inputMode = if (activeSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
            InputMode.SYSTEM_AUDIO
        } else {
            InputMode.MICROPHONE
        }

        while (!stopFlag.get()) {
            // Drain finalized utterances before any interim preview so committed subtitles never wait
            val finalItem = finalChannel.tryReceive().getOrNull()
            if (finalItem != null) {
                val (segment, readyNs) = finalItem
                val queueWaitMs = max(0L, (System.nanoTime() - readyNs) / 1_000_000L)
                processFinalSegment(segment, readyNs, queueWaitMs, inputMode)
                continue
            }

            val interim = pendingInterim.getAndSet(null)
            val allowInterimAsr = hub.prefs.liveInterimEnabled &&
                hub.prefs.translatorBackend != TranslatorBackend.LOCAL_QWEN
            if (interim != null && !isPaused.get() && allowInterimAsr) {
                processInterimSnapshot(interim)
                continue
            }

            // Wait until reader signals either a final segment or an interim snapshot
            val signaled = workerSignal.receiveCatching()
            if (signaled.isClosed) break
        }
    }

    private suspend fun translateWithClauseCache(
        text: String,
        configuredSource: CohereLanguage,
        targetLanguage: com.cohere.transcribe.translator.translate.TargetLanguage,
        isInterim: Boolean,
        bypassClauseCache: Boolean = false,
        onStatus: ((String) -> Unit)? = null,
        onPartialTranslation: ((String) -> Unit)? = null
    ): com.cohere.transcribe.translator.translate.TranslationOutput {
        val backendTag = hub.prefs.translatorBackend.id
        val srcKey = configuredSource.code
        val tgtKey = targetLanguage.code
        val gHash = hub.currentGlossaryHash()
        if (bypassClauseCache) {
            return hub.translateText(
                text = text,
                sourceLanguage = configuredSource,
                targetLanguage = targetLanguage,
                allowModelDownload = !isInterim,
                isInterim = isInterim,
                onStatus = onStatus,
                onPartialTranslation = onPartialTranslation
            )
        }
        val fullKey = clauseTranslator.makeClauseKey(srcKey, tgtKey, backendTag, text.trim(), gHash)
        clauseTranslator.getClause(fullKey)?.let { cached ->
            return com.cohere.transcribe.translator.translate.TranslationOutput(
                translatedText = cached,
                detectedSourceLanguageCode = srcKey,
                usedBackendLabel = "快取重用",
                detectedConfidence = 0.9f
            )
        }
        val clauses = com.cohere.transcribe.core.IncrementalClauseTranslator.splitIntoClauses(text)
        if (clauses.size <= 1) {
            val out = hub.translateText(
                text = text,
                sourceLanguage = configuredSource,
                targetLanguage = targetLanguage,
                allowModelDownload = !isInterim,
                isInterim = isInterim,
                onStatus = onStatus,
                onPartialTranslation = onPartialTranslation
            )
            if (!out.isDownloadingModel && out.translatedText.isNotBlank() && (!isInterim || clauseTranslator.isClauseBoundaryEnded(text) || text.trim().length >= 6)) {
                clauseTranslator.putClause(fullKey, out.translatedText)
            }
            return out
        }
        val parts = ArrayList<String>(clauses.size)
        var lastOut: com.cohere.transcribe.translator.translate.TranslationOutput? = null
        var reused = 0
        for (clause in clauses) {
            val cKey = clauseTranslator.makeClauseKey(srcKey, tgtKey, backendTag, clause, gHash)
            val hit = clauseTranslator.getClause(cKey)
            if (hit != null) {
                parts.add(hit)
                reused++
            } else {
                val out = hub.translateText(
                    text = clause,
                    sourceLanguage = configuredSource,
                    targetLanguage = targetLanguage,
                    allowModelDownload = !isInterim,
                    isInterim = isInterim,
                    onStatus = onStatus,
                    onPartialTranslation = onPartialTranslation
                )
                lastOut = out
                if (!out.isDownloadingModel && out.translatedText.isNotBlank()) {
                    parts.add(out.translatedText)
                    if (!isInterim || clauseTranslator.isClauseBoundaryEnded(clause)) {
                        clauseTranslator.putClause(cKey, out.translatedText)
                    }
                }
            }
        }
        val joined = clauseTranslator.joinClauses(parts, tgtKey)
        if (!isInterim && joined.isNotBlank()) {
            clauseTranslator.putClause(fullKey, joined)
        }
        val baseLabel = lastOut?.usedBackendLabel ?: backendTag
        val badge = if (reused > 0) "$baseLabel • 重用$reused/${clauses.size}句" else baseLabel
        return com.cohere.transcribe.translator.translate.TranslationOutput(
            translatedText = joined,
            detectedSourceLanguageCode = lastOut?.detectedSourceLanguageCode ?: srcKey,
            usedBackendLabel = badge,
            detectedConfidence = lastOut?.detectedConfidence ?: 0.9f,
            isDownloadingModel = lastOut?.isDownloadingModel ?: false,
            statusNotice = lastOut?.statusNotice
        )
    }

    private fun shouldUseSenseVoiceFor(configuredSource: CohereLanguage): Boolean {
        val mode = hub.prefs.asrExecutionMode
        if (mode == com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY) return false
        if (hub.prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT) return false
        if (configuredSource == CohereLanguage.IT || configuredSource == CohereLanguage.LA) return false
        if (configuredSource == CohereLanguage.AUTO) {
            val locked = synchronized(stickyLock) { stickyTracker.lockedLanguage }
            if (locked != null && !com.cohere.transcribe.core.SenseVoiceEngine.isSupportedLanguage(locked)) {
                return false
            }
        }
        return hub.senseVoiceEngine != null &&
            com.cohere.transcribe.core.SenseVoiceEngine.isSupportedLanguage(configuredSource)
    }

    private fun resolveSenseVoiceLanguage(
        configuredSource: CohereLanguage,
        effectiveSource: CohereLanguage
    ): CohereLanguage = if (com.cohere.transcribe.core.SenseVoiceEngine.isSupportedLanguage(effectiveSource)) {
        effectiveSource
    } else {
        configuredSource
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun processInterimSnapshot(snapshot: SegmenterEvent.InterimSnapshot) {
        if (stopFlag.get() || isPaused.get() || !finalChannel.isEmpty) return
        val (configuredSource, effectiveSource) = resolveEffectiveSource()
        val sv = hub.senseVoiceEngine
        val useSv = shouldUseSenseVoiceFor(configuredSource) && sv != null
        val maxSamples = if (useSv) MAX_SV_INTERIM_SAMPLES else MAX_INTERIM_SAMPLES
        val clippedSamples = if (snapshot.samples.size > maxSamples) {
            snapshot.samples.copyOfRange(snapshot.samples.size - maxSamples, snapshot.samples.size)
        } else {
            snapshot.samples
        }

        val rawInterimText: String
        val avgLogProb: Float
        val noSpeechProb: Float
        if (useSv && sv != null) {
            val svLang = resolveSenseVoiceLanguage(configuredSource, effectiveSource)
            val svRes = runCatching { sv.transcribe(clippedSamples, svLang) }.getOrNull() ?: return
            if (configuredSource == CohereLanguage.AUTO && hub.engine != null && svRes.avgLogProb < -0.68f) {
                return
            }
            updateDynamicInterimCadence(svRes.rtf, fastLane = true)
            if (!svRes.isSpeechEvent && svRes.text.length < 4) return
            val aligned = hub.applyGlossaryToTranscript(svRes.text)
            val localized = hub.formatForDisplay(aligned, configuredSource)
            rawInterimText = agreementStabilizer.observe(localized).displayText
            avgLogProb = svRes.avgLogProb
            noSpeechProb = if (svRes.isSpeechEvent) 0.05f else 0.85f
        } else {
            val asrOnly = hub.transcribeOnly(
                samples = clippedSamples,
                sourceLanguage = effectiveSource,
                maxTokensCap = 24,
                forceRepetitionGuard = true,
                isCancelled = { stopFlag.get() || isPaused.get() || !finalChannel.isEmpty }
            ) ?: return
            updateDynamicInterimCadence(asrOnly.asrResult.rtf, fastLane = false)
            val aligned = hub.applyGlossaryToTranscript(asrOnly.displayTranscript)
            rawInterimText = agreementStabilizer.observe(aligned).displayText
            avgLogProb = asrOnly.asrResult.avgLogProb
            noSpeechProb = asrOnly.asrResult.noSpeechProb
        }

        val filteredInterim = TranscriptSanitizer.filterLiveTranscript(
            raw = rawInterimText,
            avgLogProb = avgLogProb,
            noSpeechProb = noSpeechProb,
            speechConfidence = snapshot.speechProb,
            snrDb = 15f,
            expectedSource = configuredSource,
            lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
        )
        if (filteredInterim.isBlank() || stopFlag.get() || isPaused.get() || !finalChannel.isEmpty) return

        // Feed ASR semantic endpoint hint directly into Auto-VAD v4.0
        activeSegmenter?.updateSemanticHint(filteredInterim)

        hub.updateLiveOverlayState {
            it.copy(
                interimOriginal = filteredInterim,
                statusText = "辨識中..."
            )
        }
        overlay?.update(hub.liveOverlayState.value)

        val canTranslateInterim = hub.prefs.autoTranslate &&
            hub.prefs.translatorBackend != TranslatorBackend.CUSTOM_API &&
            hub.prefs.translatorBackend != TranslatorBackend.LOCAL_QWEN
        if (canTranslateInterim && !stopFlag.get() && !isPaused.get() && finalChannel.isEmpty) {
            val mySeq = utteranceSeq.get()
            val cleanRaw = filteredInterim
            val targetLang = hub.prefs.targetLanguage
            interimTranslationJob = serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    translateWithClauseCache(
                        text = cleanRaw,
                        configuredSource = configuredSource,
                        targetLanguage = targetLang,
                        isInterim = true
                    )
                }.onSuccess { out ->
                    // Do not cancel in-flight interim translation on FinalSegment; cache stays warm!
                    if (!stopFlag.get() && !isPaused.get() && utteranceSeq.get() == mySeq &&
                        !out.isDownloadingModel && out.translatedText.isNotBlank()
                    ) {
                        hub.updateLiveOverlayState {
                            it.copy(
                                interimOriginal = filteredInterim,
                                interimTranslated = out.translatedText,
                                errorMessage = null
                            )
                        }
                        overlay?.update(hub.liveOverlayState.value)
                    }
                }
            }
        }
    }

    private fun emitSenseVoiceFinal(
        itemId: String,
        filteredDraft: String,
        svRes: com.cohere.transcribe.core.SenseVoiceResult,
        segment: SegmenterEvent.FinalSegment,
        configuredSource: CohereLanguage,
        effectiveSource: CohereLanguage,
        readyNs: Long,
        queueWaitMs: Long,
        inputMode: InputMode,
        providerLabel: String,
        reasonTag: String
    ) {
        val pseudoMeta = com.cohere.transcribe.core.ModelMetadataInfo(
            layoutName = "SenseVoice-Small INT8",
            encoderInputName = "x",
            crossKOutputName = "",
            crossVOutputName = "",
            cacheShape = LongArray(0),
            maxSeqLen = 0,
            vocabSize = 25055,
            providerLabel = providerLabel
        )
        val svAsrResult = TranscriptionResult(
            text = filteredDraft,
            audioDurationSec = svRes.audioDurationSec,
            inferenceTimeMs = svRes.inferenceTimeMs,
            rtf = svRes.rtf,
            chunkCount = 1,
            tokenCount = filteredDraft.length,
            modelInfo = pseudoMeta,
            featureTimeMs = svRes.featureTimeMs,
            firstTokenLatencyMs = svRes.inferenceTimeMs,
            avgLogProb = svRes.avgLogProb,
            noSpeechProb = if (svRes.isSpeechEvent) 0.05f else 0.85f
        )
        hub.updateLiveOverlayState {
            it.copy(
                interimOriginal = filteredDraft,
                statusText = if (hub.prefs.autoTranslate) hub.currentStrings().statusTranslating else it.statusText
            )
        }
        overlay?.update(hub.liveOverlayState.value)
        translationChannel.trySend(
            PendingTranslation(
                asrResult = svAsrResult,
                cleanRawText = filteredDraft,
                displayTranscript = filteredDraft,
                configuredSource = configuredSource,
                effectiveSource = effectiveSource,
                readyNs = readyNs,
                queueWaitMs = queueWaitMs,
                inputMode = inputMode,
                captureSource = activeSource,
                reason = reasonTag,
                itemId = itemId,
                seq = utteranceSeq.get()
            )
        )
    }

    private suspend fun processFinalSegment(
        segment: SegmenterEvent.FinalSegment,
        readyNs: Long,
        queueWaitMs: Long,
        inputMode: InputMode
    ) {
        val (configuredSource, effectiveSource) = resolveEffectiveSource()
        val sv = hub.senseVoiceEngine
        val mode = hub.prefs.asrExecutionMode
        val svLang = resolveSenseVoiceLanguage(configuredSource, effectiveSource)
        var fallbackSvResult: com.cohere.transcribe.core.SenseVoiceResult? = null
        var fallbackSvText = ""

        val isChantMode = hub.prefs.autoVadProfile == com.cohere.transcribe.core.AutoVadProfile.CHANT
        if (mode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL) {
            val mayPreferSv = !isChantMode && sv != null && com.cohere.transcribe.core.SenseVoiceEngine.isSupportedLanguage(configuredSource) &&
                (configuredSource == CohereLanguage.AUTO || configuredSource == CohereLanguage.ZH || effectiveSource == CohereLanguage.ZH)
            if (mayPreferSv && sv != null) {
                val svRes = runCatching { sv.transcribe(segment.samples, svLang) }.getOrNull()
                if (svRes != null) {
                    updateDynamicInterimCadence(svRes.rtf, fastLane = true)
                    val aligned = hub.applyGlossaryToTranscript(svRes.text)
                    val localized = hub.formatForDisplay(aligned, configuredSource)
                    val filteredSv = TranscriptSanitizer.filterLiveTranscript(
                        raw = localized,
                        avgLogProb = svRes.avgLogProb,
                        noSpeechProb = if (svRes.isSpeechEvent) 0.05f else 0.85f,
                        speechConfidence = segment.speechConfidence,
                        snrDb = segment.snrDb,
                        expectedSource = configuredSource,
                        lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
                    )
                    if (filteredSv.isBlank() && !svRes.isSpeechEvent) {
                        hub.updateLiveOverlayState { cur ->
                            if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                            else cur.copy(interimOriginal = "", interimTranslated = "")
                        }
                        overlay?.update(hub.liveOverlayState.value)
                        return
                    }
                    if (hub.engine == null || (
                            filteredSv.isNotBlank() &&
                                com.cohere.transcribe.core.DualModelReconciler.shouldPreferSenseVoiceFinal(
                                    svRes, configuredSource, effectiveSource
                                )
                            )
                    ) {
                        if (filteredSv.isNotBlank()) {
                            val stitchedSv = stitchAndRecordOverlap(segment, filteredSv)
                            if (stitchedSv.isNotBlank()) {
                                emitSenseVoiceFinal(
                                    itemId = java.util.UUID.randomUUID().toString(),
                                    filteredDraft = stitchedSv,
                                    svRes = svRes,
                                    segment = segment,
                                    configuredSource = configuredSource,
                                    effectiveSource = effectiveSource,
                                    readyNs = readyNs,
                                    queueWaitMs = queueWaitMs,
                                    inputMode = inputMode,
                                    providerLabel = "穩準 • SV 中文",
                                    reasonTag = "${segment.reason} • SV中文"
                                )
                            } else {
                                hub.updateLiveOverlayState { cur ->
                                    if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                                    else cur.copy(interimOriginal = "", interimTranslated = "")
                                }
                                overlay?.update(hub.liveOverlayState.value)
                            }
                            return
                        }
                    } else if (filteredSv.isNotBlank()) {
                        fallbackSvResult = svRes
                        fallbackSvText = filteredSv
                    }
                }
            }
        } else if (sv != null && shouldUseSenseVoiceFor(configuredSource)) {
            val svRes = runCatching { sv.transcribe(segment.samples, svLang) }.getOrNull()
            if (svRes != null && !(configuredSource == CohereLanguage.AUTO && hub.engine != null && svRes.avgLogProb < -0.68f)) {
                updateDynamicInterimCadence(svRes.rtf, fastLane = true)
                val aligned = hub.applyGlossaryToTranscript(svRes.text)
                val localized = hub.formatForDisplay(aligned, configuredSource)
                val filteredDraft = TranscriptSanitizer.filterLiveTranscript(
                    raw = localized,
                    avgLogProb = svRes.avgLogProb,
                    noSpeechProb = if (svRes.isSpeechEvent) 0.05f else 0.85f,
                    speechConfidence = segment.speechConfidence,
                    snrDb = segment.snrDb,
                    expectedSource = configuredSource,
                    lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
                )
                if (filteredDraft.isBlank() && !svRes.isSpeechEvent) {
                    hub.updateLiveOverlayState { cur ->
                        if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                        else cur.copy(interimOriginal = "", interimTranslated = "")
                    }
                    overlay?.update(hub.liveOverlayState.value)
                    return
                }
                if (filteredDraft.isNotBlank()) {
                    val prevOverlap = if (nextSegmentHasOverlap) lastHardSplitCommittedText else ""
                    val stitchedDraft = stitchAndRecordOverlap(segment, filteredDraft)
                    if (stitchedDraft.isBlank()) {
                        hub.updateLiveOverlayState { cur ->
                            if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                            else cur.copy(interimOriginal = "", interimTranslated = "")
                        }
                        overlay?.update(hub.liveOverlayState.value)
                        return
                    }
                    val itemId = java.util.UUID.randomUUID().toString()
                    val isDualWithCohere = mode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL && hub.engine != null
                    emitSenseVoiceFinal(
                        itemId = itemId,
                        filteredDraft = stitchedDraft,
                        svRes = svRes,
                        segment = segment,
                        configuredSource = configuredSource,
                        effectiveSource = effectiveSource,
                        readyNs = readyNs,
                        queueWaitMs = queueWaitMs,
                        inputMode = inputMode,
                        providerLabel = if (isDualWithCohere) "Dual • SV 先行" else "SenseVoice CPU",
                        reasonTag = if (isDualWithCohere) "${segment.reason} • SV" else segment.reason
                    )
                    if (isDualWithCohere) {
                        refineChannel.trySend(
                            PendingRefine(
                                itemId = itemId,
                                samples = segment.samples,
                                draftText = stitchedDraft,
                                draftIsSpeech = svRes.isSpeechEvent,
                                draftAvgLogProb = svRes.avgLogProb,
                                draftDetectedLang = svRes.detectedLanguageCode,
                                configuredSource = configuredSource,
                                effectiveSource = effectiveSource,
                                readyNs = readyNs,
                                speechConfidence = segment.speechConfidence,
                                snrDb = segment.snrDb,
                                previousOverlapText = prevOverlap
                            )
                        )
                    }
                    return
                }
            }
        }

        var lastAsrPartialNs = 0L
        val asrOnly = hub.transcribeOnly(
            samples = segment.samples,
            sourceLanguage = effectiveSource,
            forceRepetitionGuard = true,
            onPartialText = { partial ->
                if (!stopFlag.get() && partial.isNotBlank()) {
                    val nowNs = System.nanoTime()
                    if (lastAsrPartialNs == 0L || nowNs - lastAsrPartialNs >= 150_000_000L) {
                        lastAsrPartialNs = nowNs
                        hub.updateLiveOverlayState {
                            it.copy(
                                interimOriginal = partial,
                                statusText = "語音轉錄中..."
                            )
                        }
                        overlay?.update(hub.liveOverlayState.value)
                    }
                }
            },
            onFirstToken = { ttft ->
                hub.updateLiveOverlayState { it.copy(latestTtftMs = ttft) }
            },
            isCancelled = { stopFlag.get() },
            chantMode = isChantMode,
            allowBlankWsolaRetry = (isChantMode && segment.speechConfidence >= 0.70f)
        )

        if (asrOnly == null) {
            if (fallbackSvResult != null && fallbackSvText.isNotBlank()) {
                val stitchedFb = stitchAndRecordOverlap(segment, fallbackSvText)
                if (stitchedFb.isNotBlank()) {
                    emitSenseVoiceFinal(
                        itemId = java.util.UUID.randomUUID().toString(),
                        filteredDraft = stitchedFb,
                        svRes = fallbackSvResult,
                        segment = segment,
                        configuredSource = configuredSource,
                        effectiveSource = effectiveSource,
                        readyNs = readyNs,
                        queueWaitMs = queueWaitMs,
                        inputMode = inputMode,
                        providerLabel = "SV 備援",
                        reasonTag = "${segment.reason} • SV"
                    )
                }
            }
            return
        }

        updateDynamicInterimCadence(asrOnly.asrResult.rtf, fastLane = false)

        if (hub.prefs.enableStickyAutoLanguage && configuredSource == CohereLanguage.AUTO && !isChantMode) {
            val unlocked = synchronized(stickyLock) {
                stickyTracker.onLowConfidenceResult(asrOnly.asrResult.avgLogProb)
            }
            if (unlocked) {
                hub.updateLiveOverlayState { it.copy(stickyAutoLangCode = "") }
                overlay?.update(hub.liveOverlayState.value)
            }
        }

        val lockedLang = synchronized(stickyLock) { stickyTracker.lockedLanguage }
        val alignedCohere = hub.applyGlossaryToTranscript(asrOnly.displayTranscript)
        val filteredFinal = TranscriptSanitizer.filterLiveTranscript(
            raw = alignedCohere,
            avgLogProb = asrOnly.asrResult.avgLogProb,
            noSpeechProb = asrOnly.asrResult.noSpeechProb,
            speechConfidence = segment.speechConfidence,
            snrDb = segment.snrDb,
            expectedSource = configuredSource,
            lockedLanguage = lockedLang,
            chantMode = isChantMode
        )
        if (filteredFinal.isBlank()) {
            if (fallbackSvResult != null && fallbackSvText.isNotBlank()) {
                val stitchedFb = stitchAndRecordOverlap(segment, fallbackSvText)
                if (stitchedFb.isNotBlank()) {
                    emitSenseVoiceFinal(
                        itemId = java.util.UUID.randomUUID().toString(),
                        filteredDraft = stitchedFb,
                        svRes = fallbackSvResult,
                        segment = segment,
                        configuredSource = configuredSource,
                        effectiveSource = effectiveSource,
                        readyNs = readyNs,
                        queueWaitMs = queueWaitMs,
                        inputMode = inputMode,
                        providerLabel = "SV 備援",
                        reasonTag = "${segment.reason} • SV"
                    )
                }
                return
            }
            hub.updateLiveOverlayState { cur ->
                if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                else cur.copy(interimOriginal = "", interimTranslated = "")
            }
            overlay?.update(hub.liveOverlayState.value)
            if (hub.prefs.enableStickyAutoLanguage) {
                val cleared = synchronized(stickyLock) {
                    val before = stickyTracker.lockedLanguage
                    stickyTracker.onEmptyOrBlankResult()
                    before != null && stickyTracker.lockedLanguage == null
                }
                if (cleared) {
                    hub.updateLiveOverlayState { it.copy(stickyAutoLangCode = "") }
                    overlay?.update(hub.liveOverlayState.value)
                }
            }
            return
        }

        val stitchedFinal = stitchAndRecordOverlap(segment, filteredFinal)
        if (stitchedFinal.isBlank()) {
            hub.updateLiveOverlayState { cur ->
                if (cur.interimOriginal.isEmpty() && cur.interimTranslated.isEmpty()) cur
                else cur.copy(interimOriginal = "", interimTranslated = "")
            }
            overlay?.update(hub.liveOverlayState.value)
            return
        }

        // Drop stale unstarted backlog in LOCAL_QWEN mode so local LLM subtitles stay live
        if (hub.prefs.translatorBackend == TranslatorBackend.LOCAL_QWEN) {
            while (translationChannel.tryReceive().isSuccess) {
                // Intentionally discarded
            }
        }

        val finalReason = if (mode == com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL) {
            "${segment.reason} • 穩準 Cohere"
        } else {
            segment.reason
        }
        // Enqueue immediately so ASR worker is free for the next speech chunk while translation runs in parallel
        translationChannel.trySend(
            PendingTranslation(
                asrResult = asrOnly.asrResult,
                cleanRawText = stitchedFinal,
                displayTranscript = stitchedFinal,
                configuredSource = configuredSource,
                effectiveSource = effectiveSource,
                readyNs = readyNs,
                queueWaitMs = queueWaitMs,
                inputMode = inputMode,
                captureSource = activeSource,
                reason = finalReason,
                seq = utteranceSeq.get()
            )
        )
    }

    private fun stitchAndRecordOverlap(segment: SegmenterEvent.FinalSegment, text: String): String {
        val stitched = if (nextSegmentHasOverlap && lastHardSplitCommittedText.isNotBlank()) {
            com.cohere.transcribe.core.BoundaryOverlapStitcher.deduplicateLeadingOverlap(
                previousText = lastHardSplitCommittedText,
                nextText = text
            )
        } else {
            text
        }
        if (segment.hasOverlapCarryover && stitched.isNotBlank()) {
            lastHardSplitCommittedText = stitched
            nextSegmentHasOverlap = true
        } else {
            lastHardSplitCommittedText = ""
            nextSegmentHasOverlap = false
        }
        return stitched
    }

    private suspend fun runRefineWorker() {
        for (req in refineChannel) {
            if (stopFlag.get()) break
            if (hub.engine == null) continue
            val coRes = runCatching {
                hub.transcribeOnly(
                    samples = req.samples,
                    sourceLanguage = req.effectiveSource,
                    forceRepetitionGuard = true,
                    isCancelled = { stopFlag.get() }
                )
            }.getOrNull() ?: continue

            val alignedRefined = hub.applyGlossaryToTranscript(coRes.displayTranscript)
            val filteredRefinedRaw = TranscriptSanitizer.filterLiveTranscript(
                raw = alignedRefined,
                avgLogProb = coRes.asrResult.avgLogProb,
                noSpeechProb = coRes.asrResult.noSpeechProb,
                speechConfidence = req.speechConfidence,
                snrDb = req.snrDb,
                expectedSource = req.configuredSource,
                lockedLanguage = synchronized(stickyLock) { stickyTracker.lockedLanguage }
            )
            val filteredRefined = if (req.previousOverlapText.isNotBlank() && filteredRefinedRaw.isNotBlank()) {
                com.cohere.transcribe.core.BoundaryOverlapStitcher.deduplicateLeadingOverlap(
                    previousText = req.previousOverlapText,
                    nextText = filteredRefinedRaw
                )
            } else {
                filteredRefinedRaw
            }
            val outcome = com.cohere.transcribe.core.DualModelReconciler.reconcile(
                draftText = req.draftText,
                draftIsSpeech = req.draftIsSpeech,
                cohereText = filteredRefined,
                cohereAvgLogProb = coRes.asrResult.avgLogProb,
                cohereNoSpeechProb = coRes.asrResult.noSpeechProb,
                draftAvgLogProb = req.draftAvgLogProb,
                draftDetectedLang = req.draftDetectedLang,
                configuredSource = req.configuredSource
            )
            if (!outcome.shouldUpdateDisplay) continue

            if (outcome.finalText.isBlank()) {
                if (req.itemId in committedLineIds) {
                    hub.removeLiveLineById(req.itemId)
                    overlay?.update(hub.liveOverlayState.value)
                    hub.deleteHistoryItem(req.itemId)
                } else {
                    pendingRefines[req.itemId] = RefinedEntry(isDeleted = true)
                }
                continue
            }

            if (hub.prefs.enableStickyAutoLanguage &&
                req.configuredSource == CohereLanguage.AUTO &&
                hub.prefs.autoVadProfile != com.cohere.transcribe.core.AutoVadProfile.CHANT
            ) {
                val det = com.cohere.transcribe.core.OfflineLanguageDetector.detect(outcome.finalText, CohereLanguage.AUTO)
                val lockedCode = synchronized(stickyLock) {
                    stickyTracker.observe(
                        configured = req.configuredSource,
                        detectedCode = det.baseCode,
                        confidence = det.confidence,
                        textLength = outcome.finalText.length
                    )?.code.orEmpty()
                }
                hub.updateLiveOverlayState { it.copy(stickyAutoLangCode = lockedCode) }
            }

            var refinedTx: String? = null
            var refinedLabel: String? = null
            if (outcome.shouldRetranslate && hub.prefs.autoTranslate && !stopFlag.get()) {
                val txOut = runCatching {
                    translateWithClauseCache(
                        text = outcome.finalText,
                        configuredSource = req.configuredSource,
                        targetLanguage = hub.prefs.targetLanguage,
                        isInterim = false,
                        bypassClauseCache = true
                    )
                }.getOrNull()
                if (txOut != null && txOut.translatedText.isNotBlank()) {
                    refinedTx = txOut.translatedText
                    refinedLabel = "${txOut.usedBackendLabel} • ${outcome.sourceBadge}"
                }
            }
            val refinedMs = max(1L, (System.nanoTime() - req.readyNs) / 1_000_000L)
            if (req.itemId in committedLineIds) {
                hub.updateLiveLineById(
                    id = req.itemId,
                    originalText = outcome.finalText,
                    translatedText = refinedTx,
                    latencyMs = refinedMs,
                    rtf = coRes.asrResult.rtf,
                    reason = outcome.sourceBadge
                )
                overlay?.update(hub.liveOverlayState.value)
                hub.updateHistoryItemById(
                    id = req.itemId,
                    transcriptText = outcome.finalText,
                    translatedText = refinedTx,
                    inferenceTimeMs = coRes.asrResult.inferenceTimeMs,
                    rtf = coRes.asrResult.rtf,
                    backendLabel = refinedLabel,
                    totalLatencyMs = refinedMs
                )
            } else {
                pendingRefines[req.itemId] = RefinedEntry(
                    isDeleted = false,
                    finalText = outcome.finalText,
                    translatedText = refinedTx,
                    backendLabel = refinedLabel,
                    inferenceTimeMs = coRes.asrResult.inferenceTimeMs,
                    latencyMs = refinedMs,
                    rtf = coRes.asrResult.rtf,
                    reason = outcome.sourceBadge
                )
            }
        }
    }

    private suspend fun runTranslationWorker() {
        for (pending in translationChannel) {
            if (stopFlag.get()) break

            val earlyPrecheck = pendingRefines[pending.itemId]
            if (earlyPrecheck?.isDeleted == true) {
                pendingRefines.remove(pending.itemId)
                hub.updateLiveOverlayState { it.copy(interimOriginal = "", interimTranslated = "") }
                overlay?.update(hub.liveOverlayState.value)
                continue
            }

            var translated = ""
            var detectedCode = pending.configuredSource.code
            var detectedConfidence = if (pending.configuredSource != CohereLanguage.AUTO) 1.0f else 0f
            var backendLabel = ""
            var translateMs = 0L
            var txError: String? = null

            val isPrecisionFinal = !pending.reason.contains("• SV") || pending.reason.contains("SV中文")
            if (hub.prefs.autoTranslate && !stopFlag.get()) {
                val strings = hub.currentStrings()
                val backend = hub.prefs.translatorBackend
                val qwenBadge = hub.qwenSnapshot.value.activeVariant?.shortBadgeZh ?: "Qwen LLM"
                val txStatusLabel = when (backend) {
                    TranslatorBackend.BERGAMOT_MARIAN -> "MarianMT • ${strings.statusTranslating}"
                    TranslatorBackend.LOCAL_QWEN -> "$qwenBadge • ${strings.statusTranslating}"
                    TranslatorBackend.HYBRID_DIRECT -> strings.statusTranslating
                    TranslatorBackend.CUSTOM_API -> "API • ${strings.statusTranslating}"
                }
                hub.updateLiveOverlayState {
                    it.copy(
                        interimOriginal = pending.displayTranscript,
                        interimTranslated = "",
                        errorMessage = null,
                        statusText = txStatusLabel,
                        isTranslatingNotice = true,
                        isDownloadingNotice = false
                    )
                }
                overlay?.update(hub.liveOverlayState.value)
                var lastPartialPushNs = 0L
                val txStartNs = System.nanoTime()
                try {
                    val out = translateWithClauseCache(
                        text = pending.cleanRawText,
                        configuredSource = pending.configuredSource,
                        targetLanguage = hub.prefs.targetLanguage,
                        isInterim = false,
                        bypassClauseCache = isPrecisionFinal && !pending.reason.contains("SV中文"),
                        onStatus = { statusMsg ->
                            hub.updateLiveOverlayState {
                                it.copy(
                                    statusText = statusMsg,
                                    isDownloadingNotice = statusMsg.contains("下載") || statusMsg.lowercase().contains("download"),
                                    isTranslatingNotice = false
                                )
                            }
                            overlay?.update(hub.liveOverlayState.value)
                        },
                        onPartialTranslation = { partial ->
                            if (!stopFlag.get() && partial.isNotBlank()) {
                                val nowNs = System.nanoTime()
                                if (lastPartialPushNs == 0L || nowNs - lastPartialPushNs >= 70_000_000L) {
                                    lastPartialPushNs = nowNs
                                    hub.updateLiveOverlayState {
                                        it.copy(
                                            interimOriginal = pending.displayTranscript,
                                            interimTranslated = partial,
                                            errorMessage = null,
                                            statusText = "$qwenBadge • ${strings.statusTranslating}",
                                            isTranslatingNotice = true,
                                            isDownloadingNotice = false
                                        )
                                    }
                                    overlay?.update(hub.liveOverlayState.value)
                                }
                            }
                        }
                    )
                    translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                    translated = out.translatedText
                    detectedCode = out.detectedSourceLanguageCode
                    detectedConfidence = out.detectedConfidence
                    backendLabel = out.usedBackendLabel
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    translateMs = max(1L, (System.nanoTime() - txStartNs) / 1_000_000L)
                    txError = e.message ?: strings.processFailed("")
                }
            }

            if (stopFlag.get()) break

            val adopted = pendingRefines.remove(pending.itemId)
            if (adopted?.isDeleted == true) {
                hub.updateLiveOverlayState { it.copy(interimOriginal = "", interimTranslated = "") }
                overlay?.update(hub.liveOverlayState.value)
                continue
            }
            val finalOriginal = adopted?.finalText?.ifBlank { pending.displayTranscript } ?: pending.displayTranscript
            val finalTranslated = adopted?.translatedText ?: translated
            val finalBackendLabel = adopted?.backendLabel ?: backendLabel
            val finalReason = adopted?.reason?.ifBlank { pending.reason } ?: pending.reason
            val finalRtf = if (adopted != null && adopted.rtf > 0.0) adopted.rtf else pending.asrResult.rtf
            val finalAsrMs = if (adopted != null && adopted.inferenceTimeMs > 0L) adopted.inferenceTimeMs else pending.asrResult.inferenceTimeMs

            val lockedCode = if (hub.prefs.enableStickyAutoLanguage &&
                isPrecisionFinal &&
                hub.prefs.autoVadProfile != com.cohere.transcribe.core.AutoVadProfile.CHANT
            ) {
                synchronized(stickyLock) {
                    val locked = stickyTracker.observe(
                        configured = pending.configuredSource,
                        detectedCode = detectedCode,
                        confidence = detectedConfidence,
                        textLength = finalOriginal.length
                    )
                    locked?.code.orEmpty()
                }
            } else if (hub.prefs.enableStickyAutoLanguage &&
                pending.configuredSource == CohereLanguage.AUTO &&
                hub.prefs.autoVadProfile != com.cohere.transcribe.core.AutoVadProfile.CHANT
            ) {
                synchronized(stickyLock) { stickyTracker.lockedLanguage?.code.orEmpty() }
            } else {
                ""
            }

            val totalLatencyMs = max(1L, (System.nanoTime() - pending.readyNs) / 1_000_000L)
            val sourceLabel = if (pending.captureSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                "全系統音訊內錄（$finalReason）"
            } else {
                "麥克風懸浮字幕（$finalReason）"
            }

            val line = LiveSubtitleLine(
                id = pending.itemId,
                originalText = finalOriginal,
                translatedText = finalTranslated,
                latencyMs = totalLatencyMs,
                rtf = finalRtf,
                captureSource = pending.captureSource,
                reason = finalReason
            )

            committedLineIds.add(pending.itemId)
            // Push subtitle update to UI & floating overlay FIRST before recording history asynchronously
            hub.updateLiveOverlayState { current ->
                val updatedLines = (listOf(line) + current.recentLines).take(30)
                current.copy(
                    interimOriginal = "",
                    interimTranslated = "",
                    latestOriginal = finalOriginal,
                    latestTranslated = finalTranslated,
                    stickyAutoLangCode = if (hub.prefs.enableStickyAutoLanguage && pending.configuredSource == CohereLanguage.AUTO) lockedCode else "",
                    latestLatencyMs = totalLatencyMs,
                    latestTtftMs = pending.asrResult.firstTokenLatencyMs,
                    latestRtf = finalRtf,
                    errorMessage = txError,
                    statusText = "延遲 ${LatencyFormatter.formatMs(totalLatencyMs)} • RTF ${LatencyFormatter.formatRtf(finalRtf)}",
                    recentLines = updatedLines
                )
            }
            overlay?.update(hub.liveOverlayState.value)

            val measurement = LatencyMeasurement(
                inputMode = pending.inputMode,
                sourceLabel = sourceLabel,
                audioDurationSec = pending.asrResult.audioDurationSec,
                captureOrDecodeLatencyMs = pending.queueWaitMs,
                featureLatencyMs = pending.asrResult.featureTimeMs,
                encoderLatencyMs = pending.asrResult.encoderTimeMs,
                firstTokenLatencyMs = pending.asrResult.firstTokenLatencyMs,
                asrLatencyMs = finalAsrMs,
                translateLatencyMs = translateMs,
                totalLatencyMs = totalLatencyMs,
                rtf = finalRtf,
                chunkCount = pending.asrResult.chunkCount,
                tokenCount = pending.asrResult.tokenCount
            )

            val historyItem = HistoryItem(
                id = pending.itemId,
                sourceLangCode = detectedCode,
                targetLangCode = hub.prefs.targetLanguage.code,
                transcriptText = finalOriginal,
                translatedText = finalTranslated,
                audioDurationSec = pending.asrResult.audioDurationSec,
                inferenceTimeMs = finalAsrMs,
                rtf = finalRtf,
                backendLabel = finalBackendLabel,
                inputModeId = pending.inputMode.id,
                sourceLabel = sourceLabel,
                decodeLatencyMs = pending.queueWaitMs,
                firstTokenLatencyMs = pending.asrResult.firstTokenLatencyMs,
                translateLatencyMs = translateMs,
                totalLatencyMs = totalLatencyMs
            )

            hub.appendHistoryAndRecordStats(historyItem, measurement)
        }
    }

    private fun updateDynamicInterimCadence(rawRtf: Double, fastLane: Boolean) {
        asrRtfEma = (0.65 * asrRtfEma + 0.35 * rawRtf).coerceIn(0.05, 5.0)
        lastInterimFastLane = fastLane
    }

    private fun ensureOverlay() {
        if (overlay != null) return
        val lightNow = hub.isLightThemeNow()
        lastPushedLightTheme = lightNow
        overlay = FloatingSubtitleOverlay(
            context = this,
            initialShowOriginal = hub.prefs.overlayShowOriginal,
            initialFontSizeSp = hub.prefs.overlayFontSizeSp,
            initialHistoryLines = hub.prefs.overlayHistoryLines,
            initialAutoTranslate = hub.prefs.autoTranslate,
            initialLightTheme = lightNow,
            onTogglePause = {
                val next = !isPaused.get()
                isPaused.set(next)
                if (next) {
                    pendingInterim.set(null)
                    interimTranslationJob?.cancel()
                }
                val strings = hub.currentStrings()
                hub.updateLiveOverlayState {
                    it.copy(
                        isPaused = next,
                        isVadSpeaking = if (next) false else it.isVadSpeaking,
                        statusText = if (next) strings.statusPaused else strings.statusListening,
                        isTranslatingNotice = false,
                        isDownloadingNotice = false
                    )
                }
                overlay?.update(hub.liveOverlayState.value)
            },
            onClose = { stopCaptureAndSelf() },
            onShowOriginalChanged = { hub.prefs.overlayShowOriginal = it },
            onFontSizeChanged = { hub.prefs.overlayFontSizeSp = it },
            onHistoryLinesChanged = { hub.prefs.overlayHistoryLines = it },
            onToggleCaptureSource = {
                if (activeSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                    switchToMicrophoneInPlace()
                } else {
                    requestSwitchToSystemAudio()
                }
            },
            onSwitchToMicrophone = {
                if (activeSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                    switchToMicrophoneInPlace()
                }
            },
            stringsProvider = { hub.currentStrings() }
        ).also { it.show() }
    }

    private fun reportFatalError(message: String) {
        val strings = hub.currentStrings()
        hub.updateLiveOverlayState {
            it.copy(
                isRunning = false,
                isVadSpeaking = false,
                errorMessage = message,
                statusText = strings.statusStopped,
                isTranslatingNotice = false,
                isDownloadingNotice = false
            )
        }
        overlay?.update(hub.liveOverlayState.value)
        stopSelf()
    }

    private fun stopWorkersAndAudio() {
        stopFlag.set(true)
        pendingInterim.set(null)
        agreementStabilizer.reset()
        clauseTranslator.clear()
        while (finalChannel.tryReceive().isSuccess) {
            // Drain stale segments
        }
        pendingRefines.clear()
        committedLineIds.clear()
        activeSegmenter = null
        lastHardSplitCommittedText = ""
        nextSegmentHasOverlap = false
        while (refineChannel.tryReceive().isSuccess) {
            // Drain stale refinements
        }
        while (translationChannel.tryReceive().isSuccess) {
            // Drain stale translations
        }
        synchronized(stickyLock) {
            stickyTracker.reset()
        }
        readerJob?.cancel()
        workerJob?.cancel()
        refineJob?.cancel()
        translationJob?.cancel()
        interimTranslationJob?.cancel()
        readerJob = null
        workerJob = null
        refineJob = null
        translationJob = null
        interimTranslationJob = null

        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }

        val vad = activeDualVad
        activeDualVad = null
        if (vad != null) {
            runCatching { vad.close() }
        }

        val proj = mediaProjection
        val cb = mediaProjectionCallback
        mediaProjection = null
        mediaProjectionCallback = null
        if (proj != null) {
            if (cb != null) {
                runCatching { proj.unregisterCallback(cb) }
            }
            runCatching { proj.stop() }
        }
    }

    private fun stopCaptureAndSelf() {
        stopWorkersAndAudio()
        overlay?.destroy()
        overlay = null
        val strings = hub.currentStrings()
        hub.updateLiveOverlayState {
            it.copy(
                isRunning = false,
                isPaused = false,
                isVadSpeaking = false,
                vadSpeechProb = 0f,
                audioLevel = 0f,
                drmSilenceWarning = false,
                interimOriginal = "",
                interimTranslated = "",
                isDownloadingNotice = false,
                isTranslatingNotice = false,
                statusText = strings.statusStoppedLive
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val strings = hub.currentStrings()
            val ch = NotificationChannel(
                CHANNEL_ID,
                strings.liveSubtitlesLabel,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = strings.liveEmptyAndroidRunning
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val strings = hub.currentStrings()
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LiveSubtitleService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, LiveSubtitleService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Cohere 2.0 • ${strings.liveSubtitlesLabel}")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(android.R.drawable.ic_media_pause, "${strings.pause} / ${strings.resume}", pauseIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, strings.stopLiveSubtitles, stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopWorkersAndAudio()
        overlay?.destroy()
        overlay = null
        hub.updateLiveOverlayState {
            it.copy(
                isRunning = false,
                isPaused = false,
                isVadSpeaking = false,
                vadSpeechProb = 0f,
                audioLevel = 0f,
                drmSilenceWarning = false
            )
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "cohere_live_subtitles"
        const val NOTIF_ID = 2001

        const val ACTION_START_SYSTEM_AUDIO = "com.cohere.transcribe.action.START_SYSTEM_AUDIO"
        const val ACTION_START_MICROPHONE = "com.cohere.transcribe.action.START_MICROPHONE"
        const val ACTION_SWITCH_TO_MICROPHONE = "com.cohere.transcribe.translator.ACTION_SWITCH_TO_MICROPHONE"
        const val ACTION_TOGGLE_PAUSE = "com.cohere.transcribe.action.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.cohere.transcribe.action.STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val SAMPLE_RATE = 16_000
        private const val MAX_INTERIM_SAMPLES = 35_200 // trailing 2.2 s @ 16 kHz for Cohere
        private const val MAX_SV_INTERIM_SAMPLES = 96_000 // trailing 6.0 s @ 16 kHz for SenseVoice
    }
}
