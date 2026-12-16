// swift-tools-version:5.9
// CUT for Mac. Built with the Swift command line tools (no Xcode): see scripts/build-app.sh.
import PackageDescription

let package = Package(
    name: "CUT",
    platforms: [.macOS(.v14)],
    targets: [
        // The editing rules, without any UI or video code. Ported from :core's cut package.
        .target(name: "CutCore"),
        .executableTarget(name: "CUT", dependencies: ["CutCore"]),
        .testTarget(name: "CutCoreTests", dependencies: ["CutCore"]),
    ]
)
