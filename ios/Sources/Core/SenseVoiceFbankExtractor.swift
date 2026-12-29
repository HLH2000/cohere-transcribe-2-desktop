import Foundation

/// Extracted LFR-stacked, CMVN-normalized 560-dim Kaldi fbank features for SenseVoice-Small ONNX.
public struct SenseVoiceFeatures: Equatable, Sendable {
    public let data: [Float]
    public let numFrames: Int
    public let featureDim: Int

    public init(data: [Float], numFrames: Int, featureDim: Int) {
        self.data = data
        self.numFrames = numFrames
        self.featureDim = featureDim
    }
}

/// Pure-Swift Kaldi 80-dim fbank + LFR(7, 6) + CMVN extractor matching
/// `csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17`.
public final class SenseVoiceFbankExtractor {
    public let sampleRate: Int
    private let negMean: [Float]
    private let invStddev: [Float]
    private let lfrWindowSize: Int
    private let lfrWindowShift: Int
    private let normalizeSamples: Int
    private let frameLength: Int
    private let frameShift: Int
    private let nFft: Int
    private let numMelBins: Int
    private let numFftBins: Int
    private let featureDim: Int

    private let poveyWindow: [Float]
    private let melStartBin: [Int]
    private let melEndBin: [Int]
    private let melFlatOffset: [Int]
    private let melFlatWeights: [Float]

    private let bitReverse: [Int]
    private let twiddleCos: [Float]
    private let twiddleSin: [Float]

    private var scratchFrame: [Float]
    private var scratchRe: [Float]
    private var scratchIm: [Float]
    private var scratchPower: [Float]

    private static let preemphasis: Float = 0.97
    private static let logFloor: Float = 1.1920929e-7

    public init(
        negMean: [Float],
        invStddev: [Float],
        lfrWindowSize: Int = 7,
        lfrWindowShift: Int = 6,
        normalizeSamples: Int = 0,
        sampleRate: Int = 16_000,
        frameLength: Int = 400,
        frameShift: Int = 160,
        nFft: Int = 512,
        numMelBins: Int = 80
    ) {
        self.negMean = negMean
        self.invStddev = invStddev
        self.lfrWindowSize = lfrWindowSize
        self.lfrWindowShift = lfrWindowShift
        self.normalizeSamples = normalizeSamples
        self.sampleRate = sampleRate
        self.frameLength = frameLength
        self.frameShift = frameShift
        self.nFft = nFft
        self.numMelBins = numMelBins
        self.numFftBins = nFft / 2
        self.featureDim = lfrWindowSize * numMelBins

        var win = [Float](repeating: 0, count: frameLength)
        let denom = Double(max(1, frameLength - 1))
        for n in 0..<frameLength {
            let angle: Double = 2.0 * Double.pi * Double(n) / denom
            let h: Double = 0.5 - 0.5 * cos(angle)
            win[n] = Float(pow(h, 0.85))
        }
        self.poveyWindow = win

        let bank = Self.buildKaldiMelBank(
            numBins: numMelBins,
            nFft: nFft,
            sampleRate: sampleRate,
            lowFreq: 20.0,
            highFreq: 8000.0
        )
        var starts = [Int](repeating: 0, count: numMelBins)
        var ends = [Int](repeating: 0, count: numMelBins)
        var offsets = [Int](repeating: 0, count: numMelBins)
        var totalNz = 0
        for b in 0..<numMelBins {
            let row = bank[b]
            var s = -1
            var e = -1
            for k in 0...numFftBins {
                if row[k] > 0 {
                    if s == -1 { s = k }
                    e = k + 1
                }
            }
            starts[b] = s == -1 ? 0 : s
            ends[b] = e == -1 ? 0 : e
            offsets[b] = totalNz
            totalNz += ends[b] - starts[b]
        }
        var flatW = [Float](repeating: 0, count: totalNz)
        for b in 0..<numMelBins {
            let row = bank[b]
            var dst = offsets[b]
            if starts[b] < ends[b] {
                for k in starts[b]..<ends[b] {
                    flatW[dst] = row[k]
                    dst += 1
                }
            }
        }
        self.melStartBin = starts
        self.melEndBin = ends
        self.melFlatOffset = offsets
        self.melFlatWeights = flatW

        var logN = 0
        var tmp = nFft
        while tmp > 1 {
            tmp >>= 1
            logN += 1
        }
        var rev = [Int](repeating: 0, count: nFft)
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

        let half = nFft / 2
        var tc = [Float](repeating: 0, count: half)
        var ts = [Float](repeating: 0, count: half)
        for k in 0..<half {
            let angle: Double = -2.0 * Double.pi * Double(k) / Double(nFft)
            tc[k] = Float(cos(angle))
            ts[k] = Float(sin(angle))
        }
        self.twiddleCos = tc
        self.twiddleSin = ts

        self.scratchFrame = [Float](repeating: 0, count: frameLength)
        self.scratchRe = [Float](repeating: 0, count: nFft)
        self.scratchIm = [Float](repeating: 0, count: nFft)
        self.scratchPower = [Float](repeating: 0, count: numFftBins + 1)
    }

    public func extract(normalizedAudio: [Float]) -> SenseVoiceFeatures {
        let n = normalizedAudio.count
        guard n >= frameLength, negMean.count == featureDim, invStddev.count == featureDim else {
            return SenseVoiceFeatures(data: [], numFrames: 0, featureDim: featureDim)
        }
        let scale: Float = normalizeSamples == 0 ? 32768.0 : 1.0
        let numFrames = 1 + (n - frameLength) / frameShift
        var mel = [Float](repeating: 0, count: numFrames * numMelBins)

        for t in 0..<numFrames {
            let base = t * frameShift
            var sum: Double = 0.0
            for i in 0..<frameLength {
                let v = normalizedAudio[base + i] * scale
                scratchFrame[i] = v
                sum += Double(v)
            }
            let mean = Float(sum / Double(frameLength))
            for i in 0..<frameLength {
                scratchFrame[i] -= mean
            }
            var idx = frameLength - 1
            while idx >= 1 {
                let cur = scratchFrame[idx]
                let prev = scratchFrame[idx - 1]
                scratchFrame[idx] = cur - Self.preemphasis * prev
                idx -= 1
            }
            scratchFrame[0] = scratchFrame[0] * (1.0 - Self.preemphasis)

            for i in 0..<nFft {
                scratchRe[i] = 0
                scratchIm[i] = 0
            }
            for i in 0..<frameLength {
                scratchRe[i] = scratchFrame[i] * poveyWindow[i]
            }
            fftInPlace()

            for k in 0...numFftBins {
                let r = scratchRe[k]
                let im = scratchIm[k]
                scratchPower[k] = r * r + im * im
            }

            let rowOut = t * numMelBins
            for b in 0..<numMelBins {
                let kStart = melStartBin[b]
                let kEnd = melEndBin[b]
                var wIdx = melFlatOffset[b]
                var energy: Float = 0
                if kStart < kEnd {
                    for k in kStart..<kEnd {
                        energy += melFlatWeights[wIdx] * scratchPower[k]
                        wIdx += 1
                    }
                }
                let clamped = energy > Self.logFloor ? energy : Self.logFloor
                mel[rowOut + b] = Float(log(Double(clamped)))
            }
        }

        let leftPad = (lfrWindowSize - 1) / 2
        let paddedFrames = numFrames + leftPad
        let numLfr = Int(ceil(Double(numFrames) / Double(lfrWindowShift)))
        var out = [Float](repeating: 0, count: numLfr * featureDim)

        for i in 0..<numLfr {
            let startPadded = i * lfrWindowShift
            let outBase = i * featureDim
            for w in 0..<lfrWindowSize {
                let rawPadded = startPadded + w
                let paddedIdx = min(rawPadded, paddedFrames - 1)
                let srcFrame = min(max(paddedIdx - leftPad, 0), numFrames - 1)
                let srcBase = srcFrame * numMelBins
                let dimBase = w * numMelBins
                for b in 0..<numMelBins {
                    let d = dimBase + b
                    let shifted = mel[srcBase + b] + negMean[d]
                    out[outBase + d] = shifted * invStddev[d]
                }
            }
        }

        return SenseVoiceFeatures(data: out, numFrames: numLfr, featureDim: featureDim)
    }

    private func fftInPlace() {
        let n = nFft
        for i in 0..<n {
            let j = bitReverse[i]
            if j > i {
                let tr = scratchRe[i]
                scratchRe[i] = scratchRe[j]
                scratchRe[j] = tr
                let ti = scratchIm[i]
                scratchIm[i] = scratchIm[j]
                scratchIm[j] = ti
            }
        }
        var len = 2
        while len <= n {
            let halfLen = len >> 1
            let step = n / len
            var i = 0
            while i < n {
                var tw = 0
                for j in 0..<halfLen {
                    let wr = twiddleCos[tw]
                    let wi = twiddleSin[tw]
                    let u = i + j
                    let v = u + halfLen
                    let rv = scratchRe[v]
                    let iv = scratchIm[v]
                    let tr = rv * wr - iv * wi
                    let ti = rv * wi + iv * wr
                    scratchRe[v] = scratchRe[u] - tr
                    scratchIm[v] = scratchIm[u] - ti
                    scratchRe[u] += tr
                    scratchIm[u] += ti
                    tw += step
                }
                i += len
            }
            len <<= 1
        }
    }

    private static func hzToMelKaldi(_ hz: Double) -> Double {
        1127.0 * log(1.0 + hz / 700.0)
    }

    private static func buildKaldiMelBank(
        numBins: Int,
        nFft: Int,
        sampleRate: Int,
        lowFreq: Double,
        highFreq: Double
    ) -> [[Float]] {
        let numFftBins = nFft / 2
        let fftBinWidth = Double(sampleRate) / Double(nFft)
        let melLow = hzToMelKaldi(lowFreq)
        let melHigh = hzToMelKaldi(highFreq)
        let melDelta = (melHigh - melLow) / Double(numBins + 1)
        var bank: [[Float]] = []
        bank.reserveCapacity(numBins)

        for b in 0..<numBins {
            let leftMel = melLow + Double(b) * melDelta
            let centerMel = melLow + Double(b + 1) * melDelta
            let rightMel = melLow + Double(b + 2) * melDelta
            var row = [Float](repeating: 0, count: numFftBins + 1)
            for k in 0..<numFftBins {
                let mel = hzToMelKaldi(fftBinWidth * Double(k))
                if mel > leftMel && mel < rightMel {
                    let w: Double
                    if mel <= centerMel {
                        w = (mel - leftMel) / (centerMel - leftMel)
                    } else {
                        w = (rightMel - mel) / (rightMel - centerMel)
                    }
                    row[k] = Float(w)
                }
            }
            bank.append(row)
        }
        return bank
    }
}
