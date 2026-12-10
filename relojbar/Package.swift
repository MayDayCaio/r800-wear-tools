// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "Reloj",
    platforms: [.macOS(.v14)],
    targets: [
        .target(name: "RelojCore"),
        .executableTarget(name: "Reloj", dependencies: ["RelojCore"]),
        .testTarget(name: "RelojCoreTests", dependencies: ["RelojCore"]),
    ]
)
