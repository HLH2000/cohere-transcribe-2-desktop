import AVFoundation
import CoreAudio
import Foundation

/// Captures microphone audio via AVAudioEngine and enumerates macOS Core Audio devices.
final class MicCapture: @unchecked Sendable {
    private let engine = AVAudioEngine()
    private let ring = AudioRingBuffer(capacity: 192_000)
    private var drainer: PcmStdoutDrainer?
    private let onFatalError: @Sendable (String) -> Void

    init(onFatalError: @escaping @Sendable (String) -> Void) {
        self.onFatalError = onFatalError
    }

    func start(deviceUID: String?) {
        let inputNode = engine.inputNode
        if let uid = deviceUID, !uid.isEmpty, uid != "default" {
            if let devID = Self.findDeviceID(byUID: uid), let audioUnit = inputNode.audioUnit {
                var target = devID
                AudioUnitSetProperty(
                    audioUnit,
                    kAudioOutputUnitProperty_CurrentDevice,
                    kAudioUnitScope_Global,
                    0,
                    &target,
                    UInt32(MemoryLayout<AudioDeviceID>.size)
                )
            }
        }

        let format = inputNode.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            onFatalError("Invalid microphone audio format")
            return
        }

        let d = PcmStdoutDrainer(ring: ring, inputRate: format.sampleRate) {
            exit(0)
        }
        drainer = d
        d.start()

        let ringRef = self.ring
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
            guard let channelData = buffer.floatChannelData else { return }
            let frames = Int(buffer.frameLength)
            let ch = Int(buffer.format.channelCount)
            guard frames > 0, ch > 0 else { return }
            var ptrs: [UnsafePointer<Float>] = []
            ptrs.reserveCapacity(ch)
            for c in 0..<ch {
                ptrs.append(UnsafePointer(channelData[c]))
            }
            ringRef.writeNonInterleavedFloat(pointers: ptrs, frameCount: frames)
        }

        do {
            engine.prepare()
            try engine.start()
            emitStatus("@READY", "backend=av_audio_engine_mic rate=\(Int(format.sampleRate)) ch=\(format.channelCount)")
            emitStatus("@DEVICE", deviceUID ?? "macOS Default Microphone")
        } catch {
            onFatalError("AVAudioEngine mic start failed: \(error.localizedDescription)")
        }
    }

    func stop() {
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        drainer?.stop()
        drainer = nil
    }

    static func listDevicesJson() -> String {
        var addr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDevices,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var size: UInt32 = 0
        guard AudioObjectGetPropertyDataSize(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size) == noErr else {
            return "{\"outputs\":[],\"inputs\":[]}"
        }
        let count = Int(size) / MemoryLayout<AudioDeviceID>.size
        var devices = [AudioDeviceID](repeating: 0, count: count)
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &devices) == noErr else {
            return "{\"outputs\":[],\"inputs\":[]}"
        }

        let defaultOut = readDefaultDevice(selector: kAudioHardwarePropertyDefaultOutputDevice)
        let defaultIn = readDefaultDevice(selector: kAudioHardwarePropertyDefaultInputDevice)

        var outputs: [[String: Any]] = []
        var inputs: [[String: Any]] = []

        for dev in devices {
            guard let uid = readStringProperty(dev, selector: kAudioDevicePropertyDeviceUID) else { continue }
            let name = readStringProperty(dev, selector: kAudioObjectPropertyName) ?? uid
            if hasStreams(dev, scope: kAudioDevicePropertyScopeOutput) {
                outputs.append([
                    "id": uid,
                    "name": name,
                    "isOutput": true,
                    "isDefault": dev == defaultOut
                ])
            }
            if hasStreams(dev, scope: kAudioDevicePropertyScopeInput) {
                inputs.append([
                    "id": uid,
                    "name": name,
                    "isOutput": false,
                    "isDefault": dev == defaultIn
                ])
            }
        }

        let payload: [String: Any] = ["outputs": outputs, "inputs": inputs]
        if let data = try? JSONSerialization.data(withJSONObject: payload, options: []),
           let str = String(data: data, encoding: .utf8) {
            return str
        }
        return "{\"outputs\":[],\"inputs\":[]}"
    }

    private static func findDeviceID(byUID targetUID: String) -> AudioDeviceID? {
        var addr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDevices,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var size: UInt32 = 0
        guard AudioObjectGetPropertyDataSize(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size) == noErr else {
            return nil
        }
        let count = Int(size) / MemoryLayout<AudioDeviceID>.size
        var devices = [AudioDeviceID](repeating: 0, count: count)
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &devices) == noErr else {
            return nil
        }
        return devices.first { readStringProperty($0, selector: kAudioDevicePropertyDeviceUID) == targetUID }
    }

    private static func readDefaultDevice(selector: AudioObjectPropertySelector) -> AudioDeviceID {
        var addr = AudioObjectPropertyAddress(
            mSelector: selector,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var devID: AudioDeviceID = kAudioObjectUnknown
        var size = UInt32(MemoryLayout<AudioDeviceID>.size)
        _ = AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &devID)
        return devID
    }

    private static func readStringProperty(_ dev: AudioDeviceID, selector: AudioObjectPropertySelector) -> String? {
        var addr = AudioObjectPropertyAddress(
            mSelector: selector,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var value: CFString?
        var size = UInt32(MemoryLayout<CFString?>.size)
        let status = withUnsafeMutablePointer(to: &value) { ptr in
            AudioObjectGetPropertyData(dev, &addr, 0, nil, &size, ptr)
        }
        guard status == noErr, let cfStr = value else { return nil }
        return cfStr as String
    }

    private static func hasStreams(_ dev: AudioDeviceID, scope: AudioObjectPropertyScope) -> Bool {
        var addr = AudioObjectPropertyAddress(
            mSelector: kAudioDevicePropertyStreams,
            mScope: scope,
            mElement: kAudioObjectPropertyElementMain
        )
        var size: UInt32 = 0
        guard AudioObjectGetPropertyDataSize(dev, &addr, 0, nil, &size) == noErr else { return false }
        return size > 0
    }
}
