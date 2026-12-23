import Darwin
import Foundation

/// Thread-safe, pre-allocated mono float ring buffer for real-time audio callbacks.
/// No heap allocations occur inside `writeMonoFrames` or `writeInterleavedFrames`.
final class AudioRingBuffer: @unchecked Sendable {
    private let capacity: Int
    private let buffer: UnsafeMutablePointer<Float>
    private var readIndex: Int = 0
    private var writeIndex: Int = 0
    private var count: Int = 0
    private var lock = os_unfair_lock_s()

    init(capacity: Int = 192_000) {
        self.capacity = max(4096, capacity)
        self.buffer = UnsafeMutablePointer<Float>.allocate(capacity: self.capacity)
        self.buffer.initialize(repeating: 0, count: self.capacity)
    }

    deinit {
        buffer.deinitialize(count: capacity)
        buffer.deallocate()
    }

    func pushMonoSample(_ sample: Float) {
        if count == capacity {
            readIndex = (readIndex + 1) % capacity
            count -= 1
        }
        buffer[writeIndex] = sample
        writeIndex = (writeIndex + 1) % capacity
        count += 1
    }

    func writeInterleavedFloat(data: UnsafePointer<Float>, frameCount: Int, channels: Int) {
        guard frameCount > 0, channels > 0 else { return }
        os_unfair_lock_lock(&lock)
        let invCh = 1.0 / Float(channels)
        for f in 0..<frameCount {
            var sum: Float = 0
            let base = f * channels
            for c in 0..<channels {
                sum += data[base + c]
            }
            pushMonoSample(sum * invCh)
        }
        os_unfair_lock_unlock(&lock)
    }

    func writeNonInterleavedFloat(pointers: [UnsafePointer<Float>], frameCount: Int) {
        let ch = pointers.count
        guard frameCount > 0, ch > 0 else { return }
        os_unfair_lock_lock(&lock)
        let invCh = 1.0 / Float(ch)
        for f in 0..<frameCount {
            var sum: Float = 0
            for c in 0..<ch {
                sum += pointers[c][f]
            }
            pushMonoSample(sum * invCh)
        }
        os_unfair_lock_unlock(&lock)
    }

    func writeNonInterleavedPair(left: UnsafePointer<Float>, right: UnsafePointer<Float>, frameCount: Int) {
        guard frameCount > 0 else { return }
        os_unfair_lock_lock(&lock)
        for f in 0..<frameCount {
            pushMonoSample((left[f] + right[f]) * 0.5)
        }
        os_unfair_lock_unlock(&lock)
    }

    func drain(into destination: inout [Float], maxFrames: Int) -> Int {
        os_unfair_lock_lock(&lock)
        let toRead = min(count, maxFrames)
        if toRead > 0 {
            if destination.count < toRead {
                destination = [Float](repeating: 0, count: toRead)
            }
            for i in 0..<toRead {
                destination[i] = buffer[readIndex]
                readIndex = (readIndex + 1) % capacity
            }
            count -= toRead
        }
        os_unfair_lock_unlock(&lock)
        return toRead
    }
}

/// Phase-continuous linear resampler converting arbitrary input sample rates to 16 kHz mono Int16 PCM.
final class LinearResampler {
    private var step: Double
    private var pos: Double = 0.0
    private var prevSample: Float = 0.0

    init(inputRate: Double, outputRate: Double = 16_000.0) {
        self.step = max(1.0, inputRate) / max(1.0, outputRate)
    }

    func configure(inputRate: Double, outputRate: Double = 16_000.0) {
        self.step = max(1.0, inputRate) / max(1.0, outputRate)
        self.pos = 0.0
        self.prevSample = 0.0
    }

    func process(monoInput: [Float], frameCount: Int, output: inout [Int16]) {
        guard frameCount > 0 else { return }
        if abs(step - 1.0) < 1e-9 {
            for i in 0..<frameCount {
                output.append(Self.floatToPcm16(monoInput[i]))
            }
            prevSample = monoInput[frameCount - 1]
            return
        }

        let limit = Double(frameCount)
        while pos < limit {
            let sample: Float
            if pos < 0.0 {
                let frac = Float(pos + 1.0)
                sample = prevSample + (monoInput[0] - prevSample) * frac
            } else {
                let idx0 = Int(pos)
                let frac = Float(pos - Double(idx0))
                if idx0 + 1 < frameCount {
                    sample = monoInput[idx0] + (monoInput[idx0 + 1] - monoInput[idx0]) * frac
                } else {
                    break
                }
            }
            output.append(Self.floatToPcm16(sample))
            pos += step
        }
        pos -= limit
        prevSample = monoInput[frameCount - 1]
    }

    static func floatToPcm16(_ sample: Float) -> Int16 {
        if !sample.isFinite { return 0 }
        let clamped = max(-1.0, min(1.0, sample))
        return Int16(lrintf(clamped * 32767.0))
    }
}

/// Drains an `AudioRingBuffer` every 20 ms to stdout as 16 kHz mono Int16 LE PCM,
/// synthesizing silence ticks when no samples arrive so Silero VAD pause detection never stalls.
final class PcmStdoutDrainer: @unchecked Sendable {
    private let ring: AudioRingBuffer
    private let resampler: LinearResampler
    private let queue = DispatchQueue(label: "com.cohere.mac.audio.drainer")
    private var timer: DispatchSourceTimer?
    private var scratch: [Float] = [Float](repeating: 0, count: 8192)
    private var pcmOut: [Int16] = []
    private let silenceTick = [Int16](repeating: 0, count: 320)
    private let onBrokenPipe: @Sendable () -> Void

    init(ring: AudioRingBuffer, inputRate: Double, onBrokenPipe: @escaping @Sendable () -> Void) {
        self.ring = ring
        self.resampler = LinearResampler(inputRate: inputRate, outputRate: 16_000.0)
        self.onBrokenPipe = onBrokenPipe
        self.pcmOut.reserveCapacity(2048)
    }

    func updateInputRate(_ rate: Double) {
        queue.async { [weak self] in
            self?.resampler.configure(inputRate: rate, outputRate: 16_000.0)
        }
    }

    func start() {
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + .milliseconds(20), repeating: .milliseconds(20), leeway: .milliseconds(2))
        t.setEventHandler { [weak self] in
            self?.drainOnce()
        }
        timer = t
        t.resume()
    }

    func stop() {
        timer?.cancel()
        timer = nil
    }

    private func drainOnce() {
        let got = ring.drain(into: &scratch, maxFrames: scratch.count)
        if got > 0 {
            pcmOut.removeAll(keepingCapacity: true)
            resampler.process(monoInput: scratch, frameCount: got, output: &pcmOut)
            if !pcmOut.isEmpty {
                if !Self.writePcm16(pcmOut) {
                    onBrokenPipe()
                }
                return
            }
        }
        // Emit 20 ms silence heartbeat so VAD pause hangovers keep advancing
        if !Self.writePcm16(silenceTick) {
            onBrokenPipe()
        }
    }

    static func writePcm16(_ samples: [Int16]) -> Bool {
        return samples.withUnsafeBytes { rawBuf in
            guard let base = rawBuf.baseAddress else { return true }
            var remaining = rawBuf.count
            var offset = 0
            while remaining > 0 {
                let written = Darwin.write(STDOUT_FILENO, base.advanced(by: offset), remaining)
                if written <= 0 {
                    if written < 0 && errno == EINTR { continue }
                    return false
                }
                offset += written
                remaining -= written
            }
            return true
        }
    }
}

func emitStatus(_ tag: String, _ message: String) {
    let line = "\(tag) \(message)\n"
    if let data = line.data(using: .utf8) {
        FileHandle.standardError.write(data)
    }
}
