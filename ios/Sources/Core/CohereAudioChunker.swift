import Foundation

/// Energy-based audio chunker mirroring `CohereAudioChunker.kt`.
public enum CohereAudioChunker {
    public static let defaultSampleRate = 16_000
    public static let defaultMaxAudioClipS = 35.0
    public static let defaultOverlapChunkS = 5.0
    public static let defaultMinEnergyWindowSamples = 1_600

    public static func splitIntoChunks(
        waveform: [Float],
        sampleRate: Int = defaultSampleRate,
        maxAudioClipS: Double = defaultMaxAudioClipS,
        overlapChunkSecond: Double = defaultOverlapChunkS,
        minEnergyWindowSamples: Int = defaultMinEnergyWindowSamples
    ) -> [[Float]] {
        if waveform.isEmpty { return [] }
        let fastPathThreshold = Int((max(0.0, maxAudioClipS - overlapChunkSecond) * Double(sampleRate)).rounded())
        if waveform.count <= fastPathThreshold {
            return [waveform]
        }

        let chunkSize = max(1, Int((maxAudioClipS * Double(sampleRate)).rounded()))
        let boundaryContext = max(1, Int((overlapChunkSecond * Double(sampleRate)).rounded()))
        let total = waveform.count

        var chunks: [[Float]] = []
        var idx = 0
        while idx < total {
            if idx + chunkSize >= total {
                chunks.append(Array(waveform[idx..<total]))
                break
            }
            let searchStart = max(idx, idx + chunkSize - boundaryContext)
            let searchEnd = min(idx + chunkSize, total)
            let rawSplit: Int
            if searchEnd <= searchStart {
                rawSplit = idx + chunkSize
            } else {
                rawSplit = findSplitPointEnergy(waveform: waveform, startIdx: searchStart, endIdx: searchEnd, window: minEnergyWindowSamples)
            }
            let splitPoint = min(total, max(idx + 1, rawSplit))
            chunks.append(Array(waveform[idx..<splitPoint]))
            idx = splitPoint
        }
        return chunks
    }

    private static func findSplitPointEnergy(waveform: [Float], startIdx: Int, endIdx: Int, window: Int) -> Int {
        let segLen = endIdx - startIdx
        if segLen <= window || window <= 0 {
            return (startIdx + endIdx) / 2
        }
        var minEnergy = Double.infinity
        var quietest = startIdx
        let upper = segLen - window
        var i = 0
        while i < upper {
            var sumSq = 0.0
            let base = startIdx + i
            for j in 0..<window {
                let v = Double(waveform[base + j])
                sumSq += v * v
            }
            let rms = sqrt(sumSq / Double(window))
            if rms < minEnergy {
                minEnergy = rms
                quietest = base
            }
            i += window
        }
        return quietest
    }
}

/// Adaptive-noise-floor RMS VAD used as fallback when Silero VAD v5 is unavailable.
public final class EnergyVadDetector {
    private let sampleRate: Int
    private let speechThresholdRms: Float
    private var noiseFloorRms: Float
    private var highEnergyFrames = 0

    public init(sampleRate: Int = 16_000, speechThresholdRms: Float = 0.018) {
        self.sampleRate = sampleRate
        self.speechThresholdRms = speechThresholdRms
        self.noiseFloorRms = speechThresholdRms * 0.35
    }

    public func reset() {
        noiseFloorRms = speechThresholdRms * 0.35
        highEnergyFrames = 0
    }

    public func adaptiveSpeechProbability(frame: [Float], length: Int? = nil) -> Float {
        let count = min(length ?? frame.count, frame.count)
        guard count > 0 else { return 0 }
        let rms = Self.computeRms(frame, length: count)
        let startThresh = max(speechThresholdRms, noiseFloorRms * 2.8)
        let endThresh = max(speechThresholdRms * 0.55, noiseFloorRms * 1.6)

        let rawProb: Float
        if rms >= startThresh * 1.4 {
            rawProb = 0.92
        } else if rms >= startThresh {
            rawProb = 0.65 + 0.25 * ((rms - startThresh) / max(startThresh * 0.4, 1e-4))
        } else if rms >= endThresh {
            rawProb = 0.25 + 0.40 * ((rms - endThresh) / max(startThresh - endThresh, 1e-4))
        } else {
            rawProb = (rms / max(endThresh, 1e-4)) * 0.20
        }
        let prob = min(1, max(0, rawProb))

        let isCandidateSpeech = rms >= startThresh
        if !isCandidateSpeech {
            highEnergyFrames = 0
            let alpha: Float = (rms < noiseFloorRms) ? 0.15 : 0.05
            noiseFloorRms = noiseFloorRms * (1 - alpha) + rms * alpha
        } else {
            highEnergyFrames += 1
            if highEnergyFrames > 55 {
                noiseFloorRms = noiseFloorRms * 0.96 + rms * 0.04
            }
        }
        noiseFloorRms = min(0.25, max(0.002, noiseFloorRms))
        return prob
    }

    public static func computeRms(_ samples: [Float], length: Int? = nil) -> Float {
        let count = min(length ?? samples.count, samples.count)
        guard count > 0 else { return 0 }
        var sumSq = 0.0
        for i in 0..<count {
            let v = Double(samples[i])
            sumSq += v * v
        }
        return Float(sqrt(sumSq / Double(count)))
    }
}
