import Darwin
import Foundation

struct CohereMacAudioCLI {
    static func main() {
        signal(SIGPIPE, SIG_IGN)
        let args = Array(CommandLine.arguments.dropFirst())

        if args.isEmpty || args.contains("--help") || args.contains("-h") {
            printUsage()
            exit(args.isEmpty ? 1 : 0)
        }
        if args.contains("--version") {
            print("cohere-mac-audio 1.0.0")
            exit(0)
        }
        if args.contains("--list-devices") {
            print(MicCapture.listDevicesJson())
            fflush(stdout)
            exit(0)
        }

        var mode = ""
        var deviceUID: String?
        var excludePids: [pid_t] = []
        var decodePath: String?
        var translateDaemon = false

        var i = 0
        while i < args.count {
            let arg = args[i]
            switch arg {
            case "--mode":
                if i + 1 < args.count { mode = args[i + 1]; i += 1 }
            case "--device":
                if i + 1 < args.count { deviceUID = args[i + 1]; i += 1 }
            case "--exclude-pid":
                if i + 1 < args.count, let pid = Int32(args[i + 1]) {
                    excludePids.append(pid)
                    i += 1
                }
            case "--decode-file":
                if i + 1 < args.count { decodePath = args[i + 1]; i += 1 }
            case "--translate-daemon":
                translateDaemon = true
            default:
                emitStatus("@ERROR", "Unknown argument: \(arg)")
                exit(1)
            }
            i += 1
        }

        if translateDaemon {
            let sem = DispatchSemaphore(value: 0)
            var code: Int32 = 0
            Task {
                code = await AppleTranslationBridge.runDaemon()
                sem.signal()
            }
            sem.wait()
            exit(code)
        }

        if let path = decodePath {
            let sem = DispatchSemaphore(value: 0)
            var code: Int32 = 0
            Task {
                code = await MediaFileDecoder.decodeToStdout(path: path)
                sem.signal()
            }
            sem.wait()
            exit(code)
        }

        switch mode {
        case "system", "loopback":
            if #available(macOS 14.2, *) {
                let capture = CoreAudioTapCapture(excludedPids: excludePids) { msg in
                    emitStatus("@ERROR", msg)
                    exit(2)
                }
                capture.start()
                let stopSource = makeSignalStopSource {
                    capture.stop()
                    exit(0)
                }
                withExtendedLifetime(stopSource) {
                    RunLoop.main.run()
                }
            } else {
                let fallback = ScreenCaptureKitFallback { msg in
                    emitStatus("@ERROR", msg)
                    exit(2)
                }
                fallback.start()
                let stopSource = makeSignalStopSource {
                    fallback.stop()
                    exit(0)
                }
                withExtendedLifetime(stopSource) {
                    RunLoop.main.run()
                }
            }
        case "mic", "microphone":
            let mic = MicCapture { msg in
                emitStatus("@ERROR", msg)
                exit(2)
            }
            mic.start(deviceUID: deviceUID)
            let stopSource = makeSignalStopSource {
                mic.stop()
                exit(0)
            }
            withExtendedLifetime(stopSource) {
                RunLoop.main.run()
            }
        default:
            emitStatus("@ERROR", "Missing or invalid --mode: \(mode)")
            printUsage()
            exit(1)
        }
    }

    private static func makeSignalStopSource(_ onStop: @escaping () -> Void) -> [DispatchSourceSignal] {
        signal(SIGTERM, SIG_IGN)
        signal(SIGINT, SIG_IGN)
        let queue = DispatchQueue(label: "com.cohere.mac.audio.signals")
        let term = DispatchSource.makeSignalSource(signal: SIGTERM, queue: queue)
        term.setEventHandler(handler: onStop)
        term.resume()
        let intr = DispatchSource.makeSignalSource(signal: SIGINT, queue: queue)
        intr.setEventHandler(handler: onStop)
        intr.resume()
        return [term, intr]
    }

    private static func printUsage() {
        let usage = """
        cohere-mac-audio v1.0.0
        Usage:
          cohere-mac-audio --mode system [--exclude-pid <pid>]
          cohere-mac-audio --mode mic [--device <uid|default>]
          cohere-mac-audio --list-devices
          cohere-mac-audio --decode-file <path>
          cohere-mac-audio --translate-daemon
          cohere-mac-audio --version
        """
        FileHandle.standardError.write((usage + "\n").data(using: .utf8)!)
    }
}

CohereMacAudioCLI.main()
