// swift-tools-version:6.0
import PackageDescription

let package = Package(
    name: "Interchange",
    platforms: [.macOS(.v14)],
    targets: [
        .executableTarget(name: "Interchange", path: "Sources/Interchange"),
        .testTarget(name: "InterchangeTests", dependencies: ["Interchange"], path: "Tests/InterchangeTests"),
    ],
    swiftLanguageModes: [.v5]
)
