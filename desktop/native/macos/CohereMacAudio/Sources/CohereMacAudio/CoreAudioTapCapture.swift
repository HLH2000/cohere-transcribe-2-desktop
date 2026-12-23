import AudioToolbox
import CoreAudio
import Foundation

/// Captures system-wide audio output on macOS 14.2+ using Core Audio Process Taps
/// (no virtual audio driver and no Screen Recording permission required).
@available(macOS 14.2, *)
final class CoreAudioTapCapture: @unchecked Sendable {
    private let controlQueue = DispatchQueue(label: "com.cohere.mac.audio.tap.control")
    private let ring = AudioRingBuffer(capacity: 192_000)
    private var drainer: PcmStdoutDrainer?
    private let excludedPids: [pid_t]
    private let onFatalError: @Sendable (String) -> Void

    private var tapID: AudioObjectID = kAudioObjectUnknown
    private var aggregateDeviceID: AudioObjectID = kAudioObjectUnknown
    private var ioProcID: AudioDeviceIOProcID?
    private var currentSampleRate: Double = 48_000.0
    private var isRunning = false

    private var outputListenerBlock: AudioObjectPropertyListenerBlock?
    private var inputListenerBlock: AudioObjectPropertyListenerBlock?

    init(excludedPids: [pid_t], onFatalError: @escaping @Sendable (String) -> Void) {
        var pids = Set(excludedPids.filter { $0 > 0 })
        pids.insert(getpid())
        self.excludedPids = Array(pids)
        self.onFatalError = onFatalError
    }

    func start() {
        controlQueue.async { [weak self] in
            guard let self else { return }
            self.installDeviceListeners()
            self.setupPipeline()
        }
    }

    func stop() {
        controlQueue.sync {
            removeDeviceListeners()
            teardownPipeline()
            drainer?.stop()
            drainer = nil
        }
    }

    private func setupPipeline() {
        teardownPipeline()

        var excludedObjects: [AudioObjectID] = []
        for pid in excludedPids {
            if let obj = translatePidToProcessObject(pid) {
                excludedObjects.append(obj)
            }
        }

        let tapDesc = CATapDescription(stereoGlobalTapButExcludeProcesses: excludedObjects)
        tapDesc.name = "CohereTranscribe2SystemTap"
        tapDesc.muteBehavior = .unmuted
        tapDesc.isPrivate = true
        let tapUUID = UUID()
        tapDesc.uuid = tapUUID

        var createdTap: AudioObjectID = kAudioObjectUnknown
        let tapStatus = AudioHardwareCreateProcessTap(tapDesc, &createdTap)
        guard tapStatus == noErr, createdTap != kAudioObjectUnknown else {
            onFatalError("AudioHardwareCreateProcessTap failed (OSStatus=\(tapStatus))")
            return
        }
        self.tapID = createdTap

        // Read the output device UID so the private aggregate device shares its clock.
        guard let outputUID = readDefaultOutputDeviceUID() else {
            onFatalError("Cannot read default output device UID")
            teardownPipeline()
            return
        }

        let aggUID = "com.cohere.transcribe.tap.\(UUID().uuidString)"
        let aggregateDesc: [String: Any] = [
            kAudioAggregateDeviceNameKey: "CohereTranscribe2Tap",
            kAudioAggregateDeviceUIDKey: aggUID,
            kAudioAggregateDeviceMainSubDeviceKey: outputUID,
            kAudioAggregateDeviceClockDeviceKey: outputUID,
            kAudioAggregateDeviceIsPrivateKey: true,
            kAudioAggregateDeviceIsStackedKey: false,
            kAudioAggregateDeviceTapAutoStartKey: true,
            kAudioAggregateDeviceSubDeviceListKey: [
                [kAudioSubDeviceUIDKey: outputUID]
            ],
            kAudioAggregateDeviceTapListKey: [
                [
                    kAudioSubTapUIDKey: tapUUID.uuidString,
                    kAudioSubTapDriftCompensationKey: true
                ]
            ]
        ]

        var createdAgg: AudioObjectID = kAudioObjectUnknown
        let aggStatus = AudioHardwareCreateAggregateDevice(aggregateDesc as CFDictionary, &createdAgg)
        guard aggStatus == noErr, createdAgg != kAudioObjectUnknown else {
            onFatalError("AudioHardwareCreateAggregateDevice failed (OSStatus=\(aggStatus))")
            teardownPipeline()
            return
        }
        self.aggregateDeviceID = createdAgg

        var asbd = readTapStreamFormat(tapID: createdTap) ?? AudioStreamBasicDescription(
            mSampleRate: 48_000.0,
            mFormatID: kAudioFormatLinearPCM,
            mFormatFlags: kAudioFormatFlagIsFloat,
            mBytesPerPacket: 8,
            mFramesPerPacket: 1,
            mBytesPerFrame: 8,
            mChannelsPerFrame: 2,
            mBitsPerChannel: 32,
            mReserved: 0
        )
        if asbd.mSampleRate <= 0 {
            asbd.mSampleRate = 48_000.0
        }
        currentSampleRate = asbd.mSampleRate

        if drainer == nil {
            let d = PcmStdoutDrainer(ring: ring, inputRate: currentSampleRate) {
                exit(0)
            }
            drainer = d
            d.start()
        } else {
            drainer?.updateInputRate(currentSampleRate)
        }

        let ringRef = self.ring
        let isFloat = (asbd.mFormatFlags & kAudioFormatFlagIsFloat) != 0
        let isNonInterleaved = (asbd.mFormatFlags & kAudioFormatFlagIsNonInterleaved) != 0

        var createdProc: AudioDeviceIOProcID?
        let procStatus = AudioDeviceCreateIOProcIDWithBlock(&createdProc, createdAgg, nil) { @Sendable _, inInputData, _, _, _ in
            // Pure real-time callback: NO allocations, NO logging, NO file/stdout I/O.
            guard isFloat else { return }
            let abl = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: inInputData))
            guard !abl.isEmpty else { return }
            if isNonInterleaved || abl.count > 1 {
                guard let first = abl.first, let raw0 = first.mData else { return }
                let frameCount = Int(first.mDataByteSize) / MemoryLayout<Float>.size
                guard frameCount > 0 else { return }
                let p0 = raw0.assumingMemoryBound(to: Float.self)
                if abl.count >= 2, let raw1 = abl[1].mData {
                    let p1 = raw1.assumingMemoryBound(to: Float.self)
                    ringRef.writeNonInterleavedPair(left: p0, right: p1, frameCount: frameCount)
                } else {
                    ringRef.writeInterleavedFloat(data: p0, frameCount: frameCount, channels: 1)
                }
            } else if let buf = abl.first, let raw = buf.mData {
                let channels = max(1, Int(buf.mNumberChannels))
                let frameCount = Int(buf.mDataByteSize) / (MemoryLayout<Float>.size * channels)
                ringRef.writeInterleavedFloat(
                    data: raw.assumingMemoryBound(to: Float.self),
                    frameCount: frameCount,
                    channels: channels
                )
            }
        }

        guard procStatus == noErr, let validProc = createdProc else {
            onFatalError("AudioDeviceCreateIOProcIDWithBlock failed (OSStatus=\(procStatus))")
            teardownPipeline()
            return
        }
        self.ioProcID = validProc

        let startStatus = AudioDeviceStart(createdAgg, validProc)
        guard startStatus == noErr else {
            onFatalError("AudioDeviceStart failed (OSStatus=\(startStatus))")
            teardownPipeline()
            return
        }

        isRunning = true
        emitStatus("@READY", "backend=coreaudio_tap rate=\(Int(currentSampleRate))")
        emitStatus("@DEVICE", "macOS Default Output")
    }

    private func teardownPipeline() {
        // Strict teardown order: stop -> destroy IOProc -> destroy aggregate -> destroy tap
        let agg = aggregateDeviceID
        let proc = ioProcID
        let tap = tapID

        isRunning = false
        ioProcID = nil
        aggregateDeviceID = kAudioObjectUnknown
        tapID = kAudioObjectUnknown

        if agg != kAudioObjectUnknown, let proc {
            AudioDeviceStop(agg, proc)
            AudioDeviceDestroyIOProcID(agg, proc)
        }
        if agg != kAudioObjectUnknown {
            AudioHardwareDestroyAggregateDevice(agg)
        }
        if tap != kAudioObjectUnknown {
            AudioHardwareDestroyProcessTap(tap)
        }
    }

    private func installDeviceListeners() {
        let outBlock: AudioObjectPropertyListenerBlock = { [weak self] _, _ in
            guard let self else { return }
            self.controlQueue.asyncAfter(deadline: .now() + .milliseconds(150)) {
                emitStatus("@WARN", "Default output device changed, rebuilding Core Audio tap...")
                self.setupPipeline()
            }
        }
        var outAddr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDefaultOutputDevice,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        AudioObjectAddPropertyListenerBlock(
            AudioObjectID(kAudioObjectSystemObject),
            &outAddr,
            controlQueue,
            outBlock
        )
        outputListenerBlock = outBlock

        let inBlock: AudioObjectPropertyListenerBlock = { [weak self] _, _ in
            guard let self else { return }
            self.controlQueue.asyncAfter(deadline: .now() + .milliseconds(250)) {
                if self.isRunning {
                    emitStatus("@WARN", "Default input device changed, refreshing Core Audio tap...")
                    self.setupPipeline()
                }
            }
        }
        var inAddr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDefaultInputDevice,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        AudioObjectAddPropertyListenerBlock(
            AudioObjectID(kAudioObjectSystemObject),
            &inAddr,
            controlQueue,
            inBlock
        )
        inputListenerBlock = inBlock
    }

    private func removeDeviceListeners() {
        if let outBlock = outputListenerBlock {
            var outAddr = AudioObjectPropertyAddress(
                mSelector: kAudioHardwarePropertyDefaultOutputDevice,
                mScope: kAudioObjectPropertyScopeGlobal,
                mElement: kAudioObjectPropertyElementMain
            )
            AudioObjectRemovePropertyListenerBlock(
                AudioObjectID(kAudioObjectSystemObject),
                &outAddr,
                controlQueue,
                outBlock
            )
            outputListenerBlock = nil
        }
        if let inBlock = inputListenerBlock {
            var inAddr = AudioObjectPropertyAddress(
                mSelector: kAudioHardwarePropertyDefaultInputDevice,
                mScope: kAudioObjectPropertyScopeGlobal,
                mElement: kAudioObjectPropertyElementMain
            )
            AudioObjectRemovePropertyListenerBlock(
                AudioObjectID(kAudioObjectSystemObject),
                &inAddr,
                controlQueue,
                inBlock
            )
            inputListenerBlock = nil
        }
    }

    private func translatePidToProcessObject(_ pid: pid_t) -> AudioObjectID? {
        var address = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyTranslatePIDToProcessObject,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var targetPid = pid
        var objID: AudioObjectID = kAudioObjectUnknown
        var size = UInt32(MemoryLayout<AudioObjectID>.size)
        let status = AudioObjectGetPropertyData(
            AudioObjectID(kAudioObjectSystemObject),
            &address,
            UInt32(MemoryLayout<pid_t>.size),
            &targetPid,
            &size,
            &objID
        )
        if status == noErr && objID != kAudioObjectUnknown {
            return objID
        }
        return nil
    }

    private func readDefaultOutputDeviceUID() -> String? {
        var devAddr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDefaultOutputDevice,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var devID: AudioDeviceID = kAudioObjectUnknown
        var devSize = UInt32(MemoryLayout<AudioDeviceID>.size)
        guard AudioObjectGetPropertyData(
            AudioObjectID(kAudioObjectSystemObject),
            &devAddr,
            0,
            nil,
            &devSize,
            &devID
        ) == noErr, devID != kAudioObjectUnknown else {
            return nil
        }

        var uidAddr = AudioObjectPropertyAddress(
            mSelector: kAudioDevicePropertyDeviceUID,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var uid: CFString?
        var uidSize = UInt32(MemoryLayout<CFString?>.size)
        let status = withUnsafeMutablePointer(to: &uid) { ptr in
            AudioObjectGetPropertyData(devID, &uidAddr, 0, nil, &uidSize, ptr)
        }
        guard status == noErr, let cfUID = uid else { return nil }
        return cfUID as String
    }

    private func readTapStreamFormat(tapID: AudioObjectID) -> AudioStreamBasicDescription? {
        var addr = AudioObjectPropertyAddress(
            mSelector: kAudioTapPropertyFormat,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        var asbd = AudioStreamBasicDescription()
        var size = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
        let status = AudioObjectGetPropertyData(tapID, &addr, 0, nil, &size, &asbd)
        return status == noErr ? asbd : nil
    }
}
