// swift-tools-version:5.7
import PackageDescription

let base = "https://github.com/apple"
let package = Package(
    name: "Lib",
    dependencies: [
        .package(url: "https://github.com/apple/swift-collections.git", from: "1.0.0"),
        .package(url: "\(base)/swift-algorithms.git", from: "1.0.0"),
    ]
)
