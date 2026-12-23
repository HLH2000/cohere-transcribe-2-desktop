import Foundation

/// Output of `CohereMelFeatureExtractor`: normalized log-mel spectrogram in `[1, 128, numFrames]`
/// channel-major layout, matching Cohere Transcribe 2.0's encoder input tensor `mel`.
public struct MelFeatures: Equatable, Sendable {
    public let data: [Float]
    public let numMels: Int
    public let numFrames: Int
    public let hasSignal: Bool

    public init(data: [Float], numMels: Int, numFrames: Int, hasSignal: Bool) {
        self.data = data
        self.numMels = numMels
        self.numFrames = numFrames
        self.hasSignal = hasSignal
    }
}

/// Exact NeMo/librosa 128-bin log-mel feature extractor for Cohere Transcribe 2.0.
/// Mirrors `CohereMelFeatureExtractor.kt` bit-for-bit.
public final class CohereMelFeatureExtractor {
    public static let silenceFeatureAbsMax: Float = 1.0
    public static let rawSilenceRmsThreshold: Double = 1e-4

    private static let minLogHz: Double = 1000.0
    private static let fSp: Double = 200.0 / 3.0
    private static let minLogMel: Double = 15.0
    private static let logStep: Double = log(6.4) / 27.0

    public let sampleRate: Int
    public let nFft: Int
    public let winLength: Int
    public let hopLength: Int
    public let numMelBins: Int
    public let preemphasis: Float

    private let numFreqBins: Int
    private let padWidth: Int
    private let winOffset: Int
    private let logZeroGuard: Double = 1.0 / 16_777_216.0 // 2^-24
    private let normEpsilon: Double = 1e-5

    private let window: [Double]
    private let melFilters: [[Double]]
    private let melStartBin: [Int]
    private let melEndBin: [Int]
    private let bitReverse: [Int]
    private let twiddleCos: [Double]
    private let twiddleSin: [Double]

    public init(
        sampleRate: Int = 16_000,
        nFft: Int = 512,
        winLength: Int = 400,
        hopLength: Int = 160,
        numMelBins: Int = 128,
        preemphasis: Float = 0.97
    ) {
        precondition(nFft > 0 && (nFft & (nFft - 1)) == 0, "nFft must be a power of 2")
        precondition(winLength <= nFft, "winLength must be <= nFft")
        self.sampleRate = sampleRate
        self.nFft = nFft
        self.winLength = winLength
        self.hopLength = hopLength
        self.numMelBins = numMelBins
        self.preemphasis = preemphasis
        self.numFreqBins = nFft / 2 + 1
        self.padWidth = nFft / 2
        self.winOffset = (nFft - winLength) / 2

        self.window = (0..<winLength).map { n in
            0.5 * (1.0 - cos(2.0 * Double.pi * Double(n) / Double(winLength - 1)))
        }

        let filters = Self.buildSlaneyMelFilterbank(
            numMels: numMelBins,
            numFreqs: numFreqBins,
            minFreq: 0.0,
            maxFreq: Double(sampleRate) / 2.0
        )
        self.melFilters = filters

        var starts = Array(repeating: 0, count: numMelBins)
        var ends = Array(repeating: 0, count: numMelBins)
        for m in 0..<numMelBins {
            let row = filters[m]
            var start = -1
            var end = -1
            for k in 0..<numFreqBins where row[k] > 0.0 {
                if start == -1 { start = k }
                end = k + 1
            }
            starts[m] = (start == -1) ? 0 : start
            ends[m] = (end == -1) ? 0 : end
        }
        self.melStartBin = starts
        self.melEndBin = ends

        let logN = nFft.trailingZeroBitCount
        var rev = Array(repeating: 0, count: nFft)
        for i in 0..<nFft {
            var x = i
            var r = 0
            for _ in 0..<logN {
                r = (r << 1) | (x & 1)
                x >>= 1
            }
            rev[i] = r
        }
        self.bitReverse = rev

        var cosT = Array(repeating: 0.0, count: nFft / 2)
        var sinT = Array(repeating: 0.0, count: nFft / 2)
        for k in 0..<(nFft / 2) {
            let angle = -2.0 * Double.pi * Double(k) / Double(nFft)
            cosT[k] = cos(angle)
            sinT[k] = sin(angle)
        }
        self.twiddleCos = cosT
        self.twiddleSin = sinT
    }

    public func extract(_ rawAudio: [Float]) -> MelFeatures {
        let numFrames = rawAudio.count / hopLength
        if numFrames < 2 {
            return MelFeatures(data: [], numMels: numMelBins, numFrames: 0, hasSignal: false)
        }

        var rawSumSq = 0.0
        for s in rawAudio {
            let d = Double(s)
            rawSumSq += d * d
        }
        let rawRms = sqrt(rawSumSq / Double(rawAudio.count))
        if rawRms < Self.rawSilenceRmsThreshold {
            return MelFeatures(
                data: Array(repeating: 0, count: numMelBins * numFrames),
                numMels: numMelBins,
                numFrames: numFrames,
                hasSignal: false
            )
        }

        var preemph = Array(repeating: Float(0), count: rawAudio.count)
        preemph[0] = rawAudio[0]
        if preemphasis != 0 {
            for i in 1..<rawAudio.count {
                preemph[i] = rawAudio[i] - preemphasis * rawAudio[i - 1]
            }
        } else {
            preemph = rawAudio
        }

        var logMel = Array(repeating: 0.0, count: numMelBins * numFrames)
        var re = Array(repeating: 0.0, count: nFft)
        var im = Array(repeating: 0.0, count: nFft)
        var power = Array(repeating: 0.0, count: numFreqBins)

        for t in 0..<numFrames {
            for i in 0..<nFft {
                re[i] = 0.0
                im[i] = 0.0
            }

            let frameStart = t * hopLength - padWidth
            for n in 0..<winLength {
                let srcIdx = frameStart + winOffset + n
                if srcIdx >= 0 && srcIdx < preemph.count {
                    re[winOffset + n] = Double(preemph[srcIdx]) * window[n]
                }
            }

            fftInPlace(&re, &im)

            for k in 0..<numFreqBins {
                let r = re[k]
                let imag = im[k]
                power[k] = r * r + imag * imag
            }

            for m in 0..<numMelBins {
                let row = melFilters[m]
                let kStart = melStartBin[m]
                let kEnd = melEndBin[m]
                var energy = 0.0
                for k in kStart..<kEnd {
                    energy += row[k] * power[k]
                }
                logMel[m * numFrames + t] = log(energy + logZeroGuard)
            }
        }

        var out = Array(repeating: Float(0), count: numMelBins * numFrames)
        var absMax: Float = 0.0
        let denom = Double(numFrames - 1)

        for m in 0..<numMelBins {
            let rowOffset = m * numFrames
            let f0 = logMel[rowOffset]
            var deltaSum = 0.0
            for t in 0..<numFrames {
                deltaSum += logMel[rowOffset + t] - f0
            }
            let mean = f0 + deltaSum / Double(numFrames)

            var varSum = 0.0
            for t in 0..<numFrames {
                let diff = logMel[rowOffset + t] - mean
                varSum += diff * diff
            }
            let invStd = 1.0 / (sqrt(varSum / denom) + normEpsilon)

            for t in 0..<numFrames {
                let v = Float((logMel[rowOffset + t] - mean) * invStd)
                out[rowOffset + t] = v
                let a = abs(v)
                if a > absMax { absMax = a }
            }
        }

        let hasSignal = absMax > Self.silenceFeatureAbsMax
        return MelFeatures(data: out, numMels: numMelBins, numFrames: numFrames, hasSignal: hasSignal)
    }

    private func fftInPlace(_ re: inout [Double], _ im: inout [Double]) {
        let n = nFft
        for i in 0..<n {
            let j = bitReverse[i]
            if j > i {
                let tmpR = re[i]
                re[i] = re[j]
                re[j] = tmpR
                let tmpI = im[i]
                im[i] = im[j]
                im[j] = tmpI
            }
        }

        var len = 2
        while len <= n {
            let halfLen = len >> 1
            let step = n / len
            var i = 0
            while i < n {
                var twIdx = 0
                for j in 0..<halfLen {
                    let wr = twiddleCos[twIdx]
                    let wi = twiddleSin[twIdx]
                    let u = i + j
                    let v = u + halfLen
                    let tr = re[v] * wr - im[v] * wi
                    let ti = re[v] * wi + im[v] * wr
                    re[v] = re[u] - tr
                    im[v] = im[u] - ti
                    re[u] += tr
                    im[u] += ti
                    twIdx += step
                }
                i += len
            }
            len <<= 1
        }
    }

    private static func hzToMelSlaney(_ freq: Double) -> Double {
        if freq >= minLogHz {
            return minLogMel + log(freq / minLogHz) / logStep
        } else {
            return freq / fSp
        }
    }

    private static func melToHzSlaney(_ mel: Double) -> Double {
        if mel >= minLogMel {
            return minLogHz * exp((mel - minLogMel) * logStep)
        } else {
            return mel * fSp
        }
    }

    public static func buildSlaneyMelFilterbank(
        numMels: Int,
        numFreqs: Int,
        minFreq: Double,
        maxFreq: Double
    ) -> [[Double]] {
        let melMin = hzToMelSlaney(minFreq)
        let melMax = hzToMelSlaney(maxFreq)
        let numPoints = numMels + 2
        let filterFreqs = (0..<numPoints).map { i -> Double in
            let mel = melMin + (melMax - melMin) * Double(i) / Double(numPoints - 1)
            return melToHzSlaney(mel)
        }
        let fftFreqs = (0..<numFreqs).map { k -> Double in
            maxFreq * Double(k) / Double(numFreqs - 1)
        }

        return (0..<numMels).map { m in
            let fLeft = filterFreqs[m]
            let fCenter = filterFreqs[m + 1]
            let fRight = filterFreqs[m + 2]
            let downDenom = fCenter - fLeft
            let upDenom = fRight - fCenter
            let enorm = 2.0 / (fRight - fLeft)
            return (0..<numFreqs).map { k in
                let f = fftFreqs[k]
                let lower = (f - fLeft) / downDenom
                let upper = (fRight - f) / upDenom
                return max(0.0, min(lower, upper)) * enorm
            }
        }
    }
}
