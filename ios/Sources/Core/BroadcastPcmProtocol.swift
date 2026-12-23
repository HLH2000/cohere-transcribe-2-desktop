import Foundation

/// Compact loopback TCP framing protocol shared by `CohereBroadcastExtension` and the host app.
/// Uses `127.0.0.1:45821` so audio streaming works even when free Apple ID sideloading rewrites App Group IDs.
public enum BroadcastPcmProtocol {
    public static let host: String = "127.0.0.1"
    public static let port: UInt16 = 45_821
    public static let magic: UInt32 = 0x434F_4852 // "COHR"
    public static let headerBytes: Int = 12
    public static let targetSampleRate: UInt32 = 16_000
    public static let maxSamplesPerFrame: Int = 8_192

    public static func encodeFrame(samples: [Float], sampleRate: UInt32 = targetSampleRate, channels: UInt16 = 1) -> Data {
        let count = min(samples.count, maxSamplesPerFrame)
        var data = Data(capacity: headerBytes + count * 2)

        var m = magic.littleEndian
        var sr = sampleRate.littleEndian
        var ch = channels.littleEndian
        var sc = UInt16(count).littleEndian

        withUnsafeBytes(of: &m) { data.append(contentsOf: $0) }
        withUnsafeBytes(of: &sr) { data.append(contentsOf: $0) }
        withUnsafeBytes(of: &ch) { data.append(contentsOf: $0) }
        withUnsafeBytes(of: &sc) { data.append(contentsOf: $0) }

        for i in 0..<count {
            let clamped = max(-1.0, min(1.0, samples[i]))
            var pcm = Int16((clamped * 32_767.0).rounded()).littleEndian
            withUnsafeBytes(of: &pcm) { data.append(contentsOf: $0) }
        }
        return data
    }
}

public struct BroadcastPcmFrame: Equatable, Sendable {
    public let sampleRate: UInt32
    public let channels: UInt16
    public let samples: [Float]
}

/// Incremental TCP stream decoder yielding validated 16 kHz mono Float32 PCM frames.
public final class BroadcastPcmStreamParser {
    private var buffer = Data()

    public init() {}

    public func reset() {
        buffer.removeAll(keepingCapacity: true)
    }

    public func append(_ data: Data) -> [BroadcastPcmFrame] {
        guard !data.isEmpty else { return [] }
        buffer.append(data)
        var frames: [BroadcastPcmFrame] = []

        while buffer.count >= BroadcastPcmProtocol.headerBytes {
            let base = buffer.startIndex
            let magic = readUInt32LE(from: buffer, offset: base)
            if magic != BroadcastPcmProtocol.magic {
                // Resync by discarding one byte
                buffer.removeFirst()
                continue
            }
            let sampleRate = readUInt32LE(from: buffer, offset: base + 4)
            let channels = readUInt16LE(from: buffer, offset: base + 8)
            let sampleCount = Int(readUInt16LE(from: buffer, offset: base + 10))
            if sampleCount == 0 || sampleCount > BroadcastPcmProtocol.maxSamplesPerFrame || channels == 0 {
                buffer.removeFirst(4)
                continue
            }
            let payloadBytes = sampleCount * 2
            let frameBytes = BroadcastPcmProtocol.headerBytes + payloadBytes
            guard buffer.count >= frameBytes else { break }

            var floats = Array(repeating: Float(0), count: sampleCount)
            let payloadStart = base + BroadcastPcmProtocol.headerBytes
            for i in 0..<sampleCount {
                let raw = readUInt16LE(from: buffer, offset: payloadStart + i * 2)
                let signed = Int16(bitPattern: raw)
                floats[i] = Float(signed) / 32_768.0
            }
            frames.append(BroadcastPcmFrame(sampleRate: sampleRate, channels: channels, samples: floats))
            buffer.removeFirst(frameBytes)
        }
        return frames
    }

    private func readUInt32LE(from data: Data, offset: Data.Index) -> UInt32 {
        let b0 = UInt32(data[offset])
        let b1 = UInt32(data[offset + 1]) << 8
        let b2 = UInt32(data[offset + 2]) << 16
        let b3 = UInt32(data[offset + 3]) << 24
        return b0 | b1 | b2 | b3
    }

    private func readUInt16LE(from data: Data, offset: Data.Index) -> UInt16 {
        let b0 = UInt16(data[offset])
        let b1 = UInt16(data[offset + 1]) << 8
        return b0 | b1
    }
}
