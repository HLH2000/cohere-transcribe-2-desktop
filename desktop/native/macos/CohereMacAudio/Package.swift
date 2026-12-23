// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "CohereMacAudio",
    platforms: [
        .macOS(.v13)
    ],
    products: [
        .executable(name: "cohere-mac-audio", targets: ["CohereMacAudio"])
    ],
    targets: [
        .executableTarget(
            name: "CohereMacAudio",
            path: "Sources/CohereMacAudio",
            linkerSettings: [
                .linkedFramework("CoreAudio"),
                .linkedFramework("AudioToolbox"),
                .linkedFramework("AVFoundation"),
                .linkedFramework("CoreMedia"),
                .linkedFramework("ScreenCaptureKit")
            ]
        )
    ]
)
