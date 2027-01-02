import Foundation

/// Lightweight DSP preprocessor for sacred chants and church/cathedral recordings:
/// - 1-pole 120 Hz High-Pass Filter to attenuate organ pedal rumble and reverberant bass buildup
/// - Gentle RMS normalization (target ~0.08, gain clamped to [0.5, 3.0], peak limited to 0.95)
/// - Pitch-preserving WSOLA time-scale compression (e.g. 1.35x) used strictly as a single retry
///   when Cohere returns a blank transcript on slow sustained vocal phrases.
public enum ChantAudioPreprocessor {
    private static let hpfCutoffHz: Double = 120.0
    private static let targetRms: Float = 0.08
    private static let minGain: Float = 0.5
    private static let maxGain: Float = 3.0
    private static let silenceRmsFloor: Float = 1e-5
    private static let peakLimit: Float = 0.95

    public static func preprocessForChant(_ samples: [Float], sampleRate: Int = 16_000) -> [Float] {
        guard !samples.isEmpty else { return samples }
        let rc = 1.0 / (2.0 * Double.pi * hpfCutoffHz)
        let dt = 1.0 / Double(max(1, sampleRate))
        let alpha = Float(rc / (rc + dt))

        var filtered = [Float](repeating: 0, count: samples.count)
        var prevX = samples[0]
        var prevY: Float = 0
        filtered[0] = prevX
        var sumSq = Double(prevX) * Double(prevX)
        for i in 1..<samples.count {
            let x = samples[i]
            let y = alpha * (prevY + x - prevX)
            filtered[i] = y
            prevX = x
            prevY = y
            sumSq += Double(y) * Double(y)
        }

        let rms = Float(sqrt(sumSq / Double(samples.count)))
        guard rms.isFinite, rms >= silenceRmsFloor else {
            return filtered
        }
        let gain = min(maxGain, max(minGain, targetRms / rms))
        for i in 0..<filtered.count {
            filtered[i] = min(peakLimit, max(-peakLimit, filtered[i] * gain))
        }
        return filtered
    }

    /// Pitch-preserving WSOLA time-scale compression.
    /// `rate = 1.35` compresses audio duration to ~`1 / 1.35` without shifting pitch/formants.
    public static func timeCompressWsola(
        _ samples: [Float],
        rate: Float = 1.35,
        sampleRate: Int = 16_000
    ) -> [Float] {
        let winSize = max(128, Int((Double(sampleRate) * 0.025).rounded())) // 25 ms = 400 @ 16 kHz
        guard samples.count >= winSize * 3, rate > 1.02, rate.isFinite else {
            return samples
        }
        let hs = winSize / 2 // 12.5 ms synthesis hop = 200 @ 16 kHz
        let ha = max(hs + 1, Int((Float(hs) * rate).rounded())) // ~270 @ 1.35x
        let searchRadius = max(16, Int((Double(sampleRate) * 0.004).rounded())) // +/- 64 samples

        var hann = [Float](repeating: 0, count: winSize)
        let denom = Double(winSize - 1)
        for i in 0..<winSize {
            hann[i] = Float(0.5 - 0.5 * cos(2.0 * Double.pi * Double(i) / denom))
        }
        let estFrames = ((samples.count - winSize) / ha) + 2
        let outLen = max(winSize, estFrames * hs + winSize)
        var out = [Float](repeating: 0, count: outLen)
        var weight = [Float](repeating: 0, count: outLen)

        for i in 0..<winSize {
            out[i] = samples[i] * hann[i]
            weight[i] = hann[i]
        }

        var prevInputPos = 0
        var outPos = hs
        var nominalInPos = ha
        var writtenEnd = winSize

        while nominalInPos + winSize <= samples.count && outPos + winSize <= out.count {
            let naturalRef = prevInputPos + hs
            let minCand = max(0, nominalInPos - searchRadius)
            let maxCand = min(samples.count - winSize, nominalInPos + searchRadius)

            var bestPos = min(maxCand, max(minCand, nominalInPos))
            if naturalRef + hs <= samples.count {
                var bestScore = -Float.infinity
                for cand in minCand...maxCand {
                    var dot: Float = 0
                    var normA: Float = 1e-8
                    var normB: Float = 1e-8
                    var k = 0
                    while k < hs {
                        let a = samples[naturalRef + k]
                        let b = samples[cand + k]
                        dot += a * b
                        normA += a * a
                        normB += b * b
                        k += 2
                    }
                    let score = dot / sqrt(normA * normB)
                    if score > bestScore {
                        bestScore = score
                        bestPos = cand
                    }
                }
            }

            for i in 0..<winSize {
                let w = hann[i]
                out[outPos + i] += samples[bestPos + i] * w
                weight[outPos + i] += w
            }
            writtenEnd = outPos + winSize
            prevInputPos = bestPos
            outPos += hs
            nominalInPos += ha
        }

        let finalLen = min(out.count, max(1, writtenEnd))
        var trimmed = [Float](repeating: 0, count: finalLen)
        for i in 0..<finalLen {
            let w = weight[i]
            let v = w > 1e-4 ? out[i] / w : out[i]
            trimmed[i] = v.isFinite ? min(peakLimit, max(-peakLimit, v)) : 0
        }
        return trimmed
    }
}
