import AVFoundation
import CoreMedia
import Foundation

/// Decodes video/audio files (mp4, mov, m4a, mp3, wav, flac, aac) via AVAssetReader
/// directly to 16 kHz mono Int16 LE PCM on stdout without external ffmpeg dependencies.
enum MediaFileDecoder {
    static func decodeToStdout(path: String) async -> Int32 {
        let url = URL(fileURLWithPath: path)
        guard FileManager.default.fileExists(atPath: url.path) else {
            emitStatus("@ERROR", "File not found: \(path)")
            return 1
        }

        let asset = AVURLAsset(url: url)
        do {
            let tracks = try await asset.loadTracks(withMediaType: .audio)
            guard let audioTrack = tracks.first else {
                emitStatus("@ERROR", "No audio track found in media file")
                return 2
            }

            let reader = try AVAssetReader(asset: asset)
            let outputSettings: [String: Any] = [
                AVFormatIDKey: kAudioFormatLinearPCM,
                AVSampleRateKey: 16_000,
                AVNumberOfChannelsKey: 1,
                AVLinearPCMBitDepthKey: 16,
                AVLinearPCMIsFloatKey: false,
                AVLinearPCMIsBigEndianKey: false,
                AVLinearPCMIsNonInterleaved: false
            ]
            let output = AVAssetReaderTrackOutput(track: audioTrack, outputSettings: outputSettings)
            output.alwaysCopiesSampleData = false
            guard reader.canAdd(output) else {
                emitStatus("@ERROR", "AVAssetReader cannot add audio track output")
                return 3
            }
            reader.add(output)
            guard reader.startReading() else {
                emitStatus("@ERROR", "AVAssetReader failed to start: \(reader.error?.localizedDescription ?? "unknown")")
                return 4
            }

            emitStatus("@READY", "backend=av_asset_reader rate=16000 ch=1")

            while let sampleBuffer = output.copyNextSampleBuffer() {
                defer { CMSampleBufferInvalidate(sampleBuffer) }
                guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer) else { continue }
                let length = CMBlockBufferGetDataLength(blockBuffer)
                guard length > 0 else { continue }
                var pcmData = Data(count: length)
                let copyStatus = pcmData.withUnsafeMutableBytes { rawBuf -> OSStatus in
                    guard let base = rawBuf.baseAddress else { return -1 }
                    return CMBlockBufferCopyDataBytes(blockBuffer, atOffset: 0, dataLength: length, destination: base)
                }
                guard copyStatus == kCMBlockBufferNoErr else { continue }
                let writeOk = pcmData.withUnsafeBytes { rawBuf -> Bool in
                    guard let base = rawBuf.baseAddress else { return true }
                    var remaining = rawBuf.count
                    var offset = 0
                    while remaining > 0 {
                        let w = Darwin.write(STDOUT_FILENO, base.advanced(by: offset), remaining)
                        if w <= 0 {
                            if w < 0 && errno == EINTR { continue }
                            return false
                        }
                        offset += w
                        remaining -= w
                    }
                    return true
                }
                if !writeOk { break }
            }

            if reader.status == .failed {
                emitStatus("@ERROR", "AVAssetReader failed: \(reader.error?.localizedDescription ?? "unknown")")
                return 5
            }
            return 0
        } catch {
            emitStatus("@ERROR", "Decode failed: \(error.localizedDescription)")
            return 6
        }
    }
}
