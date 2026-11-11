import Foundation

struct PinState: Decodable {
    let revision: String?
    let branch: String?
    let version: String?
}

struct FormatVersion: Decodable {
    let version: Int
}

struct ResolvedV1: Decodable {
    struct Container: Decodable {
        let pins: [Pin]
    }
    struct Pin: Decodable {
        let package: String
        let repositoryURL: String
        let state: PinState
    }
    let object: Container
}

struct ResolvedV2: Decodable {
    enum Kind: String, Decodable {
        case localSourceControl
        case remoteSourceControl
        case registry
    }
    struct Pin: Decodable {
        let identity: String
        let kind: Kind
        let location: String
        let state: PinState
    }
    let pins: [Pin]
}

struct OracleError: Error, CustomStringConvertible {
    let description: String
}

struct RemotePin {
    let location: String
    let version: String?
}

var records: [String] = []

func warn(_ path: String, _ message: String) {
    FileHandle.standardError.write("swift oracle: \(path): \(message)\n".data(using: .utf8)!)
}

func strippedRepositoryPath(_ path: String) -> String {
    var result = path
    while result.hasSuffix("/") { result.removeLast() }
    if result.lowercased().hasSuffix(".git") { result.removeLast(4) }
    while result.hasSuffix("/") { result.removeLast() }
    return result
}

func repositoryName(_ location: String) -> String? {
    let text = location.trimmingCharacters(in: .whitespacesAndNewlines)
    if text.hasPrefix("/") || text.hasPrefix(".") { return nil }
    if text.range(of: "^[A-Za-z][A-Za-z0-9+.-]*://", options: .regularExpression) != nil {
        guard let components = URLComponents(string: text), components.scheme?.lowercased() != "file",
              let host = components.host, !host.isEmpty else { return nil }
        return host.lowercased() + strippedRepositoryPath(components.percentEncodedPath)
    }
    let withoutQuery = String(text.prefix { $0 != "?" && $0 != "#" })
    let scp = try! NSRegularExpression(pattern: "^(?:[^@/]*@)?([^:/]+):([0-9]*)(/.*)?$|^(?:[^@/]*@)?([^:/]+):(.*)$|^(?:[^@/]*@)?([^:/]+)(/.*)?$")
    let range = NSRange(withoutQuery.startIndex..., in: withoutQuery)
    guard let match = scp.firstMatch(in: withoutQuery, range: range) else { return nil }
    func group(_ index: Int) -> String? {
        guard let groupRange = Range(match.range(at: index), in: withoutQuery) else { return nil }
        return String(withoutQuery[groupRange])
    }
    if let host = group(1) { return host.lowercased() + strippedRepositoryPath(group(3) ?? "") }
    if let host = group(4) { return host.lowercased() + strippedRepositoryPath("/" + (group(5) ?? "")) }
    if let host = group(6) { return host.lowercased() + strippedRepositoryPath(group(7) ?? "") }
    return nil
}

func remotePins(_ data: Data) throws -> [RemotePin] {
    let decoder = JSONDecoder()
    let format = try decoder.decode(FormatVersion.self, from: data).version
    switch format {
    case 1:
        return try decoder.decode(ResolvedV1.self, from: data).object.pins
            .filter { !$0.repositoryURL.hasPrefix("/") }
            .map { RemotePin(location: $0.repositoryURL, version: $0.state.version) }
    case 2, 3:
        return try decoder.decode(ResolvedV2.self, from: data).pins
            .filter { $0.kind == .remoteSourceControl }
            .map { RemotePin(location: $0.location, version: $0.state.version) }
    default:
        throw OracleError(description: "unsupported Package.resolved version \(format)")
    }
}

struct ManifestDependencies {
    var remoteNames: Set<String> = []
    var hasLocalPackage = false
}

func remoteLocations(_ location: Any?) -> [String] {
    guard let location = location as? [String: Any], let remote = location["remote"] as? [Any] else { return [] }
    return remote.compactMap { entry in
        if let text = entry as? String { return text }
        if let object = entry as? [String: Any] { return object["urlString"] as? String }
        return nil
    }
}

func manifestDependencies(_ repo: String, _ manifestPath: String) throws -> ManifestDependencies {
    let scratch = NSTemporaryDirectory() + "swift-oracle-" + UUID().uuidString
    try FileManager.default.createDirectory(atPath: scratch, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(atPath: scratch) }
    try FileManager.default.copyItem(atPath: repo + "/" + manifestPath, toPath: scratch + "/Package.swift")
    let process = Process()
    let output = Pipe()
    let errors = Pipe()
    process.executableURL = URL(fileURLWithPath: "/usr/bin/swift")
    process.arguments = ["package", "dump-package", "--package-path", scratch]
    process.standardOutput = output
    process.standardError = errors
    try process.run()
    let data = output.fileHandleForReading.readDataToEndOfFile()
    let errorText = String(decoding: errors.fileHandleForReading.readDataToEndOfFile(), as: UTF8.self)
    process.waitUntilExit()
    guard process.terminationStatus == 0 else {
        throw OracleError(description: "swift package dump-package failed: \(errorText.split(separator: "\n").first ?? "")")
    }
    guard let manifest = try JSONSerialization.jsonObject(with: data) as? [String: Any],
          let dependencies = manifest["dependencies"] as? [[String: Any]] else {
        throw OracleError(description: "dump-package printed no dependencies array")
    }
    var result = ManifestDependencies()
    for dependency in dependencies {
        if let sourceControl = dependency["sourceControl"] as? [[String: Any]] {
            for entry in sourceControl {
                for location in remoteLocations(entry["location"]) {
                    if let name = repositoryName(location) { result.remoteNames.insert(name.lowercased()) }
                }
                if let location = entry["location"] as? [String: Any], location["local"] != nil { result.hasLocalPackage = true }
            }
        }
        if dependency["fileSystem"] != nil { result.hasLocalPackage = true }
    }
    return result
}

func scan(_ repo: String, _ path: String) throws {
    let data = try Data(contentsOf: URL(fileURLWithPath: repo + "/" + path))
    let pins = try remotePins(data)
    let directory = path.contains("/") ? String(path[..<path.lastIndex(of: "/")!]) + "/" : ""
    var manifest: ManifestDependencies?
    if FileManager.default.fileExists(atPath: repo + "/" + directory + "Package.swift") {
        do {
            manifest = try manifestDependencies(repo, directory + "Package.swift")
        } catch {
            warn(directory + "Package.swift", "\(error)")
        }
    }
    var seen: Set<String> = []
    for pin in pins {
        guard let name = repositoryName(pin.location) else { continue }
        let version = pin.version ?? ""
        guard seen.insert(name + "@" + version).inserted else { continue }
        var direct = ""
        if let manifest = manifest {
            if manifest.remoteNames.contains(name.lowercased()) { direct = "true" }
            else if !manifest.hasLocalPackage { direct = "false" }
        }
        records.append("node\tpackage\tSwiftURL\t\(name)\t\(version)\t\(direct)\t\(path)")
    }
}

let arguments = CommandLine.arguments
guard arguments.count >= 2 else {
    FileHandle.standardError.write("usage: swift-oracle <repo dir> <Package.resolved path>...\n".data(using: .utf8)!)
    exit(2)
}
for path in arguments.dropFirst(2) {
    do {
        try scan(arguments[1], path)
    } catch {
        warn(path, "\(error)")
    }
}
for record in records {
    print(record)
}
