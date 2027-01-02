package com.cohere.transcribe.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class VadConfig(
    val startThreshold: Float = 0.45f,
    val endThreshold: Float = 0.28f,
    val minSpeechStartFrames: Int = 2,
    val hangoverSilenceMs: Int = 300,
    val minSpeechMs: Int = 260,
    val softSplitMs: Int = 2_200,
    val hardSplitMs: Int = 3_800,
    val preRollMs: Int = 192,
    val interimIntervalMs: Int = 1_000,
    val minInterimMs: Int = 800,
    val enableInterim: Boolean = true,
    val enableStrictVadFilter: Boolean = false,
    val autoVadEnabled: Boolean = false,
    val autoVadProfile: AutoVadProfile = AutoVadProfile.AUTO
)

enum class AutoVadNoiseLevel { QUIET, MODERATE, BGM_NOISY }

enum class AutoVadPace { FAST, NORMAL, DELIBERATE }

enum class AutoVadProfile(val id: String) {
    AUTO("auto"),
    DELIBERATE("deliberate"),
    NORMAL("normal"),
    FAST("fast"),
    CHANT("chant");

    companion object {
        fun fromId(raw: String?): AutoVadProfile {
            val norm = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.id == norm } ?: AUTO
        }
    }
}

enum class SemanticBoundaryState {
    NEUTRAL,
    COMPLETE_CLAUSE,
    DANGLING_CONTINUATION
}

/**
 * Lightweight multilingual semantic endpoint classifier for ASR-assisted Auto-VAD v4.0.
 * - Detects completed clause/sentence endings so fast speech commits promptly.
 * - Detects dangling function words / particles (e.g., "and", "to", "的", "の", "을") so
 *   soft-splits never chop a noun phrase or trigger hallucinated continuations.
 */
object SemanticEndpointEvaluator {
    private val ABBREVIATIONS = setOf(
        "mr.", "mrs.", "ms.", "dr.", "st.", "u.s.", "e.g.", "i.e.",
        "s.", "ss.", "mons.", "card.", "rev."
    )

    private val EN_DANGLING = setOf(
        "and", "or", "but", "nor", "so", "yet", "to", "of", "the", "a", "an",
        "in", "on", "at", "for", "with", "by", "from", "as", "into", "about",
        "that", "which", "who", "whom", "whose", "if", "because", "while",
        "when", "where", "than", "our", "your", "their", "my", "his", "her",
        "its", "this", "these", "those", "new", "very", "more", "most", "not",
        "is", "are", "was", "were", "be", "been", "have", "has", "had",
        "will", "would", "can", "could", "should", "may", "might", "must",
        "do", "does", "did"
    )

    private val IT_LA_DANGLING = setOf(
        // Italian
        "il", "lo", "la", "le", "gli", "un", "una", "uno",
        "di", "del", "dello", "della", "dei", "degli", "delle",
        "a", "al", "allo", "alla", "ai", "agli", "alle",
        "da", "dal", "dallo", "dalla", "dai", "dagli", "dalle",
        "in", "nel", "nello", "nella", "nei", "negli", "nelle",
        "con", "su", "sul", "sullo", "sulla", "sui", "sugli", "sulle",
        "per", "tra", "fra", "che", "e", "ed", "o", "ma", "perché", "perche",
        "come", "quando", "dove", "se", "non", "più", "piu", "molto",
        "questo", "questa", "questi", "queste", "nostro", "nostra", "nostri", "nostre",
        "vostro", "vostra", "suo", "sua", "è", "sono", "siamo",
        "verso", "senza", "contro", "dopo", "prima", "mentre",
        // Latin (intentionally omit "qui" since Italian "qui" = "here" can close a clause)
        "et", "ad", "de", "ex", "ab", "cum", "pro", "ut", "quae", "quod",
        "sed", "sub", "inter", "contra", "super", "propter", "secundum",
        "ante", "post", "sine"
    )

    private val IT_ELISIONS = setOf("l'", "dell'", "nell'", "all'", "sull'", "un'", "d'", "c'", "gl'")

    private val ZH_DANGLING = listOf(
        "因為", "所以", "但是", "而且", "如果", "以及", "非常", "十分", "一個", "這個", "那個", "我們", "他們",
        "的", "得", "地", "和", "與", "跟", "及", "或", "把", "被", "在", "將", "從", "對", "向", "給", "讓", "而", "且", "但", "若", "如"
    )

    private val JA_DANGLING = listOf(
        "けれど", "という", "そして", "しかし", "けど", "ので", "のに", "から", "まで", "より", "って", "また",
        "の", "が", "を", "に", "は", "で", "と", "へ", "も", "や", "て"
    )

    private val KO_DANGLING = listOf(
        "그리고", "하지만", "그런데", "그래서", "에서", "으로", "하고", "또는",
        "은", "는", "이", "가", "을", "를", "의", "에", "로", "와", "과", "및"
    )

    private val TRAILING_WRAPPERS = setOf('"', '\'', '”', '’', '」', '』', ')', '）', ']', '】')

    fun classify(text: String): SemanticBoundaryState {
        val rawTrimmed = text.trim()
        if (rawTrimmed.isNotEmpty()) {
            val rawLastToken = rawTrimmed.substringAfterLast(' ').lowercase().replace('’', '\'')
            if (rawLastToken in IT_ELISIONS || IT_ELISIONS.any { rawLastToken.endsWith(it) && rawLastToken.length <= it.length + 2 }) {
                return SemanticBoundaryState.DANGLING_CONTINUATION
            }
        }
        var clean = rawTrimmed
        while (clean.isNotEmpty() && clean.last() in TRAILING_WRAPPERS) {
            clean = clean.dropLast(1).trimEnd()
        }
        if (clean.isEmpty()) return SemanticBoundaryState.NEUTRAL

        val lastChar = clean.last()
        if (lastChar in charArrayOf('.', '?', '!', '。', '？', '！', '…', ';', '；')) {
            val lastToken = clean.substringAfterLast(' ').lowercase()
            if (lastToken !in ABBREVIATIONS) {
                return SemanticBoundaryState.COMPLETE_CLAUSE
            }
        }
        if (lastChar in charArrayOf(',', '，', '、')) {
            val wordCount = clean.split(Regex("\\s+")).count { it.any { c -> c.isLetterOrDigit() } }
            if (clean.length >= 14 || wordCount >= 4) {
                return SemanticBoundaryState.COMPLETE_CLAUSE
            }
        }

        // Check trailing Latin-script token (English, Italian, Latin)
        if (lastChar.isLetter() && lastChar.code < 0x0250) {
            val lastWord = clean.substringAfterLast(' ')
                .trim { !it.isLetter() && it != '\'' }
                .lowercase()
            if (lastWord in EN_DANGLING || lastWord in IT_LA_DANGLING) {
                return SemanticBoundaryState.DANGLING_CONTINUATION
            }
        }

        // Check trailing Korean particle (space-separated suffix or bare particle)
        val hasHangul = clean.any { it.code in 0xAC00..0xD7AF }
        if (hasHangul) {
            val tailWord = clean.substringAfterLast(' ').trim()
            if (tailWord.length <= 4 && KO_DANGLING.any { tailWord == it || (tailWord.length >= 2 && tailWord.endsWith(it)) }) {
                return SemanticBoundaryState.DANGLING_CONTINUATION
            }
        }

        // Check trailing Japanese kana particle/conjunction
        val hasKana = clean.any { it.code in 0x3040..0x30FF }
        if (hasKana) {
            if (JA_DANGLING.any { clean.endsWith(it) }) {
                return SemanticBoundaryState.DANGLING_CONTINUATION
            }
        }

        // Check trailing Chinese dangling char / suffix
        val hasCjk = clean.any { it.code in 0x4E00..0x9FFF }
        if (hasCjk) {
            if (ZH_DANGLING.any { clean.endsWith(it) }) {
                return SemanticBoundaryState.DANGLING_CONTINUATION
            }
        }

        return SemanticBoundaryState.NEUTRAL
    }
}

data class AutoVadTelemetry(
    val enabled: Boolean,
    val effectiveStartThreshold: Float,
    val effectiveEndThreshold: Float,
    val effectiveHangoverMs: Int,
    val effectiveSoftSplitMs: Int,
    val effectiveHardSplitMs: Int,
    val ambientProbEma: Float,
    val ambientRmsEma: Float,
    val noiseLevel: AutoVadNoiseLevel,
    val speechPace: AutoVadPace,
    val regime: AutoVadRegime = AutoVadRegime.STUDIO_CLEAN,
    val snrDb: Float = 0f,
    val syllabicRateHz: Float = 4.0f,
    val activeProfile: AutoVadProfile = AutoVadProfile.AUTO,
    val chantSubModeSpoken: Boolean = false
)

sealed class SegmenterEvent {
    data class InterimSnapshot(
        val samples: FloatArray,
        val speechProb: Float
    ) : SegmenterEvent() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is InterimSnapshot) return false
            return speechProb == other.speechProb && samples.contentEquals(other.samples)
        }

        override fun hashCode(): Int {
            return 31 * samples.contentHashCode() + speechProb.hashCode()
        }
    }

    data class FinalSegment(
        val samples: FloatArray,
        val reason: String,
        val speechConfidence: Float = 1.0f,
        val snrDb: Float = 15.0f,
        val hasOverlapCarryover: Boolean = false
    ) : SegmenterEvent() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is FinalSegment) return false
            return reason == other.reason &&
                speechConfidence == other.speechConfidence &&
                snrDb == other.snrDb &&
                hasOverlapCarryover == other.hasOverlapCarryover &&
                samples.contentEquals(other.samples)
        }

        override fun hashCode(): Int {
            var result = samples.contentHashCode()
            result = 31 * result + reason.hashCode()
            result = 31 * result + speechConfidence.hashCode()
            result = 31 * result + snrDb.hashCode()
            result = 31 * result + hasOverlapCarryover.hashCode()
            return result
        }
    }
}

/**
 * Low-latency streaming speech segmenter built for 512-sample (32 ms @ 16 kHz) VAD frames.
 *
 * Auto-VAD v4.0 fuses four sub-algorithms:
 * 1. Speaker Cadence & Syllabic-Rate Profiler (adaptive Deliberate/Elder vs Normal vs Fast/Youth, no hard-split spiral).
 * 2. Prosodic Pause vs Plosive/Fricative Consonant Filter (eliminates 64 ms mid-word chops).
 * 3. ASR-Assisted Semantic Endpoint Guard (early commit on punctuation, defer on dangling words/particles).
 * 4. Hard-Split Context Overlap (~288 ms carryover) paired with `BoundaryOverlapStitcher`.
 */
class LiveSpeechSegmenter(
    val sampleRate: Int = 16_000,
    val frameSamples: Int = SileroVadEngine.FRAME_SAMPLES,
    @Volatile var config: VadConfig = VadConfig(),
    private val speechProbProvider: (FloatArray) -> Float
) {
    private val pending = FloatArray(frameSamples * 2)
    private var pendingLen = 0
    private val frameScratch = FloatArray(frameSamples)

    // Zero-allocation circular pre-roll ring (only copies out when speech starts)
    private var preRollRing = Array(16) { FloatArray(frameSamples) }
    private var preRollProb = FloatArray(16)
    private var preRollRms = FloatArray(16)
    private var preRollFlatness = FloatArray(16)
    private var preRollTonal = FloatArray(16)
    private var preRollSnr = FloatArray(16)
    private var preRollSpeechBand = FloatArray(16)
    private var preRollValidSpec = BooleanArray(16)
    private var preRollWriteIdx = 0
    private var preRollCount = 0

    private val speechFrames = ArrayList<FloatArray>(256)
    private val speechFrameProbs = ArrayList<Float>(256)
    private val speechFrameRms = ArrayList<Float>(256)
    private val speechFrameFlatness = ArrayList<Float>(256)
    private val speechFrameTonal = ArrayList<Float>(256)
    private val speechFrameSnr = ArrayList<Float>(256)
    private val speechFrameSpeechBand = ArrayList<Float>(256)
    private val speechFrameValidSpec = ArrayList<Boolean>(256)

    private val acousticAnalyzer = AcousticSpeechAnalyzer(sampleRate = sampleRate, frameSamples = frameSamples)

    @Volatile private var inSpeech = false
    private var consecutiveStartFrames = 0
    private var trailingSilenceFrames = 0
    private var framesSinceLastInterim = 0

    // Cached config-derived frame counts (recomputed only when config reference changes)
    private val frameMs: Double = frameSamples * 1000.0 / sampleRate
    private var cachedConfigRef: VadConfig? = null
    private var cachedMaxPreRollFrames = 4
    private var cachedMinSpeechFrames = 8
    private var cachedManualHangoverFrames = 10
    private var cachedManualSoftSplitFrames = 68
    private var cachedManualHardSplitFrames = 118
    private var cachedInterimIntervalFrames = 30
    private var cachedMinInterimFrames = 20
    private val softDipFrames = max(1, (96.0 / frameMs).toInt())
    private val tailKeepFrames = max(1, (64.0 / frameMs).toInt())
    private val hardSearchFrames = max(1, (1_200.0 / frameMs).toInt())
    private val manualInterimSuppressTailFrames = max(1, (450.0 / frameMs).toInt())
    private val autoInterimSuppressTailFrames = max(1, (650.0 / frameMs).toInt())

    // Adaptive Auto-VAD v4.0 online state
    @Volatile private var ambientProbEma = 0.05f
    @Volatile private var ambientRmsEma = 0.004f
    @Volatile private var activeSpeechRmsEma = 0.05f
    @Volatile private var utteranceDurationEmaMs = 2_400f
    @Volatile private var interPauseEmaMs = 550f
    @Volatile private var voicedDutyCycleEma = 0.80f
    @Volatile private var syllabicRateEmaHz = 4.0f
    @Volatile private var intraPauseRateEma = 0.15f
    @Volatile private var semanticState: SemanticBoundaryState = SemanticBoundaryState.NEUTRAL
    @Volatile private var chantSpokenScoreEma = 0f
    @Volatile private var isChantSpokenMode = false
    @Volatile private var lastSnrDb = 0f
    private var framesSinceLastEmission = 0
    private var prosodicDipFrames = 0
    private var utteranceActiveFrames = 0
    private var utteranceIntraPauseFrames = 0

    /**
     * Optional controller-driven interim cooldown override based on live ASR RTF.
     * - `> 0`: minimum interval between interim snapshots in ms
     * - `< 0`: suppress interim snapshots while overloaded
     * - `0`: use config default (min 950 ms when Auto-VAD is enabled)
     */
    @Volatile var dynamicInterimCooldownMs: Int = 0

    var lastSpeechProb: Float = 0f
        private set

    var lastFrameRms: Float = 0f
        private set

    val isSpeaking: Boolean
        get() = inSpeech

    fun updateSemanticHint(transcript: String) {
        if (!inSpeech) return
        semanticState = SemanticEndpointEvaluator.classify(transcript)
    }

    private fun ensureConfigCache(cfg: VadConfig) {
        if (cfg === cachedConfigRef) return
        cachedConfigRef = cfg
        cachedMaxPreRollFrames = max(1, (cfg.preRollMs / frameMs).toInt())
        if (preRollRing.size < cachedMaxPreRollFrames) {
            preRollRing = Array(cachedMaxPreRollFrames) { FloatArray(frameSamples) }
            preRollProb = FloatArray(cachedMaxPreRollFrames)
            preRollRms = FloatArray(cachedMaxPreRollFrames)
            preRollFlatness = FloatArray(cachedMaxPreRollFrames)
            preRollTonal = FloatArray(cachedMaxPreRollFrames)
            preRollSnr = FloatArray(cachedMaxPreRollFrames)
            preRollSpeechBand = FloatArray(cachedMaxPreRollFrames)
            preRollValidSpec = BooleanArray(cachedMaxPreRollFrames)
            preRollWriteIdx = 0
            preRollCount = 0
        }
        cachedMinSpeechFrames = max(1, (cfg.minSpeechMs / frameMs).toInt())
        cachedManualHangoverFrames = max(1, (cfg.hangoverSilenceMs / frameMs).toInt())
        cachedManualSoftSplitFrames = max(cachedMinSpeechFrames + 1, (cfg.softSplitMs / frameMs).toInt())
        cachedManualHardSplitFrames = max(cachedManualSoftSplitFrames + 1, (cfg.hardSplitMs / frameMs).toInt())
        cachedInterimIntervalFrames = max(1, (cfg.interimIntervalMs / frameMs).toInt())
        cachedMinInterimFrames = max(1, (cfg.minInterimMs / frameMs).toInt())
    }

    fun autoVadTelemetry(): AutoVadTelemetry {
        val cfg = config
        val noise = when {
            ambientProbEma < 0.09f -> AutoVadNoiseLevel.QUIET
            ambientProbEma < 0.18f -> AutoVadNoiseLevel.MODERATE
            else -> AutoVadNoiseLevel.BGM_NOISY
        }
        val isChant = cfg.autoVadProfile == AutoVadProfile.CHANT
        val effAutoVad = cfg.autoVadEnabled || isChant
        val pace = resolveSpeechPace()
        val regime = acousticAnalyzer.classifyRegime(ambientProbEma, ambientRmsEma)
        if (!effAutoVad) {
            return AutoVadTelemetry(
                enabled = false,
                effectiveStartThreshold = cfg.startThreshold,
                effectiveEndThreshold = cfg.endThreshold,
                effectiveHangoverMs = cfg.hangoverSilenceMs,
                effectiveSoftSplitMs = cfg.softSplitMs,
                effectiveHardSplitMs = cfg.hardSplitMs,
                ambientProbEma = ambientProbEma,
                ambientRmsEma = ambientRmsEma,
                noiseLevel = noise,
                speechPace = pace,
                regime = regime,
                snrDb = lastSnrDb,
                syllabicRateHz = syllabicRateEmaHz,
                activeProfile = cfg.autoVadProfile,
                chantSubModeSpoken = false
            )
        }
        val effStart = if (isChant) CHANT_START_THRESHOLD else resolveAutoStartThreshold(regime)
        val effEnd = if (isChant) CHANT_END_THRESHOLD else resolveAutoEndThreshold(effStart)
        val spokenSub = isChant && isChantSpokenMode
        return AutoVadTelemetry(
            enabled = true,
            effectiveStartThreshold = effStart,
            effectiveEndThreshold = effEnd,
            effectiveHangoverMs = when {
                spokenSub -> CHANT_SPOKEN_HANGOVER_MS
                isChant -> CHANT_HANGOVER_MS
                else -> resolveAutoHangoverMs(pace, regime)
            },
            effectiveSoftSplitMs = when {
                spokenSub -> CHANT_SPOKEN_SOFT_SPLIT_MS
                isChant -> CHANT_SOFT_SPLIT_MS
                else -> resolveAutoSoftSplitMs(pace)
            },
            effectiveHardSplitMs = when {
                spokenSub -> CHANT_SPOKEN_HARD_SPLIT_MS
                isChant -> CHANT_HARD_SPLIT_MS
                else -> resolveAutoHardSplitMs(pace)
            },
            ambientProbEma = ambientProbEma,
            ambientRmsEma = ambientRmsEma,
            noiseLevel = noise,
            speechPace = pace,
            regime = regime,
            snrDb = lastSnrDb,
            syllabicRateHz = syllabicRateEmaHz,
            activeProfile = cfg.autoVadProfile,
            chantSubModeSpoken = spokenSub
        )
    }

    private fun resolveAutoStartThreshold(regime: AutoVadRegime): Float {
        val regimeOffset = if (
            acousticAnalyzer.hasRealAcousticStats &&
            (regime == AutoVadRegime.BGM_MUSIC || regime == AutoVadRegime.REVERB_CROWD)
        ) {
            0.05f
        } else {
            0f
        }
        return (0.42f + ambientProbEma * 0.95f + regimeOffset).coerceIn(0.40f, 0.75f)
    }

    private fun resolveAutoEndThreshold(effectiveStart: Float): Float {
        return (effectiveStart * 0.64f).coerceIn(0.24f, 0.48f)
    }

    private fun resolveSpeechPace(): AutoVadPace {
        return when (config.autoVadProfile) {
            AutoVadProfile.DELIBERATE, AutoVadProfile.CHANT -> AutoVadPace.DELIBERATE
            AutoVadProfile.NORMAL -> AutoVadPace.NORMAL
            AutoVadProfile.FAST -> AutoVadPace.FAST
            AutoVadProfile.AUTO -> when {
                syllabicRateEmaHz < 3.3f ||
                    (voicedDutyCycleEma < 0.74f && interPauseEmaMs > 580f) ||
                    (utteranceDurationEmaMs < 1_500f && interPauseEmaMs > 700f) ||
                    intraPauseRateEma > 0.45f -> AutoVadPace.DELIBERATE
                syllabicRateEmaHz > 5.2f ||
                    (voicedDutyCycleEma > 0.90f && interPauseEmaMs < 300f) -> AutoVadPace.FAST
                else -> AutoVadPace.NORMAL
            }
        }
    }

    private fun resolveAutoHangoverMs(pace: AutoVadPace, regime: AutoVadRegime): Int {
        val base = when (pace) {
            AutoVadPace.FAST -> 230
            AutoVadPace.DELIBERATE -> 460
            AutoVadPace.NORMAL -> 320
        }
        if (!acousticAnalyzer.hasRealAcousticStats || regime != AutoVadRegime.REVERB_CROWD) return base
        return when (pace) {
            AutoVadPace.DELIBERATE -> base + 60
            AutoVadPace.NORMAL -> base + 40
            AutoVadPace.FAST -> base
        }
    }

    private fun resolveAutoSoftSplitMs(pace: AutoVadPace): Int = when (pace) {
        AutoVadPace.FAST -> 2_000
        AutoVadPace.DELIBERATE -> 3_200
        AutoVadPace.NORMAL -> 2_400
    }

    private fun resolveAutoHardSplitMs(pace: AutoVadPace): Int = when (pace) {
        AutoVadPace.FAST -> 3_600
        AutoVadPace.DELIBERATE -> 5_800
        AutoVadPace.NORMAL -> 4_600
    }

    private fun recordEmittedSegment(segmentFrames: Int) {
        val segMs = (segmentFrames * frameMs).toFloat()
        utteranceDurationEmaMs = (0.78f * utteranceDurationEmaMs + 0.22f * segMs).coerceIn(400f, 8_000f)
        val totalTracked = (utteranceActiveFrames + utteranceIntraPauseFrames).coerceAtLeast(1)
        val duty = (utteranceActiveFrames.toFloat() / totalTracked.toFloat()).coerceIn(0.2f, 1.0f)
        voicedDutyCycleEma = (0.80f * voicedDutyCycleEma + 0.20f * duty).coerceIn(0.2f, 1.0f)
        val pauseRatio = (utteranceIntraPauseFrames.toFloat() / totalTracked.toFloat()).coerceIn(0f, 0.9f)
        intraPauseRateEma = (0.80f * intraPauseRateEma + 0.20f * pauseRatio).coerceIn(0f, 0.9f)
        utteranceActiveFrames = 0
        utteranceIntraPauseFrames = 0
    }

    private data class SegmentQuality(
        val accepted: Boolean,
        val confidence: Float,
        val snrDb: Float
    )

    private fun evaluateSegmentQuality(
        endExclusive: Int,
        effectiveEnd: Float,
        minSpeechFrames: Int,
        useStrictFilter: Boolean,
        chantMode: Boolean = false
    ): SegmentQuality {
        if (endExclusive < minSpeechFrames) {
            return SegmentQuality(accepted = false, confidence = 0f, snrDb = -40f)
        }
        var activeFrames = 0
        var activeProbSum = 0f
        var peakFusedProb = 0f
        var validSpecFrames = 0
        var flatnessSum = 0f
        var tonalSum = 0f
        var speechBandSum = 0f
        var maxSnr = -40f

        for (i in 0 until endExclusive) {
            val p = speechFrameProbs[i]
            if (p > peakFusedProb) peakFusedProb = p
            if (p >= effectiveEnd) {
                activeFrames++
                activeProbSum += p
                if (speechFrameValidSpec[i]) {
                    validSpecFrames++
                    flatnessSum += speechFrameFlatness[i]
                    tonalSum += speechFrameTonal[i]
                    speechBandSum += speechFrameSpeechBand[i]
                    val s = speechFrameSnr[i]
                    if (s > maxSnr) maxSnr = s
                }
            }
        }

        val meanActiveProb = if (activeFrames > 0) activeProbSum / activeFrames else peakFusedProb
        val effSnr = if (validSpecFrames > 0) maxSnr else 15.0f

        if (!useStrictFilter) {
            return SegmentQuality(accepted = true, confidence = meanActiveProb, snrDb = effSnr)
        }
        val minActiveFrames = max(3, minSpeechFrames / 2)
        if (activeFrames < minActiveFrames) {
            return SegmentQuality(accepted = false, confidence = meanActiveProb, snrDb = effSnr)
        }
        val meanFlatness = if (validSpecFrames > 0) flatnessSum / validSpecFrames else 0f
        val meanTonal = if (validSpecFrames > 0) tonalSum / validSpecFrames else 0f
        val meanSpeechBand = if (validSpecFrames > 0) speechBandSum / validSpecFrames else 1f
        val gatePassed = AcousticSpeechAnalyzer.validateSpeechSegment(
            validSpecFrames = validSpecFrames,
            meanFlatness = meanFlatness,
            meanTonal = meanTonal,
            maxSnrDb = effSnr,
            peakFusedProb = peakFusedProb,
            meanActiveFusedProb = meanActiveProb,
            meanSpeechBand = meanSpeechBand,
            chantMode = chantMode
        )
        return SegmentQuality(accepted = gatePassed, confidence = meanActiveProb, snrDb = effSnr)
    }

    private fun pushPreRollFrame(
        frame: FloatArray,
        maxFrames: Int,
        prob: Float,
        rms: Float,
        metrics: FrameAcousticMetrics
    ) {
        val slot = preRollRing[preRollWriteIdx]
        System.arraycopy(frame, 0, slot, 0, frameSamples)
        preRollProb[preRollWriteIdx] = prob
        preRollRms[preRollWriteIdx] = rms
        preRollFlatness[preRollWriteIdx] = metrics.spectralFlatness
        preRollTonal[preRollWriteIdx] = metrics.tonalPeakRatio
        preRollSnr[preRollWriteIdx] = metrics.snrDb
        preRollSpeechBand[preRollWriteIdx] = metrics.speechBandRatio
        preRollValidSpec[preRollWriteIdx] = metrics.isValidSpectrum
        preRollWriteIdx++
        if (preRollWriteIdx >= maxFrames) preRollWriteIdx = 0
        if (preRollCount < maxFrames) preRollCount++
    }

    fun reset() {
        pendingLen = 0
        preRollWriteIdx = 0
        preRollCount = 0
        clearSpeechBuffers()
        acousticAnalyzer.reset()
        inSpeech = false
        consecutiveStartFrames = 0
        trailingSilenceFrames = 0
        framesSinceLastInterim = 0
        ambientProbEma = 0.05f
        ambientRmsEma = 0.004f
        activeSpeechRmsEma = 0.05f
        utteranceDurationEmaMs = 2_400f
        interPauseEmaMs = 550f
        voicedDutyCycleEma = 0.80f
        syllabicRateEmaHz = 4.0f
        intraPauseRateEma = 0.15f
        semanticState = SemanticBoundaryState.NEUTRAL
        chantSpokenScoreEma = 0f
        isChantSpokenMode = false
        lastSnrDb = 0f
        framesSinceLastEmission = 0
        prosodicDipFrames = 0
        utteranceActiveFrames = 0
        utteranceIntraPauseFrames = 0
        lastSpeechProb = 0f
        lastFrameRms = 0f
    }

    /**
     * Feeds arbitrary-sized 16 kHz mono PCM samples and returns any emitted interim/final events.
     */
    fun processSamples(samples: FloatArray, length: Int = samples.size): List<SegmenterEvent> {
        if (length <= 0) return emptyList()
        val events = ArrayList<SegmenterEvent>()
        var offset = 0
        while (offset < length) {
            val need = frameSamples - pendingLen
            val copyCount = min(need, length - offset)
            System.arraycopy(samples, offset, pending, pendingLen, copyCount)
            pendingLen += copyCount
            offset += copyCount

            if (pendingLen == frameSamples) {
                System.arraycopy(pending, 0, frameScratch, 0, frameSamples)
                pendingLen = 0
                processExactFrame(frameScratch, events)
            }
        }
        return events
    }

    private fun processExactFrame(frame: FloatArray, events: MutableList<SegmenterEvent>) {
        val cfg = config
        ensureConfigCache(cfg)

        val rawProb = speechProbProvider(frame).coerceIn(0f, 1f)
        val rms = EnergyVadDetector.computeRms(frame, frameSamples)
        lastFrameRms = rms

        val isChant = cfg.autoVadProfile == AutoVadProfile.CHANT
        val autoVad = cfg.autoVadEnabled || isChant
        val metrics = acousticAnalyzer.analyzeFrame(frame, frameSamples, rms)
        lastSnrDb = metrics.snrDb
        val prob = acousticAnalyzer.fuseSpeechProbability(rawProb, metrics, autoVad, chantMode = isChant)
        lastSpeechProb = prob

        val regime = acousticAnalyzer.classifyRegime(ambientProbEma, ambientRmsEma)
        val effectiveStart: Float
        val effectiveEnd: Float
        val hangoverFrames: Int
        val minSpeechFrames = cachedMinSpeechFrames
        val softSplitFrames: Int
        val hardSplitFrames: Int
        val activePace = if (autoVad) resolveSpeechPace() else AutoVadPace.NORMAL
        val spokenSub = isChant && isChantSpokenMode
        val sem = if (autoVad && (!isChant || spokenSub) && inSpeech) semanticState else SemanticBoundaryState.NEUTRAL
        if (isChant) {
            effectiveStart = CHANT_START_THRESHOLD
            effectiveEnd = CHANT_END_THRESHOLD
            if (spokenSub) {
                var effHangoverMs = CHANT_SPOKEN_HANGOVER_MS
                var effHardSplitMs = CHANT_SPOKEN_HARD_SPLIT_MS
                when (sem) {
                    SemanticBoundaryState.COMPLETE_CLAUSE -> {
                        if (speechFrames.size >= minSpeechFrames * 2) {
                            effHangoverMs = max(220, (effHangoverMs * 0.72f).toInt())
                        }
                    }
                    SemanticBoundaryState.DANGLING_CONTINUATION -> {
                        effHangoverMs = min(750, effHangoverMs + 220)
                        effHardSplitMs += 900
                    }
                    SemanticBoundaryState.NEUTRAL -> Unit
                }
                hangoverFrames = max(1, (effHangoverMs / frameMs).toInt())
                softSplitFrames = max(minSpeechFrames + 1, (CHANT_SPOKEN_SOFT_SPLIT_MS / frameMs).toInt())
                hardSplitFrames = max(softSplitFrames + 1, (effHardSplitMs / frameMs).toInt())
            } else {
                hangoverFrames = max(1, (CHANT_HANGOVER_MS / frameMs).toInt())
                softSplitFrames = max(minSpeechFrames + 1, (CHANT_SOFT_SPLIT_MS / frameMs).toInt())
                hardSplitFrames = max(softSplitFrames + 1, (CHANT_HARD_SPLIT_MS / frameMs).toInt())
            }
        } else if (autoVad) {
            effectiveStart = resolveAutoStartThreshold(regime)
            effectiveEnd = resolveAutoEndThreshold(effectiveStart)
            var effHangoverMs = resolveAutoHangoverMs(activePace, regime)
            var effHardSplitMs = resolveAutoHardSplitMs(activePace)
            when (sem) {
                SemanticBoundaryState.COMPLETE_CLAUSE -> {
                    if (speechFrames.size >= minSpeechFrames * 2) {
                        effHangoverMs = max(180, (effHangoverMs * 0.70f).toInt())
                    }
                }
                SemanticBoundaryState.DANGLING_CONTINUATION -> {
                    effHangoverMs = min(700, effHangoverMs + 220)
                    effHardSplitMs += 900
                }
                SemanticBoundaryState.NEUTRAL -> Unit
            }
            hangoverFrames = max(1, (effHangoverMs / frameMs).toInt())
            softSplitFrames = max(minSpeechFrames + 1, (resolveAutoSoftSplitMs(activePace) / frameMs).toInt())
            hardSplitFrames = max(softSplitFrames + 1, (effHardSplitMs / frameMs).toInt())
        } else {
            effectiveStart = cfg.startThreshold
            effectiveEnd = cfg.endThreshold
            hangoverFrames = cachedManualHangoverFrames
            softSplitFrames = cachedManualSoftSplitFrames
            hardSplitFrames = cachedManualHardSplitFrames
        }
        val useStrictFilter = cfg.enableStrictVadFilter || autoVad
        val maxPreRollFrames = cachedMaxPreRollFrames

        if (!inSpeech) {
            framesSinceLastEmission++
            if (autoVad && rawProb < 0.55f && prob < effectiveStart) {
                val probAlpha = if (rawProb < ambientProbEma && ambientProbEma > 0.11f) 0.07f else 0.02f
                ambientProbEma += probAlpha * (rawProb - ambientProbEma)
                if (rms > 1e-6f) {
                    val rmsAlpha = if (rms < ambientRmsEma && ambientRmsEma > 0.010f) 0.08f else 0.02f
                    ambientRmsEma += rmsAlpha * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics, rawProb, isSpeechActive = false)
            }

            val energyGuardPassed = isChant || !autoVad || ambientRmsEma <= 0.015f ||
                rms >= ambientRmsEma * 1.15f || prob >= effectiveStart + 0.12f ||
                (metrics.isValidSpectrum && metrics.speechBandRatio >= 0.58f && metrics.spectralFlatness < 0.35f && rawProb >= 0.52f)
            val reqStartFrames = if (isChant) {
                2
            } else if (
                autoVad &&
                metrics.isValidSpectrum &&
                (regime == AutoVadRegime.BGM_MUSIC || regime == AutoVadRegime.REVERB_CROWD)
            ) {
                max(cfg.minSpeechStartFrames, 3)
            } else {
                max(1, cfg.minSpeechStartFrames)
            }

            if (prob >= effectiveStart && energyGuardPassed) {
                consecutiveStartFrames++
                pushPreRollFrame(frame, maxPreRollFrames, prob, rms, metrics)

                if (consecutiveStartFrames >= reqStartFrames) {
                    if (autoVad) {
                        val pauseMs = framesSinceLastEmission * frameMs
                        if (pauseMs in 120.0..5_000.0) {
                            interPauseEmaMs = (0.80f * interPauseEmaMs + 0.20f * pauseMs.toFloat()).coerceIn(120f, 3_000f)
                        }
                        framesSinceLastEmission = 0
                    }
                    inSpeech = true
                    trailingSilenceFrames = 0
                    prosodicDipFrames = 0
                    utteranceActiveFrames = 0
                    utteranceIntraPauseFrames = 0
                    semanticState = SemanticBoundaryState.NEUTRAL
                    framesSinceLastInterim = 0
                    clearSpeechBuffers()
                    val count = preRollCount.coerceAtMost(maxPreRollFrames)
                    val startIdx = (preRollWriteIdx - count + maxPreRollFrames) % maxPreRollFrames
                    for (i in 0 until count) {
                        val ringIdx = (startIdx + i) % maxPreRollFrames
                        val copied = preRollRing[ringIdx].copyOf()
                        speechFrames.add(copied)
                        speechFrameProbs.add(preRollProb[ringIdx])
                        speechFrameRms.add(preRollRms[ringIdx])
                        speechFrameFlatness.add(preRollFlatness[ringIdx])
                        speechFrameTonal.add(preRollTonal[ringIdx])
                        speechFrameSnr.add(preRollSnr[ringIdx])
                        speechFrameSpeechBand.add(preRollSpeechBand[ringIdx])
                        speechFrameValidSpec.add(preRollValidSpec[ringIdx])
                    }
                    preRollWriteIdx = 0
                    preRollCount = 0
                    consecutiveStartFrames = 0
                }
            } else {
                consecutiveStartFrames = 0
                pushPreRollFrame(frame, maxPreRollFrames, prob, rms, metrics)
            }
            return
        }

        // Currently in speech: allocate copy only while actively recording an utterance
        speechFrames.add(frame.copyOf())
        speechFrameProbs.add(prob)
        speechFrameRms.add(rms)
        speechFrameFlatness.add(metrics.spectralFlatness)
        speechFrameTonal.add(metrics.tonalPeakRatio)
        speechFrameSnr.add(metrics.snrDb)
        speechFrameSpeechBand.add(metrics.speechBandRatio)
        speechFrameValidSpec.add(metrics.isValidSpectrum)
        framesSinceLastInterim++

        if (autoVad && prob >= effectiveStart) {
            activeSpeechRmsEma = (0.90f * activeSpeechRmsEma + 0.10f * rms).coerceIn(0.005f, 0.5f)
            if (acousticAnalyzer.hasRealAcousticStats) {
                syllabicRateEmaHz = (0.92f * syllabicRateEmaHz + 0.08f * acousticAnalyzer.syllabicRateHz).coerceIn(1.0f, 9.0f)
            }
            if (isChant && metrics.isValidSpectrum) {
                val instSpoken = when {
                    metrics.syllabicModStd >= 0.32f &&
                        metrics.tonalPeakRatio < 0.38f &&
                        metrics.speechBandRatio >= 0.45f &&
                        metrics.spectralFlatness < 0.48f -> 1.0f
                    metrics.syllabicModStd < 0.28f ||
                        metrics.tonalPeakRatio >= 0.42f ||
                        metrics.speechBandRatio < 0.40f -> 0.0f
                    else -> 0.45f
                }
                chantSpokenScoreEma = (0.90f * chantSpokenScoreEma + 0.10f * instSpoken).coerceIn(0f, 1f)
                if (!isChantSpokenMode && chantSpokenScoreEma >= 0.62f) {
                    isChantSpokenMode = true
                } else if (isChantSpokenMode && chantSpokenScoreEma <= 0.35f) {
                    isChantSpokenMode = false
                }
            }
        }
        val isUnvoicedFricative = metrics.isValidSpectrum && metrics.zcr > 0.22f && metrics.highFreqRatio > 0.35f
        if (
            !isUnvoicedFricative &&
            prob < effectiveStart * 0.80f &&
            (prob < effectiveEnd || (rms > 1e-6f && rms < activeSpeechRmsEma * 0.36f))
        ) {
            prosodicDipFrames++
        } else {
            prosodicDipFrames = 0
        }

        if (prob >= effectiveEnd) {
            trailingSilenceFrames = 0
            utteranceActiveFrames++
            if (autoVad) {
                acousticAnalyzer.updateAmbientStats(metrics, rawProb, isSpeechActive = true)
            }
        } else {
            trailingSilenceFrames++
            utteranceIntraPauseFrames++
            if (autoVad && trailingSilenceFrames >= 2 && prob < effectiveStart * 0.85f) {
                ambientProbEma += 0.008f * (rawProb - ambientProbEma)
                if (rms > 1e-6f) {
                    ambientRmsEma += 0.008f * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics, rawProb, isSpeechActive = false)
            }
        }

        val currentCount = speechFrames.size

        // 1. Natural pause endpointing (with Auto-VAD v4.0 semantic timing + acoustic gate)
        if (trailingSilenceFrames >= hangoverFrames) {
            val dropTail = (trailingSilenceFrames - tailKeepFrames).coerceAtLeast(0)
            val endExclusive = (currentCount - dropTail).coerceAtLeast(0)
            val quality = evaluateSegmentQuality(endExclusive, effectiveEnd, minSpeechFrames, useStrictFilter, chantMode = isChant)
            if (quality.accepted) {
                if (autoVad) recordEmittedSegment(endExclusive)
                events.add(
                    SegmenterEvent.FinalSegment(
                        samples = flattenFrames(0, endExclusive),
                        reason = "pause",
                        speechConfidence = quality.confidence,
                        snrDb = quality.snrDb,
                        hasOverlapCarryover = false
                    )
                )
            } else if (autoVad && !isChant && endExclusive >= minSpeechFrames) {
                // False-alarm BGM/applause/bell burst rejected by quality gate: nudge ambient floor up immediately
                ambientProbEma = min(0.35f, ambientProbEma + 0.04f)
            }
            inSpeech = false
            trailingSilenceFrames = 0
            prosodicDipFrames = 0
            utteranceActiveFrames = 0
            utteranceIntraPauseFrames = 0
            semanticState = SemanticBoundaryState.NEUTRAL
            framesSinceLastInterim = 0
            framesSinceLastEmission = 0
            clearSpeechBuffers()
            return
        }

        // 2. Prosodic soft-split (rejects 64ms plosive dips; deferred on dangling continuation words)
        val requiredAutoDipFrames = when {
            isChant && !spokenSub -> 6
            spokenSub && sem == SemanticBoundaryState.COMPLETE_CLAUSE -> 3
            spokenSub -> 5
            sem == SemanticBoundaryState.COMPLETE_CLAUSE -> 3
            activePace == AutoVadPace.DELIBERATE -> 5
            else -> 4
        }
        val softDipTriggered = if (autoVad) {
            trailingSilenceFrames >= requiredAutoDipFrames || prosodicDipFrames >= requiredAutoDipFrames
        } else {
            trailingSilenceFrames >= softDipFrames
        }
        val softSplitAllowed = !autoVad || sem != SemanticBoundaryState.DANGLING_CONTINUATION
        if (currentCount >= softSplitFrames && softDipTriggered && softSplitAllowed) {
            val activeDip = max(trailingSilenceFrames, prosodicDipFrames)
            val dropTail = (activeDip - tailKeepFrames / 2).coerceAtLeast(0)
            val endExclusive = (currentCount - dropTail).coerceAtLeast(minSpeechFrames)
            val quality = evaluateSegmentQuality(endExclusive, effectiveEnd, minSpeechFrames, useStrictFilter, chantMode = isChant)
            if (quality.accepted) {
                if (autoVad) recordEmittedSegment(endExclusive)
                events.add(
                    SegmenterEvent.FinalSegment(
                        samples = flattenFrames(0, endExclusive),
                        reason = "soft_split",
                        speechConfidence = quality.confidence,
                        snrDb = quality.snrDb,
                        hasOverlapCarryover = false
                    )
                )
            }
            keepSuffixAsNextUtterance(endExclusive, overlapFrames = 0)
            trailingSilenceFrames = 0
            prosodicDipFrames = 0
            semanticState = SemanticBoundaryState.NEUTRAL
            framesSinceLastInterim = 0
            return
        }

        // 3. Hard-split within trailing 1.2 s window with ~288 ms overlap carryover for stitching
        if (currentCount >= hardSplitFrames) {
            val searchStart = (currentCount - hardSearchFrames).coerceAtLeast(minSpeechFrames)
            var bestIdx = currentCount - 1
            if (useStrictFilter) {
                var maxSegRms = 0.02f
                for (i in searchStart until currentCount) {
                    val prevIdx = (i - 1).coerceAtLeast(0)
                    val nextIdx = (i + 1).coerceAtMost(currentCount - 1)
                    val sr = 0.25f * speechFrameRms[prevIdx] + 0.50f * speechFrameRms[i] + 0.25f * speechFrameRms[nextIdx]
                    if (sr > maxSegRms) maxSegRms = sr
                }
                var bestScore = Float.POSITIVE_INFINITY
                for (i in searchStart until currentCount) {
                    val prevIdx = (i - 1).coerceAtLeast(0)
                    val nextIdx = (i + 1).coerceAtMost(currentCount - 1)
                    val smoothedProb =
                        0.25f * speechFrameProbs[prevIdx] +
                            0.50f * speechFrameProbs[i] +
                            0.25f * speechFrameProbs[nextIdx]
                    val smoothedRms =
                        0.25f * speechFrameRms[prevIdx] +
                            0.50f * speechFrameRms[i] +
                            0.25f * speechFrameRms[nextIdx]
                    val normRms = (smoothedRms / maxSegRms).coerceIn(0f, 1f)
                    val score = smoothedProb + 0.30f * normRms
                    if (score < bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                }
            } else {
                var bestProb = Float.POSITIVE_INFINITY
                var bestRms = Float.POSITIVE_INFINITY
                for (i in searchStart until currentCount) {
                    val p = speechFrameProbs[i]
                    val r = speechFrameRms[i]
                    if (p < bestProb - 1e-4f || (kotlin.math.abs(p - bestProb) <= 1e-4f && r < bestRms)) {
                        bestProb = p
                        bestRms = r
                        bestIdx = i
                    }
                }
            }
            val splitExclusive = (bestIdx + 1).coerceIn(minSpeechFrames, currentCount)
            val overlapFrames = if (autoVad) min(9, (splitExclusive - minSpeechFrames).coerceAtLeast(0)) else 0
            val quality = evaluateSegmentQuality(splitExclusive, effectiveEnd, minSpeechFrames, useStrictFilter, chantMode = isChant)
            if (quality.accepted) {
                if (autoVad) recordEmittedSegment(splitExclusive)
                events.add(
                    SegmenterEvent.FinalSegment(
                        samples = flattenFrames(0, splitExclusive),
                        reason = "hard_split",
                        speechConfidence = quality.confidence,
                        snrDb = quality.snrDb,
                        hasOverlapCarryover = overlapFrames > 0
                    )
                )
            }
            keepSuffixAsNextUtterance(splitExclusive, overlapFrames = overlapFrames)
            trailingSilenceFrames = 0
            prosodicDipFrames = 0
            semanticState = SemanticBoundaryState.NEUTRAL
            framesSinceLastInterim = 0
            return
        }

        // 4. Periodic interim preview snapshot (allows fast ASR ~260ms initial draft & load throttling)
        val cooldownOverride = dynamicInterimCooldownMs
        if (cfg.enableInterim && cooldownOverride >= 0) {
            val effInterimIntervalMs = when {
                cooldownOverride > 0 -> cooldownOverride
                autoVad -> max(cfg.interimIntervalMs, 950)
                else -> cfg.interimIntervalMs
            }
            val interimIntervalFrames = if (effInterimIntervalMs == cfg.interimIntervalMs) {
                cachedInterimIntervalFrames
            } else {
                max(1, (effInterimIntervalMs / frameMs).toInt())
            }
            val effMinInterimFrames = when {
                cooldownOverride in 1..400 -> max(minSpeechFrames, (260.0 / frameMs).toInt())
                cooldownOverride in 401..600 -> min(cachedMinInterimFrames, max(1, (cooldownOverride / frameMs).toInt()))
                else -> cachedMinInterimFrames
            }
            val suppressTailFrames = when {
                cooldownOverride in 1..550 -> max(1, (300.0 / frameMs).toInt())
                autoVad -> autoInterimSuppressTailFrames
                else -> manualInterimSuppressTailFrames
            }
            if (
                currentCount >= effMinInterimFrames &&
                framesSinceLastInterim >= interimIntervalFrames &&
                (hardSplitFrames - currentCount) > suppressTailFrames
            ) {
                val quality = evaluateSegmentQuality(currentCount, effectiveEnd, minSpeechFrames, useStrictFilter, chantMode = isChant)
                framesSinceLastInterim = 0
                if (quality.accepted) {
                    events.add(SegmenterEvent.InterimSnapshot(flattenFrames(0, currentCount), prob))
                }
            }
        }
    }

    fun flush(): SegmenterEvent.FinalSegment? {
        val cfg = config
        val isChant = cfg.autoVadProfile == AutoVadProfile.CHANT
        val effAutoVad = cfg.autoVadEnabled || isChant
        val minSpeechFrames = max(1, (cfg.minSpeechMs / frameMs).toInt())
        val useStrictFilter = cfg.enableStrictVadFilter || effAutoVad
        val result = if (inSpeech && speechFrames.size >= minSpeechFrames) {
            val effEnd = when {
                isChant -> CHANT_END_THRESHOLD
                effAutoVad -> resolveAutoEndThreshold(resolveAutoStartThreshold(acousticAnalyzer.classifyRegime(ambientProbEma, ambientRmsEma)))
                else -> cfg.endThreshold
            }
            val quality = evaluateSegmentQuality(speechFrames.size, effEnd, minSpeechFrames, useStrictFilter, chantMode = isChant)
            if (quality.accepted) {
                SegmenterEvent.FinalSegment(
                    samples = flattenFrames(0, speechFrames.size),
                    reason = "flush",
                    speechConfidence = quality.confidence,
                    snrDb = quality.snrDb
                )
            } else {
                null
            }
        } else {
            null
        }
        reset()
        return result
    }

    private fun keepSuffixAsNextUtterance(splitExclusive: Int, overlapFrames: Int = 0) {
        val keepFrom = (splitExclusive - overlapFrames.coerceAtLeast(0)).coerceAtLeast(0)
        if (keepFrom >= speechFrames.size) {
            clearSpeechBuffers()
            inSpeech = false
            return
        }
        val remainingFrames = ArrayList(speechFrames.subList(keepFrom, speechFrames.size))
        val remainingProbs = ArrayList(speechFrameProbs.subList(keepFrom, speechFrameProbs.size))
        val remainingRms = ArrayList(speechFrameRms.subList(keepFrom, speechFrameRms.size))
        val remainingFlat = ArrayList(speechFrameFlatness.subList(keepFrom, speechFrameFlatness.size))
        val remainingTonal = ArrayList(speechFrameTonal.subList(keepFrom, speechFrameTonal.size))
        val remainingSnr = ArrayList(speechFrameSnr.subList(keepFrom, speechFrameSnr.size))
        val remainingSpeechBand = ArrayList(speechFrameSpeechBand.subList(keepFrom, speechFrameSpeechBand.size))
        val remainingValid = ArrayList(speechFrameValidSpec.subList(keepFrom, speechFrameValidSpec.size))
        clearSpeechBuffers()
        speechFrames.addAll(remainingFrames)
        speechFrameProbs.addAll(remainingProbs)
        speechFrameRms.addAll(remainingRms)
        speechFrameFlatness.addAll(remainingFlat)
        speechFrameTonal.addAll(remainingTonal)
        speechFrameSnr.addAll(remainingSnr)
        speechFrameSpeechBand.addAll(remainingSpeechBand)
        speechFrameValidSpec.addAll(remainingValid)
        inSpeech = true
    }

    private fun flattenFrames(fromIdx: Int, toExclusive: Int): FloatArray {
        val frameCount = (toExclusive - fromIdx).coerceAtLeast(0)
        val out = FloatArray(frameCount * frameSamples)
        var dst = 0
        for (i in fromIdx until toExclusive) {
            val f = speechFrames[i]
            System.arraycopy(f, 0, out, dst, f.size)
            dst += f.size
        }
        return out
    }

    private fun clearSpeechBuffers() {
        speechFrames.clear()
        speechFrameProbs.clear()
        speechFrameRms.clear()
        speechFrameFlatness.clear()
        speechFrameTonal.clear()
        speechFrameSnr.clear()
        speechFrameSpeechBand.clear()
        speechFrameValidSpec.clear()
    }

    companion object {
        const val CHANT_START_THRESHOLD = 0.42f
        const val CHANT_END_THRESHOLD = 0.25f
        const val CHANT_HANGOVER_MS = 850
        const val CHANT_SOFT_SPLIT_MS = 4_500
        const val CHANT_HARD_SPLIT_MS = 8_000
        const val CHANT_SPOKEN_HANGOVER_MS = 440
        const val CHANT_SPOKEN_SOFT_SPLIT_MS = 2_800
        const val CHANT_SPOKEN_HARD_SPLIT_MS = 5_200
    }
}
