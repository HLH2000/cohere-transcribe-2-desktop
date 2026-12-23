import AVFoundation
import Foundation

/// Decodes local video/audio files (from PhotosPicker or Files app) into 16 kHz mono Float32 PCM using `AVAssetReader`.
public enum IOSMediaDecoder {
    public static let targetSampleRate: Double = 16_000

    public static func decodeTo16kMono(url: URL, onProgress: ((Double) -> Void)? = nil) async throws -> [Float] {
        let asset = AVURLAsset(url: url)
        let audioTracks = try await asset.loadTracks(withMediaType: .audio)
        guard !audioTracks.isEmpty else {
            throw NSError(
                domain: "com.cohere.transcribe.media",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "此檔案不包含音訊軌"]
            )
        }
        let durationSec = try await asset.load(.duration).seconds
        let reader = try AVAssetReader(asset: asset)

        let outputSettings: [String: Any] = [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVSampleRateKey: targetSampleRate,
            AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 32,
            AVLinearPCMIsFloatKey: true,
            AVLinearPCMIsBigEndianKey: false,
            AVLinearPCMIsNonInterleaved: false
        ]
        let output = AVAssetReaderAudioMixOutput(audioTracks: audioTracks, audioSettings: outputSettings)
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else {
            throw NSError(
                domain: "com.cohere.transcribe.media",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "無法建立音訊解碼輸出"]
            )
        }
        reader.add(output)
        guard reader.startReading() else {
            throw reader.error ?? NSError(domain: "com.cohere.transcribe.media", code: 3, userInfo: [NSLocalizedDescriptionKey: "無法開始讀取媒體檔案"])
        }

        var samples: [Float] = []
        if durationSec.isFinite && durationSec > 0 {
            samples.reserveCapacity(Int(durationSec * targetSampleRate))
        }

        while reader.status == .reading {
            if Task.isCancelled {
                reader.cancelReading()
                throw CancellationError()
            }
            guard let sb = output.copyNextSampleBuffer() else { break }
            if let block = CMSampleBufferGetDataBuffer(sb) {
                var totalLen = 0
                var dataPtr: UnsafeMutablePointer<Int8>?
                let status = CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &totalLen, dataPointerOut: &dataPtr)
                if status == kCMBlockBufferNoErr, let ptr = dataPtr, totalLen >= MemoryLayout<Float>.size {
                    let count = totalLen / MemoryLayout<Float>.size
                    ptr.withMemoryRebound(to: Float.self, capacity: count) { floatPtr in
                        samples.append(contentsOf: UnsafeBufferPointer(start: floatPtr, count: count))
                    }
                }
            }
            if durationSec.isFinite && durationSec > 0 {
                let pts = CMSampleBufferGetPresentationTimeStamp(sb).seconds
                if pts.isFinite {
                    onProgress?(min(1.0, max(0.0, pts / durationSec)))
                }
            }
        }

        if reader.status == .failed {
            throw reader.error ?? NSError(domain: "com.cohere.transcribe.media", code: 4, userInfo: [NSLocalizedDescriptionKey: "媒體音訊解碼失敗"])
        }
        onProgress?(1.0)
        return samples
    }
}
