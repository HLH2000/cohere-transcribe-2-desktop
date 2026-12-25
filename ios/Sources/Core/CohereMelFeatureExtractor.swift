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
    private let melStartBin: [Int]
    private let melEndBin: [Int]
    private let melFlatOffset: [Int]
    private let melFlatWeights: [Double]
    private let bitReverse: [Int]
    private let twiddleCos: [Double]
    private let twiddleSin: [Double]

    private var scratchPreemph: [Float] = []
    private var scratchLogMel: [Double] = []
    private var scratchRe: [Double]
    private var scratchIm: [Double]
    private var scratchPower: [Double]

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
        self.scratchRe = Array(repeating: 0.0, count: nFft)
        self.scratchIm = Array(repeating: 0.0, count: nFft)
        self.scratchPower = Array(repeating: 0.0, count: nFft / 2 + 1)

        self.window = (0..<winLength).map { n in
            0.5 * (1.0 - cos(2.0 * Double.pi * Double(n) / Double(winLength - 1)))
        }

        let filters = Self.buildSlaneyMelFilterbank(
            numMels: numMelBins,
            numFreqs: numFreqBins,
            minFreq: 0.0,
            maxFreq: Double(sampleRate) / 2.0
        )

        var starts = Array(repeating: 0, count: numMelBins)
        var ends = Array(repeating: 0, count: numMelBins)
        var offsets = Array(repeating: 0, count: numMelBins)
        var flatWeights: [Double] = []
        flatWeights.reserveCapacity(numMelBins * 6)
        for m in 0..<numMelBins {
            let row = filters[m]
            var start = -1
            var end = -1
            for k in 0..<numFreqBins where row[k] > 0.0 {
                if start == -1 { start = k }
                end = k + 1
            }
            let s = (start == -1) ? 0 : start
            let e = (end == -1) ? 0 : end
            starts[m] = s
            ends[m] = e
            offsets[m] = flatWeights.count
            if e > s {
                for k in s..<e {
                    flatWeights.append(row[k])
                }
            }
        }
        self.melStartBin = starts
        self.melEndBin = ends
        self.melFlatOffset = offsets
        self.melFlatWeights = flatWeights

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

        let audioLen = rawAudio.count
        if scratchPreemph.count < audioLen {
            scratchPreemph = Array(repeating: Float(0), count: audioLen)
        }
        scratchPreemph[0] = rawAudio[0]
        if preemphasis != 0 {
            let coeff = preemphasis
            for i in 1..<audioLen {
                scratchPreemph[i] = rawAudio[i] - coeff * rawAudio[i - 1]
            }
        } else {
            for i in 1..<audioLen {
                scratchPreemph[i] = rawAudio[i]
            }
        }

        let totalMelSize = numMelBins * numFrames
        if scratchLogMel.count < totalMelSize {
            scratchLogMel = Array(repeating: 0.0, count: totalMelSize)
        }

        for t in 0..<numFrames {
            for i in 0..<nFft {
                scratchRe[i] = 0.0
                scratchIm[i] = 0.0
            }

            let baseSrc = t * hopLength - padWidth + winOffset
            if baseSrc >= 0 && baseSrc + winLength <= audioLen {
                for n in 0..<winLength {
                    scratchRe[winOffset + n] = Double(scratchPreemph[baseSrc + n]) * window[n]
                }
            } else {
                for n in 0..<winLength {
                    let srcIdx = baseSrc + n
                    if srcIdx >= 0 && srcIdx < audioLen {
                        scratchRe[winOffset + n] = Double(scratchPreemph[srcIdx]) * window[n]
                    }
                }
            }

            fftInPlace(&scratchRe, &scratchIm)

            for k in 0..<numFreqBins {
                let r = scratchRe[k]
                let imag = scratchIm[k]
                scratchPower[k] = r * r + imag * imag
            }

            for m in 0..<numMelBins {
                let kStart = melStartBin[m]
                let kEnd = melEndBin[m]
                var wIdx = melFlatOffset[m]
                var energy = 0.0
                var k = kStart
                while k < kEnd {
                    energy += melFlatWeights[wIdx] * scratchPower[k]
                    wIdx += 1
                    k += 1
                }
                scratchLogMel[m * numFrames + t] = log(energy + logZeroGuard)
            }
        }

        var out = Array(repeating: Float(0), count: totalMelSize)
        var absMax: Float = 0.0
        let denom = Double(numFrames - 1)

        for m in 0..<numMelBins {
            let rowOffset = m * numFrames
            let f0 = scratchLogMel[rowOffset]
            var deltaSum = 0.0
            for t in 0..<numFrames {
                deltaSum += scratchLogMel[rowOffset + t] - f0
            }
            let mean = f0 + deltaSum / Double(numFrames)

            var varSum = 0.0
            for t in 0..<numFrames {
                let diff = scratchLogMel[rowOffset + t] - mean
                varSum += diff * diff
            }
            let invStd = 1.0 / (sqrt(varSum / denom) + normEpsilon)

            for t in 0..<numFrames {
                let v = Float((scratchLogMel[rowOffset + t] - mean) * invStd)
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
