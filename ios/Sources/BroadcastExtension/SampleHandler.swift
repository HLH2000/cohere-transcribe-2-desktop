import CoreMedia
import Foundation
import Network
import ReplayKit

/// Ultra-lightweight ReplayKit Broadcast Upload Extension (<15 MB RSS).
/// Captures `.audioApp` PCM buffers, converts them to 16 kHz mono Int16 LE frames,
/// and streams them over loopback TCP `127.0.0.1:45821` to the host app.
final class SampleHandler: RPBroadcastSampleHandler {
    private let queue = DispatchQueue(label: "com.cohere.transcribe.broadcast.pcm", qos: .userInteractive)
    private var connection: NWConnection?
    private var isConnected = false
    private var isStopping = false
    private var inflightSends = 0
    private let maxInflightSends = 6
    private var lastReconnectAttempt: CFAbsoluteTime = 0

    // Resampling state (linear interpolation to 16 kHz mono)
    private var resamplePhase: Double = 0
    private var outBuffer: [Float] = []
    private let chunkSize = 512

    override func broadcastStarted(withSetupInfo setupInfo: [String: NSObject]?) {
        queue.async { [weak self] in
            self?.isStopping = false
            self?.resamplePhase = 0
            self?.outBuffer.removeAll(keepingCapacity: true)
            self?.connectLoopback()
        }
    }

    override func broadcastPaused() {
        // Keep connection open; host app handles silence smoothly.
    }

    override func broadcastResumed() {
        queue.async { [weak self] in
            guard let self, !self.isStopping, self.connection == nil else { return }
            self.connectLoopback()
        }
    }

    override func broadcastFinished() {
        queue.async { [weak self] in
            guard let self else { return }
            self.isStopping = true
            self.isConnected = false
            self.connection?.cancel()
            self.connection = nil
            self.outBuffer.removeAll(keepingCapacity: false)
        }
    }

    override func processSampleBuffer(_ sampleBuffer: CMSampleBuffer, with sampleBufferType: RPSampleBufferType) {
        // Drop video and mic buffers immediately to keep RAM strictly below the 50 MB Jetsam cap.
        guard sampleBufferType == .audioApp else { return }
        guard let monoSamples = extractMonoFloatAndSourceRate(from: sampleBuffer) else { return }

        queue.async { [weak self] in
            guard let self, !self.isStopping else { return }
            self.ensureConnectionIfNeeded()
            guard self.isConnected, self.inflightSends < self.maxInflightSends else { return }

            let (srcMono, srcRate) = monoSamples
            self.appendResampled(srcMono, sourceRate: srcRate)
            self.flushChunks()
        }
    }

    private func connectLoopback() {
        connection?.cancel()
        isConnected = false
        inflightSends = 0
        lastReconnectAttempt = CFAbsoluteTimeGetCurrent()

        guard let port = NWEndpoint.Port(rawValue: BroadcastPcmProtocol.port) else { return }
        let conn = NWConnection(host: NWEndpoint.Host(BroadcastPcmProtocol.host), port: port, using: .tcp)
        conn.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                self.isConnected = true
            case .waiting, .failed, .cancelled:
                self.isConnected = false
                if self.connection === conn {
                    conn.cancel()
                    self.connection = nil
                }
            default:
                break
            }
        }
        connection = conn
        conn.start(queue: queue)
    }

    private func ensureConnectionIfNeeded() {
        if connection != nil { return }
        let now = CFAbsoluteTimeGetCurrent()
        if now - lastReconnectAttempt >= 1.0 {
            connectLoopback()
        }
    }

    private func extractMonoFloatAndSourceRate(from sampleBuffer: CMSampleBuffer) -> ([Float], Double)? {
        autoreleasepool {
            guard let formatDesc = CMSampleBufferGetFormatDescription(sampleBuffer),
                  let asbdPtr = CMAudioFormatDescriptionGetStreamBasicDescription(formatDesc) else {
                return nil
            }
            let asbd = asbdPtr.pointee
            guard asbd.mFormatID == kAudioFormatLinearPCM, asbd.mSampleRate > 0 else { return nil }

            let numFrames = CMSampleBufferGetNumSamples(sampleBuffer)
            guard numFrames > 0 else { return nil }

            let isFloat = (asbd.mFormatFlags & kAudioFormatFlagIsFloat) != 0
            let isNonInterleaved = (asbd.mFormatFlags & kAudioFormatFlagIsNonInterleaved) != 0
            let isBigEndian = (asbd.mFormatFlags & kAudioFormatFlagIsBigEndian) != 0
            let channels = max(1, Int(asbd.mChannelsPerFrame))
            let bits = Int(asbd.mBitsPerChannel)

            var blockBuffer: CMBlockBuffer?
            var ablSizeNeeded = 0
            CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
                sampleBuffer,
                bufferListSizeNeededOut: &ablSizeNeeded,
                bufferListOut: nil,
                bufferListSize: 0,
                blockBufferAllocator: nil,
                blockBufferMemoryAllocator: nil,
                flags: 0,
                blockBufferOut: nil
            )
            guard ablSizeNeeded > 0 else { return nil }

            let ablRaw = UnsafeMutableRawPointer.allocate(byteCount: ablSizeNeeded, alignment: MemoryLayout<AudioBufferList>.alignment)
            defer { ablRaw.deallocate() }
            let ablPtr = ablRaw.assumingMemoryBound(to: AudioBufferList.self)

            let status = CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
                sampleBuffer,
                bufferListSizeNeededOut: nil,
                bufferListOut: ablPtr,
                bufferListSize: ablSizeNeeded,
                blockBufferAllocator: nil,
                blockBufferMemoryAllocator: nil,
                flags: kCMSampleBufferFlag_AudioBufferList_Assure16ByteAlignment,
                blockBufferOut: &blockBuffer
            )
            guard status == noErr else { return nil }

            return withExtendedLifetime(blockBuffer) {
                let buffers = UnsafeMutableAudioBufferListPointer(ablPtr)
                guard !buffers.isEmpty else { return nil }

                var mono = Array(repeating: Float(0), count: numFrames)

                if isFloat && bits == 32 {
                    if isNonInterleaved {
                        let scale = 1.0 / Float(buffers.count)
                        for buf in buffers {
                            guard let mData = buf.mData else { continue }
                            let count = min(numFrames, Int(buf.mDataByteSize) / MemoryLayout<Float>.size)
                            let raw = mData.assumingMemoryBound(to: Float.self)
                            for i in 0..<count {
                                mono[i] += raw[i] * scale
                            }
                        }
                    } else {
                        guard let mData = buffers[0].mData else { return nil }
                        let totalFloats = Int(buffers[0].mDataByteSize) / MemoryLayout<Float>.size
                        let availableFrames = min(numFrames, totalFloats / channels)
                        let raw = mData.assumingMemoryBound(to: Float.self)
                        let scale = 1.0 / Float(channels)
                        for i in 0..<availableFrames {
                            var sum: Float = 0
                            let base = i * channels
                            for c in 0..<channels { sum += raw[base + c] }
                            mono[i] = sum * scale
                        }
                    }
                } else if !isFloat && bits == 16 {
                    func readInt16(_ ptr: UnsafePointer<UInt16>, idx: Int) -> Float {
                        let bitsVal = isBigEndian ? UInt16(bigEndian: ptr[idx]) : UInt16(littleEndian: ptr[idx])
                        return Float(Int16(bitPattern: bitsVal)) / 32_768.0
                    }
                    if isNonInterleaved {
                        let scale = 1.0 / Float(buffers.count)
                        for buf in buffers {
                            guard let mData = buf.mData else { continue }
                            let count = min(numFrames, Int(buf.mDataByteSize) / MemoryLayout<UInt16>.size)
                            let raw = mData.assumingMemoryBound(to: UInt16.self)
                            for i in 0..<count {
                                mono[i] += readInt16(raw, idx: i) * scale
                            }
                        }
                    } else {
                        guard let mData = buffers[0].mData else { return nil }
                        let totalShorts = Int(buffers[0].mDataByteSize) / MemoryLayout<UInt16>.size
                        let availableFrames = min(numFrames, totalShorts / channels)
                        let raw = mData.assumingMemoryBound(to: UInt16.self)
                        let scale = 1.0 / Float(channels)
                        for i in 0..<availableFrames {
                            var sum: Float = 0
                            let base = i * channels
                            for c in 0..<channels { sum += readInt16(raw, idx: base + c) }
                            mono[i] = sum * scale
                        }
                    }
                } else if !isFloat && bits == 32 {
                    func readInt32(_ ptr: UnsafePointer<UInt32>, idx: Int) -> Float {
                        let bitsVal = isBigEndian ? UInt32(bigEndian: ptr[idx]) : UInt32(littleEndian: ptr[idx])
                        return Float(Int32(bitPattern: bitsVal)) / 2_147_483_648.0
                    }
                    if isNonInterleaved {
                        let scale = 1.0 / Float(buffers.count)
                        for buf in buffers {
                            guard let mData = buf.mData else { continue }
                            let count = min(numFrames, Int(buf.mDataByteSize) / MemoryLayout<UInt32>.size)
                            let raw = mData.assumingMemoryBound(to: UInt32.self)
                            for i in 0..<count {
                                mono[i] += readInt32(raw, idx: i) * scale
                            }
                        }
                    } else {
                        guard let mData = buffers[0].mData else { return nil }
                        let totalInts = Int(buffers[0].mDataByteSize) / MemoryLayout<UInt32>.size
                        let availableFrames = min(numFrames, totalInts / channels)
                        let raw = mData.assumingMemoryBound(to: UInt32.self)
                        let scale = 1.0 / Float(channels)
                        for i in 0..<availableFrames {
                            var sum: Float = 0
                            let base = i * channels
                            for c in 0..<channels { sum += readInt32(raw, idx: base + c) }
                            mono[i] = sum * scale
                        }
                    }
                } else {
                    return nil
                }

                return (mono, asbd.mSampleRate)
            }
        }
    }

    private func appendResampled(_ input: [Float], sourceRate: Double) {
        guard !input.isEmpty else { return }
        let targetRate = Double(BroadcastPcmProtocol.targetSampleRate)
        if abs(sourceRate - targetRate) < 1.0 {
            outBuffer.append(contentsOf: input)
            return
        }
        let step = sourceRate / targetRate
        var pos = resamplePhase
        let count = input.count
        while pos < Double(count) {
            let idx = Int(pos)
            let frac = Float(pos - Double(idx))
            let s0 = input[idx]
            let s1 = (idx + 1 < count) ? input[idx + 1] : s0
            outBuffer.append(s0 + (s1 - s0) * frac)
            pos += step
        }
        resamplePhase = pos - Double(count)
    }

    private func flushChunks() {
        guard let conn = connection, isConnected else { return }
        while outBuffer.count >= chunkSize && inflightSends < maxInflightSends {
            let slice = Array(outBuffer.prefix(chunkSize))
            outBuffer.removeFirst(chunkSize)
            let packet = BroadcastPcmProtocol.encodeFrame(samples: slice, sampleRate: BroadcastPcmProtocol.targetSampleRate, channels: 1)
            inflightSends += 1
            conn.send(content: packet, completion: .contentProcessed { [weak self] _ in
                guard let self else { return }
                self.inflightSends = max(0, self.inflightSends - 1)
            })
        }
        if outBuffer.count > chunkSize * 12 {
            outBuffer.removeFirst(outBuffer.count - chunkSize * 4)
        }
    }
}
