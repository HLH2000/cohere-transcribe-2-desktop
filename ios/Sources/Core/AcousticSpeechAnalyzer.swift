import Foundation

/// Online acoustic environment regime classified from ambient spectral features,
/// SNR dynamics, and Silero posterior statistics.
public enum AutoVadRegime: String, Equatable, Sendable {
    case studioClean
    case bgmMusic
    case reverbCrowd
    case dynamicNoisy
}

public struct FrameAcousticMetrics: Equatable, Sendable {
    public let rms: Float
    public let zcr: Float
    public let speechBandRatio: Float
    public let spectralFlatness: Float
    public let tonalPeakRatio: Float
    public let highFreqRatio: Float
    public let syllabicModStd: Float
    public let snrDb: Float
    public let isValidSpectrum: Bool
}

/// Zero-allocation 512-point Hann-windowed radix-2 FFT acoustic feature analyzer with
/// dual-timescale Minimum-Statistics noise floor tracking and Bayesian log-odds fusion.
/// Mirrors `AcousticSpeechAnalyzer.kt`.
public final class AcousticSpeechAnalyzer {
    private static let modRingSize = 16
    private static let subWinCount = 4
    private static let subWinFrames = 25
    private static let initialNoiseRms: Float = 0.004
    private static let minNoiseRmsFloor: Float = 0.0012

    private let sampleRate: Int
    private let frameSamples: Int
    private let fftSize = 512
    private let halfBins = 256
    private let acStartBin = 2
    private let speechLowBin: Int
    private let speechHighBin: Int
    private let sfmLowBin: Int
    private let sfmHighBin: Int
    private let highFreqStartBin: Int

    private let hann: [Double]
    private let bitReverse: [Int]
    private let twiddleCos: [Double]
    private let twiddleSin: [Double]

    private var re: [Double]
    private var im: [Double]
    private var power: [Double]

    private var modRing: [Float]
    private var modIdx = 0
    private var modCount = 0

    private var subWinMins: [Float]
    private var currentSubWinMin: Float = .greatestFiniteMagnitude
    private var currentSubWinFrames = 0
    private var subWinIdx = 0
    private var hasSeededNoiseFloor = false

    public private(set) var noiseRmsFloor: Float = AcousticSpeechAnalyzer.initialNoiseRms
    public private(set) var noiseProbFloor: Float = 0.05
    public private(set) var ambientFlatnessEma: Float = 0.22
    public private(set) var ambientSpeechBandEma: Float = 0.62
    public private(set) var peakSpeechRmsEma: Float = 0.06
    public private(set) var syllabicRateHz: Float = 4.0
    public private(set) var hasRealAcousticStats: Bool = false

    public init(sampleRate: Int = 16_000, frameSamples: Int = 512) {
        self.sampleRate = sampleRate
        self.frameSamples = frameSamples
        let binHz = Double(sampleRate) / 512.0
        self.speechLowBin = max(2, Int(300.0 / binHz))
        self.speechHighBin = min(255, Int(3400.0 / binHz))
        self.sfmLowBin = max(2, Int(250.0 / binHz))
        self.sfmHighBin = min(255, Int(6000.0 / binHz))
        self.highFreqStartBin = max(self.speechHighBin + 1, Int(3800.0 / binHz))

        self.hann = (0..<512).map { n in
            0.5 * (1.0 - cos(2.0 * Double.pi * Double(n) / 511.0))
        }
        var rev = Array(repeating: 0, count: 512)
        for i in 0..<512 {
            var x = i
            var r = 0
            for _ in 0..<9 {
                r = (r << 1) | (x & 1)
                x >>= 1
            }
            rev[i] = r
        }
        self.bitReverse = rev
        self.twiddleCos = (0..<256).map { k in cos(-2.0 * Double.pi * Double(k) / 512.0) }
        self.twiddleSin = (0..<256).map { k in sin(-2.0 * Double.pi * Double(k) / 512.0) }

        self.re = Array(repeating: 0.0, count: 512)
        self.im = Array(repeating: 0.0, count: 512)
        self.power = Array(repeating: 0.0, count: 257)
        self.modRing = Array(repeating: 0.0, count: Self.modRingSize)
        self.subWinMins = Array(repeating: Self.initialNoiseRms, count: Self.subWinCount)
    }

    public func reset() {
        for i in 0..<modRing.count { modRing[i] = 0 }
        modIdx = 0
        modCount = 0
        for i in 0..<subWinMins.count { subWinMins[i] = Self.initialNoiseRms }
        currentSubWinMin = .greatestFiniteMagnitude
        currentSubWinFrames = 0
        subWinIdx = 0
        hasSeededNoiseFloor = false
        noiseRmsFloor = Self.initialNoiseRms
        noiseProbFloor = 0.05
        ambientFlatnessEma = 0.22
        ambientSpeechBandEma = 0.62
        peakSpeechRmsEma = 0.06
        syllabicRateHz = 4.0
        hasRealAcousticStats = false
    }

    public func analyzeFrame(_ frame: [Float], length: Int? = nil, rms: Float) -> FrameAcousticMetrics {
        let len = min(length ?? frame.count, frame.count)
        guard len > 0 && rms >= 1e-6 else {
            return FrameAcousticMetrics(
                rms: rms,
                zcr: 0,
                speechBandRatio: 0,
                spectralFlatness: 0,
                tonalPeakRatio: 0,
                highFreqRatio: 0,
                syllabicModStd: 0,
                snrDb: -40,
                isValidSpectrum: false
            )
        }

        var crossings = 0
        var prev = frame[0]
        for i in 1..<len {
            let cur = frame[i]
            if (cur >= 0 && prev < 0) || (cur < 0 && prev >= 0) {
                crossings += 1
            }
            prev = cur
        }
        let zcr = len > 1 ? Float(crossings) / Float(len - 1) : 0

        let copyLen = min(len, fftSize)
        for i in 0..<copyLen {
            re[i] = Double(frame[i]) * hann[i]
            im[i] = 0.0
        }
        if copyLen < fftSize {
            for i in copyLen..<fftSize {
                re[i] = 0.0
                im[i] = 0.0
            }
        }

        fftInPlace()

        for k in 0...halfBins {
            let rv = re[k]
            let iv = im[k]
            power[k] = rv * rv + iv * iv
        }

        var totalAcPower = 0.0
        var speechPower = 0.0
        var highPower = 0.0
        var sfmLogSum = 0.0
        var sfmLinSum = 0.0
        var sfmCount = 0
        var maxThreeBinPower = 0.0

        let acEndBin = halfBins - 2
        for k in acStartBin...acEndBin {
            let p = power[k]
            totalAcPower += p
            if k >= speechLowBin && k <= speechHighBin { speechPower += p }
            if k >= highFreqStartBin { highPower += p }
            if k >= sfmLowBin && k <= sfmHighBin {
                sfmLogSum += log(p + 1e-12)
                sfmLinSum += p + 1e-12
                sfmCount += 1
            }
            if k < acEndBin {
                let threeBin = power[k - 1] + p + power[k + 1]
                if threeBin > maxThreeBinPower { maxThreeBinPower = threeBin }
            }
        }

        let minAcExpected = Double(rms) * Double(rms) * Double(fftSize) * Double(copyLen) * 0.01
        let isValidSpectrum = totalAcPower > minAcExpected && totalAcPower > 1e-9

        let speechBandRatio: Float
        let highFreqRatio: Float
        let tonalPeakRatio: Float
        let spectralFlatness: Float
        if isValidSpectrum {
            speechBandRatio = min(1, max(0, Float(speechPower / totalAcPower)))
            highFreqRatio = min(1, max(0, Float(highPower / totalAcPower)))
            tonalPeakRatio = min(1, max(0, Float(maxThreeBinPower / totalAcPower)))
            if sfmCount > 0 && sfmLinSum > 0.0 {
                let geom = exp(sfmLogSum / Double(sfmCount))
                let arith = sfmLinSum / Double(sfmCount)
                spectralFlatness = min(1, max(0, Float(geom / arith)))
            } else {
                spectralFlatness = 0
            }
            hasRealAcousticStats = true
        } else {
            speechBandRatio = 0
            highFreqRatio = 0
            tonalPeakRatio = 0
            spectralFlatness = 0
        }

        let speechLogE = Float(log(max(speechPower, 1e-10)))
        modRing[modIdx] = speechLogE
        modIdx = (modIdx + 1) % Self.modRingSize
        if modCount < Self.modRingSize { modCount += 1 }

        var syllabicModStd: Float = 0
        if modCount >= 6 {
            var sum = 0.0
            for i in 0..<modCount { sum += Double(modRing[i]) }
            let mean = sum / Double(modCount)
            var varSum = 0.0
            for i in 0..<modCount {
                let d = Double(modRing[i]) - mean
                varSum += d * d
            }
            syllabicModStd = Float(sqrt(varSum / Double(modCount)))

            // Count chronological syllabic modulation peaks above mean + 0.35 * std (>= 3-frame / ~96 ms spacing)
            if isValidSpectrum && modCount >= 10 && syllabicModStd > 0.25 {
                let threshold = mean + 0.35 * Double(syllabicModStd)
                let startChron = (modCount == Self.modRingSize) ? modIdx : 0
                var peaks = 0
                var lastPeakPos = -4
                for k in 1..<(modCount - 1) {
                    let prevV = Double(modRing[(startChron + k - 1) % Self.modRingSize])
                    let curV = Double(modRing[(startChron + k) % Self.modRingSize])
                    let nextV = Double(modRing[(startChron + k + 1) % Self.modRingSize])
                    if curV >= threshold && curV >= prevV && curV > nextV && (k - lastPeakPos) >= 3 {
                        peaks += 1
                        lastPeakPos = k
                    }
                }
                let windowSec = Double((modCount - 2) * frameSamples) / Double(sampleRate)
                if windowSec > 0.15 && peaks > 0 {
                    let instRate = min(9.0, max(1.0, Float(Double(peaks) / windowSec)))
                    syllabicRateHz = min(9.0, max(1.0, 0.85 * syllabicRateHz + 0.15 * instRate))
                }
            }
        }

        let effFloor = max(noiseRmsFloor, Self.minNoiseRmsFloor)
        let rawSnr = Float(20.0 * log10((Double(rms) + 1e-6) / (Double(effFloor) + 1e-6)))
        let snrDb = min(60, max(-40, rawSnr))

        return FrameAcousticMetrics(
            rms: rms,
            zcr: zcr,
            speechBandRatio: speechBandRatio,
            spectralFlatness: spectralFlatness,
            tonalPeakRatio: tonalPeakRatio,
            highFreqRatio: highFreqRatio,
            syllabicModStd: syllabicModStd,
            snrDb: snrDb,
            isValidSpectrum: isValidSpectrum
        )
    }

    public func updateAmbientStats(
        metrics: FrameAcousticMetrics,
        rawSileroProb: Float,
        isSpeechActive: Bool
    ) {
        if !isSpeechActive {
            if metrics.rms > 1e-6 {
                if !hasSeededNoiseFloor {
                    noiseRmsFloor = min(0.25, max(Self.minNoiseRmsFloor, metrics.rms))
                    for i in 0..<subWinMins.count { subWinMins[i] = noiseRmsFloor }
                    hasSeededNoiseFloor = true
                }
                if metrics.rms < currentSubWinMin { currentSubWinMin = metrics.rms }
                currentSubWinFrames += 1
                if currentSubWinFrames >= Self.subWinFrames {
                    subWinMins[subWinIdx] = currentSubWinMin
                    subWinIdx = (subWinIdx + 1) % Self.subWinCount
                    currentSubWinMin = .greatestFiniteMagnitude
                    currentSubWinFrames = 0
                }
                var minAcross = currentSubWinMin
                for m in subWinMins where m < minAcross { minAcross = m }
                let targetFloor = min(0.25, max(Self.minNoiseRmsFloor, minAcross))
                let alpha: Float = metrics.rms < noiseRmsFloor ? 0.12 : 0.025
                noiseRmsFloor = min(0.25, max(Self.minNoiseRmsFloor, noiseRmsFloor + alpha * (targetFloor - noiseRmsFloor)))
            }
            noiseProbFloor = min(0.6, max(0, noiseProbFloor + 0.025 * (rawSileroProb - noiseProbFloor)))
            if metrics.isValidSpectrum {
                ambientFlatnessEma += 0.04 * (metrics.spectralFlatness - ambientFlatnessEma)
                ambientSpeechBandEma += 0.04 * (metrics.speechBandRatio - ambientSpeechBandEma)
            }
        } else if metrics.rms > peakSpeechRmsEma * 0.4 {
            let alpha: Float = metrics.rms > peakSpeechRmsEma ? 0.08 : 0.01
            peakSpeechRmsEma = min(0.9, max(0.01, peakSpeechRmsEma + alpha * (metrics.rms - peakSpeechRmsEma)))
        }
    }

    public func fuseSpeechProbability(
        sileroProb: Float,
        metrics: FrameAcousticMetrics,
        autoVadEnabled: Bool,
        chantMode: Bool = false
    ) -> Float {
        if chantMode {
            if modCount >= 8 && metrics.isValidSpectrum && metrics.syllabicModStd < 0.12 && metrics.tonalPeakRatio > 0.55 {
                return min(1, max(0, sileroProb * 0.18))
            }
            if metrics.isValidSpectrum && ((metrics.spectralFlatness > 0.46 && metrics.highFreqRatio > 0.28) || metrics.spectralFlatness > 0.58) {
                return min(1, max(0, sileroProb * 0.22))
            }
            return min(1, max(0, sileroProb))
        }
        guard autoVadEnabled && metrics.isValidSpectrum else {
            return min(1, max(0, sileroProb))
        }
        let p = min(0.999, max(0.001, sileroProb))
        let l0 = log(p / (1 - p))
        var deltaL: Float = 0

        let highConfEase: Float = sileroProb > 0.88 ? min(1, max(0.25, (1 - sileroProb) / 0.12)) : 1.0

        if (metrics.spectralFlatness > 0.50 && metrics.highFreqRatio > 0.28) || metrics.spectralFlatness > 0.60 {
            deltaL -= 1.80 * highConfEase
        }
        if metrics.tonalPeakRatio > 0.66 && metrics.syllabicModStd < 0.38 {
            deltaL -= 1.80 * highConfEase
        }
        if noiseRmsFloor > 0.009 && metrics.snrDb < 2.5 && metrics.speechBandRatio < 0.56 && metrics.syllabicModStd < 0.34 {
            deltaL -= 1.35 * highConfEase
        }
        // 3b. Sudden out-of-band / bass-heavy music, rock trailer, or wind rumble (even when SNR is temporarily high)
        if metrics.speechBandRatio < 0.20 || (metrics.speechBandRatio < 0.36 && metrics.syllabicModStd < 0.38) {
            deltaL -= 1.45 * highConfEase
        }
        // 4. Quiet off-mic & gravelly elderly soft speech rescue (AP press conference Q&A, Miyazaki/Kitano interviews)
        if metrics.rms >= 0.0035 && metrics.rms <= 0.032 &&
            metrics.snrDb >= 3.5 &&
            metrics.speechBandRatio >= 0.46 &&
            metrics.spectralFlatness <= 0.40 &&
            metrics.tonalPeakRatio < 0.65 &&
            sileroProb >= 0.26 {
            deltaL += 0.50
        }

        let fusedLogit = min(10, max(-10, l0 + min(0.5, max(-2.2, deltaL))))
        return min(1, max(0, 1 / (1 + exp(-fusedLogit))))
    }

    public func classifyRegime(ambientProbEma: Float, ambientRmsEma: Float) -> AutoVadRegime {
        guard hasRealAcousticStats else {
            if ambientProbEma >= 0.18 { return .bgmMusic }
            if ambientProbEma >= 0.09 || ambientRmsEma > 0.015 { return .dynamicNoisy }
            return .studioClean
        }
        let dynamicRangeDb = 20.0 * log10((Double(peakSpeechRmsEma) + 1e-5) / (Double(max(noiseRmsFloor, Self.minNoiseRmsFloor)) + 1e-5))
        if ambientFlatnessEma >= 0.42 && (ambientRmsEma >= 0.008 || ambientProbEma >= 0.10) {
            return .reverbCrowd
        }
        if ambientProbEma >= 0.16 || (noiseRmsFloor >= 0.010 && ambientSpeechBandEma < 0.58) {
            return .bgmMusic
        }
        if dynamicRangeDb >= 24.0 && noiseRmsFloor >= 0.0035 {
            return .dynamicNoisy
        }
        if ambientProbEma >= 0.10 || ambientRmsEma >= 0.012 {
            return .dynamicNoisy
        }
        return .studioClean
    }

    private func fftInPlace() {
        let n = fftSize
        for i in 0..<n {
            let j = bitReverse[i]
            if j > i {
                re.swapAt(i, j)
                im.swapAt(i, j)
            }
        }
        var len = 2
        while len <= n {
            let half = len >> 1
            let step = n / len
            var start = 0
            while start < n {
                var twIdx = 0
                for k in 0..<half {
                    let wr = twiddleCos[twIdx]
                    let wi = twiddleSin[twIdx]
                    let even = start + k
                    let odd = even + half
                    let tr = wr * re[odd] - wi * im[odd]
                    let ti = wr * im[odd] + wi * re[odd]
                    re[odd] = re[even] - tr
                    im[odd] = im[even] - ti
                    re[even] += tr
                    im[even] += ti
                    twIdx += step
                }
                start += len
            }
            len <<= 1
        }
    }

    public static func validateSpeechSegment(
        validSpecFrames: Int,
        meanFlatness: Float,
        meanTonal: Float,
        maxSnrDb: Float,
        peakFusedProb: Float,
        meanActiveFusedProb: Float,
        meanSpeechBand: Float = 1.0,
        chantMode: Bool = false
    ) -> Bool {
        if validSpecFrames < 3 { return true }
        if chantMode {
            if meanSpeechBand < 0.14 { return false }
            if meanFlatness > 0.56 { return false }
            if meanFlatness > 0.48 && peakFusedProb < 0.86 { return false }
            if meanTonal > 0.85 && peakFusedProb < 0.40 { return false }
            return true
        }
        if meanSpeechBand < 0.20 { return false }
        if meanFlatness > 0.55 && peakFusedProb < 0.84 { return false }
        if meanTonal > 0.66 && peakFusedProb < 0.92 { return false }
        if meanSpeechBand < 0.34 && peakFusedProb < 0.93 { return false }
        if maxSnrDb < 2.2 && meanActiveFusedProb < 0.72 { return false }
        return true
    }
}
