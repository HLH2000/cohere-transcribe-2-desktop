import Foundation

/// Streaming neural Voice Activity Detection engine backed by Apache-2.0 FireRedVAD ONNX
/// (`istupakov/firered-vad-onnx`, 2.3 MB) specialized for sacred chants, polyphonic choirs,
/// and heavy cathedral reverberation where Silero VAD v5 drops to 0% recall.
///
/// NOTE: CMVN is baked into the ONNX graph; do NOT apply external mean/variance normalization.
/// Feeds 512-sample (32 ms @ 16 kHz) mono Float32 frames into an incremental 100-frame (1.0 s)
/// Kaldi 80-dim log-mel fbank ring buffer, invoking ONNX Runtime once every 5 calls (160 ms hop)
/// and averaging the trailing 16 output probabilities.
public final class FireRedVadEngine {
    public static let sampleRate = 16_000
    public static let frameSamples = 512
    public static let digitalSilenceThreshold: Float = 0.0005
    public static let digitalSilenceDrainFrames = 8
    public static let ringFrames = 100
    public static let inferHopFrames = 5
    public static let tailAvgFrames = 16
    private static let minInferFrames = 16
    private static let preemphasis: Float = 0.97
    private static let logFloor: Float = 1.1920929e-7

    private let session: CohereOrtSession
    private let featuresInputName: String
    private let lengthsInputName: String
    private let outputName: String
    private let lock = NSLock()

    // Kaldi 80-dim fbank constants (matches SenseVoiceFbankExtractor)
    private let frameLength = 400
    private let frameShift = 160
    private let nFft = 512
    private let numFftBins = 256
    private let numMelBins = 80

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

    // Streaming PCM tail & circular 100-frame x 80-dim fbank ring
    private var pcmTail: [Float]
    private var pcmTailLen = 0
    private var fbankRing: [Float]
    private var fbankWriteIdx = 0
    private var fbankCount = 0

    private var featuresScratch: [Float]
    private var framesSinceInfer = 0
    private var hasInferredOnce = false
    private var lastProb: Float = 0
    private var consecutiveDigitalSilenceFrames = 0
    private var closed = false

    public init(modelURL: URL) throws {
        guard FileManager.default.fileExists(atPath: modelURL.path) else {
            throw NSError(
                domain: "com.cohere.transcribe.fireredvad",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "FireRedVAD model not found: \(modelURL.path)"]
            )
        }
        let sess = try CohereOrtSession(
            modelPath: modelURL.path,
            numThreads: 1,
            allowSpinning: false,
            provider: .CPU
        )
        self.session = sess

        let inNames = sess.inputNames
        guard !inNames.isEmpty else {
            throw NSError(
                domain: "com.cohere.transcribe.fireredvad",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "FireRedVAD session has no inputs"]
            )
        }
        self.featuresInputName = inNames.first(where: {
            $0.localizedCaseInsensitiveContains("feature") || $0.localizedCaseInsensitiveContains("feat")
        }) ?? inNames[0]
        self.lengthsInputName = inNames.first(where: {
            $0.localizedCaseInsensitiveContains("length") || $0.localizedCaseInsensitiveContains("len")
        }) ?? (inNames.count > 1 ? inNames[1] : inNames[0])

        let outNames = sess.outputNames
        guard !outNames.isEmpty else {
            throw NSError(
                domain: "com.cohere.transcribe.fireredvad",
                code: 3,
                userInfo: [NSLocalizedDescriptionKey: "FireRedVAD session has no outputs"]
            )
        }
        self.outputName = outNames.first(where: {
            $0.localizedCaseInsensitiveContains("prob")
        }) ?? outNames[0]

        var win = [Float](repeating: 0, count: frameLength)
        let denom = Double(frameLength - 1)
        for n in 0..<frameLength {
            let h = 0.5 - 0.5 * cos(2.0 * Double.pi * Double(n) / denom)
            win[n] = Float(pow(h, 0.85))
        }
        self.poveyWindow = win

        let bank = SenseVoiceFbankExtractor.buildKaldiMelBank(
            numBins: numMelBins,
            nFft: nFft,
            sampleRate: Self.sampleRate,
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
            totalNz += (ends[b] - starts[b])
        }
        var flatWeights = [Float](repeating: 0, count: totalNz)
        for b in 0..<numMelBins {
            let row = bank[b]
            var dst = offsets[b]
            for k in starts[b]..<ends[b] {
                flatWeights[dst] = row[k]
                dst += 1
            }
        }
        self.melStartBin = starts
        self.melEndBin = ends
        self.melFlatOffset = offsets
        self.melFlatWeights = flatWeights

        var bitRev = [Int](repeating: 0, count: nFft)
        var logN = 0
        var tmp = nFft
        while tmp > 1 {
            tmp >>= 1
            logN += 1
        }
        for i in 0..<nFft {
            var x = i
            var r = 0
            for _ in 0..<logN {
                r = (r << 1) | (x & 1)
                x >>= 1
            }
            bitRev[i] = r
        }
        var twCos = [Float](repeating: 0, count: nFft / 2)
        var twSin = [Float](repeating: 0, count: nFft / 2)
        for k in 0..<(nFft / 2) {
            let angle = -2.0 * Double.pi * Double(k) / Double(nFft)
            twCos[k] = Float(cos(angle))
            twSin[k] = Float(sin(angle))
        }
        self.bitReverse = bitRev
        self.twiddleCos = twCos
        self.twiddleSin = twSin

        self.scratchFrame = [Float](repeating: 0, count: frameLength)
        self.scratchRe = [Float](repeating: 0, count: nFft)
        self.scratchIm = [Float](repeating: 0, count: nFft)
        self.scratchPower = [Float](repeating: 0, count: numFftBins + 1)
        self.pcmTail = [Float](repeating: 0, count: frameLength + Self.frameSamples * 2)
        self.fbankRing = [Float](repeating: 0, count: Self.ringFrames * numMelBins)
        self.featuresScratch = [Float](repeating: 0, count: Self.ringFrames * numMelBins)
    }

    public static func bundledModelURL(in bundle: Bundle = .main) -> URL? {
        return bundle.url(forResource: "firered_vad", withExtension: "onnx")
            ?? bundle.url(forResource: "firered_vad", withExtension: "onnx", subdirectory: "vad")
    }

    public func reset() {
        lock.lock()
        defer { lock.unlock() }
        pcmTailLen = 0
        fbankWriteIdx = 0
        fbankCount = 0
        framesSinceInfer = 0
        hasInferredOnce = false
        lastProb = 0
        consecutiveDigitalSilenceFrames = 0
        for i in 0..<fbankRing.count { fbankRing[i] = 0 }
    }

    /// Evaluates a 512-sample (32 ms @ 16 kHz) mono Float32 frame and returns smoothed chant/speech
    /// probability in [0, 1].
    public func predictSpeechProbability(frame512: [Float], offset: Int = 0) throws -> Float {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else {
            throw NSError(
                domain: "com.cohere.transcribe.fireredvad",
                code: 4,
                userInfo: [NSLocalizedDescriptionKey: "FireRedVadEngine has already been closed"]
            )
        }
        guard offset >= 0 && offset + Self.frameSamples <= frame512.count else {
            throw NSError(
                domain: "com.cohere.transcribe.fireredvad",
                code: 5,
                userInfo: [NSLocalizedDescriptionKey: "Expected >= \(Self.frameSamples) samples at offset \(offset)"]
            )
        }

        var maxAbs: Float = 0
        let end = offset + Self.frameSamples
        for i in offset..<end {
            let a = abs(frame512[i])
            if a > maxAbs { maxAbs = a }
        }

        if maxAbs < Self.digitalSilenceThreshold {
            consecutiveDigitalSilenceFrames += 1
            if consecutiveDigitalSilenceFrames > Self.digitalSilenceDrainFrames {
                if consecutiveDigitalSilenceFrames == Self.digitalSilenceDrainFrames + 1 {
                    pcmTailLen = 0
                    fbankWriteIdx = 0
                    fbankCount = 0
                    framesSinceInfer = 0
                    hasInferredOnce = false
                    lastProb = 0
                    for i in 0..<fbankRing.count { fbankRing[i] = 0 }
                }
                return 0
            }
        } else {
            consecutiveDigitalSilenceFrames = 0
        }

        // Append new 512 samples to PCM tail buffer
        if pcmTailLen + Self.frameSamples > pcmTail.count {
            let drop = (pcmTailLen + Self.frameSamples) - pcmTail.count
            let keep = max(0, pcmTailLen - drop)
            if keep > 0 {
                for i in 0..<keep { pcmTail[i] = pcmTail[drop + i] }
            }
            pcmTailLen = keep
        }
        for i in 0..<Self.frameSamples {
            pcmTail[pcmTailLen + i] = frame512[offset + i]
        }
        pcmTailLen += Self.frameSamples

        // Extract every available 400-sample / 160-shift Kaldi 80-dim log-mel fbank frame
        var consumed = 0
        while pcmTailLen - consumed >= frameLength {
            computeFbankFrame(consumed: consumed, ringOffset: fbankWriteIdx * numMelBins)
            fbankWriteIdx = (fbankWriteIdx + 1) % Self.ringFrames
            if fbankCount < Self.ringFrames { fbankCount += 1 }
            consumed += frameShift
        }
        if consumed > 0 {
            let remaining = pcmTailLen - consumed
            if remaining > 0 {
                for i in 0..<remaining { pcmTail[i] = pcmTail[consumed + i] }
            }
            pcmTailLen = remaining
        }

        framesSinceInfer += 1
        if fbankCount < Self.minInferFrames {
            return 0
        }
        if hasInferredOnce && framesSinceInfer < Self.inferHopFrames {
            return lastProb
        }

        framesSinceInfer = 0
        hasInferredOnce = true
        lastProb = try runInferenceLocked()
        return lastProb
    }

    private func runInferenceLocked() throws -> Float {
        let tLen = min(fbankCount, Self.ringFrames)
        let startIdx = (fbankWriteIdx - tLen + Self.ringFrames) % Self.ringFrames
        for t in 0..<tLen {
            let slot = (startIdx + t) % Self.ringFrames
            let srcBase = slot * numMelBins
            let dstBase = t * numMelBins
            for b in 0..<numMelBins {
                featuresScratch[dstBase + b] = fbankRing[srcBase + b]
            }
        }

        let elemCount = tLen * numMelBins
        let featData = featuresScratch.withUnsafeBufferPointer { ptr -> Data in
            guard let base = ptr.baseAddress else { return Data() }
            return Data(bytes: base, count: elemCount * MemoryLayout<Float>.size)
        }
        var lenVal = Int64(tLen)
        let lenData = Data(bytes: &lenVal, count: MemoryLayout<Int64>.size)

        let featTensor = try CohereOrtTensor(
            floatData: featData,
            shape: [1, NSNumber(value: tLen), NSNumber(value: numMelBins)]
        )
        let lenTensor = try CohereOrtTensor(int64Data: lenData, shape: [1])
        let outputs = try session.run(
            withInputs: [
                featuresInputName: featTensor,
                lengthsInputName: lenTensor
            ],
            outputNames: [outputName]
        )
        guard let outTensor = outputs.first, let probPtr = outTensor.floatBytes else {
            return 0
        }
        let outLen = outTensor.elementCount
        guard outLen > 0 else { return 0 }

        let avgCount = min(Self.tailAvgFrames, outLen)
        let startPos = outLen - avgCount
        var sum: Float = 0
        for i in 0..<avgCount {
            let v = probPtr[startPos + i]
            if v.isFinite { sum += v }
        }
        return min(1.0, max(0.0, sum / Float(avgCount)))
    }

    private func computeFbankFrame(consumed: Int, ringOffset: Int) {
        var sum: Double = 0
        for i in 0..<frameLength {
            let v = pcmTail[consumed + i] * 32768.0
            scratchFrame[i] = v
            sum += Double(v)
        }
        let mean = Float(sum / Double(frameLength))
        for i in 0..<frameLength {
            scratchFrame[i] -= mean
        }
        for i in stride(from: frameLength - 1, through: 1, by: -1) {
            scratchFrame[i] = scratchFrame[i] - Self.preemphasis * scratchFrame[i - 1]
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

        for b in 0..<numMelBins {
            let kStart = melStartBin[b]
            let kEnd = melEndBin[b]
            var wIdx = melFlatOffset[b]
            var energy: Float = 0
            for k in kStart..<kEnd {
                energy += melFlatWeights[wIdx] * scratchPower[k]
                wIdx += 1
            }
            fbankRing[ringOffset + b] = log(max(energy, Self.logFloor))
        }
    }

    private func fftInPlace() {
        let n = nFft
        for i in 0..<n {
            let j = bitReverse[i]
            if j > i {
                scratchRe.swapAt(i, j)
                scratchIm.swapAt(i, j)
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
                    let tr = scratchRe[v] * wr - scratchIm[v] * wi
                    let ti = scratchRe[v] * wi + scratchIm[v] * wr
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

    public func close() {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else { return }
        closed = true
        session.close()
    }

    deinit {
        close()
    }
}
