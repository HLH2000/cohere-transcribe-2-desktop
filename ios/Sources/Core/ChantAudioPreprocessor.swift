import Foundation

/// Lightweight DSP preprocessor for sacred chants and church/cathedral recordings:
/// - 1-pole 120 Hz High-Pass Filter to attenuate organ pedal rumble and reverberant bass buildup
/// - Gentle RMS normalization (target ~0.08, gain clamped to [0.5, 3.0], peak limited to 0.95)
/// - Pitch-preserving WSOLA time-scale compression (e.g. 1.35x) used strictly as a single retry
///   when Cohere returns a blank transcript on slow sustained vocal phrases.
public enum ChantAudioPreprocessor {
    private static let hpfCutoffHz: Double = 120.0
    private static let targetRms: Float = 0.08
    private static let drcNoiseGate: Float = 0.003
    private static let drcKneeEnd: Float = 0.008
    private static let drcExponent: Double = 0.65
    private static let drcMinGain: Float = 0.45
    private static let drcMaxGain: Float = 3.5
    private static let drcAttackAlpha: Float = 0.25
    private static let drcReleaseAlpha: Float = 0.08
    private static let silenceRmsFloor: Float = 1e-5
    private static let peakLimit: Float = 0.95

    public static func preprocessForChant(_ samples: [Float], sampleRate: Int = 16_000) -> [Float] {
        guard !samples.isEmpty else { return samples }
        let sr = max(1, sampleRate)
        let rc = 1.0 / (2.0 * Double.pi * hpfCutoffHz)
        let dt = 1.0 / Double(sr)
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

        let overallRms = Float(sqrt(sumSq / Double(samples.count)))
        guard overallRms.isFinite, overallRms >= silenceRmsFloor else {
            return filtered
        }

        let win = max(64, Int((Double(sr) * 0.050).rounded()))
        let hop = max(32, win / 2)
        let n = filtered.count
        if n <= hop {
            let gain = computeDrcGain(overallRms)
            for i in 0..<n {
                filtered[i] = min(peakLimit, max(-peakLimit, filtered[i] * gain))
            }
            return filtered
        }

        let numBlocks = (n + hop - 1) / hop
        var blockRms = [Float](repeating: 0, count: numBlocks)
        var firstNonSilent = -1
        for b in 0..<numBlocks {
            let start = b * hop
            let winStart = max(0, start - hop / 2)
            let winEnd = min(n, winStart + win)
            var bSumSq = 0.0
            for i in winStart..<winEnd {
                let v = Double(filtered[i])
                bSumSq += v * v
            }
            let count = max(1, winEnd - winStart)
            let r = Float(sqrt(bSumSq / Double(count)))
            let safeR = r.isFinite ? r : 0
            blockRms[b] = safeR
            if firstNonSilent == -1 && safeR > drcNoiseGate {
                firstNonSilent = b
            }
        }

        var env = firstNonSilent >= 0 ? blockRms[firstNonSilent] : blockRms[0]
        var blockGains = [Float](repeating: 1.0, count: numBlocks)
        for b in 0..<numBlocks {
            let r = blockRms[b]
            let emaAlpha = r > env ? drcAttackAlpha : drcReleaseAlpha
            env += emaAlpha * (r - env)
            blockGains[b] = computeDrcGain(env)
        }

        for i in 0..<n {
            let pos = Float(i - hop / 2) / Float(hop)
            let gain: Float
            if pos <= 0 {
                gain = blockGains[0]
            } else if pos >= Float(numBlocks - 1) {
                gain = blockGains[numBlocks - 1]
            } else {
                let idx = Int(pos)
                let frac = pos - Float(idx)
                gain = blockGains[idx] + frac * (blockGains[idx + 1] - blockGains[idx])
            }
            let v = filtered[i] * gain
            filtered[i] = v.isFinite ? min(peakLimit, max(-peakLimit, v)) : 0
        }
        return filtered
    }

    private static func computeDrcGain(_ env: Float) -> Float {
        guard env.isFinite, env > drcNoiseGate else { return 1.0 }
        let rawGain = min(drcMaxGain, max(drcMinGain, Float(pow(Double(targetRms / env), drcExponent))))
        if env >= drcKneeEnd { return rawGain }
        let t = min(1.0, max(0.0, (env - drcNoiseGate) / (drcKneeEnd - drcNoiseGate)))
        return 1.0 + t * (rawGain - 1.0)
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
