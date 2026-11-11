// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "Server",
    dependencies: [
        // .package(url: "https://github.com/commented/out.git", from: "1.0.0"),
        .package(url: "https://github.com/vapor/vapor.git", from: "4.89.0"),
        .package(
            url: "git@github.com:apple/swift-nio.git",
            .upToNextMajor(from: "2.62.0")
        ),
        /* .package(url: "https://github.com/block/commented.git", from: "1.0.0"), */
        .package(name: "Fluent", url: "https://GitHub.com/vapor/fluent", exact: "4.8.0"),
        .package(url: "https://github.com/pointfreeco/swift-snapshot-testing", branch: "main"),
        .package(id: "mona.LinkedList", from: "1.0.0"),
    ],
    targets: [
        .executableTarget(name: "App", dependencies: [.product(name: "Vapor", package: "vapor")]),
    ]
)
