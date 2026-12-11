import Foundation

public struct ProcessResult: Sendable {
    public let stdout: Data
    public let stderr: Data
    public let status: Int32
    public let timedOut: Bool
    public var text: String { String(decoding: stdout, as: UTF8.self) }
    public var combinedText: String { String(decoding: stdout + stderr, as: UTF8.self) }
}

private final class DataBox: @unchecked Sendable {
    private let lock = NSLock()
    private var data = Data()
    func set(_ d: Data) { lock.lock(); data = d; lock.unlock() }
    func get() -> Data { lock.lock(); defer { lock.unlock() }; return data }
}

private final class ProcBox: @unchecked Sendable {
    let process: Process
    init(_ p: Process) { process = p }
}

public struct AdbClient: Sendable {
    public let path: String
    public init(path: String) { self.path = path }

    /// Finds adb in the Android SDK, common install dirs or PATH.
    public static func locate() -> AdbClient {
        let home = NSHomeDirectory()
        var candidates = ["\(home)/Library/Android/sdk/platform-tools/adb", "/opt/homebrew/bin/adb", "/usr/local/bin/adb"]
        if let env = ProcessInfo.processInfo.environment["PATH"] {
            candidates += env.split(separator: ":").map { "\($0)/adb" }
        }
        let found = candidates.first { FileManager.default.isExecutableFile(atPath: $0) }
        return AdbClient(path: found ?? "adb")
    }

    /// Runs a process to its end or to `timeout`. `stdin`, when given, is written to its
    /// standard input, which is then closed; otherwise the process reads from `/dev/null`.
    public static func runProcess(_ executable: String, _ args: [String], stdin: Data? = nil,
                                  timeout: TimeInterval) async -> ProcessResult {
        await withCheckedContinuation { cont in
            DispatchQueue.global(qos: .userInitiated).async {
                let p = Process()
                if executable.hasPrefix("/") {
                    p.executableURL = URL(fileURLWithPath: executable)
                    p.arguments = args
                } else {
                    p.executableURL = URL(fileURLWithPath: "/usr/bin/env")
                    p.arguments = [executable] + args
                }
                let out = Pipe(), err = Pipe()
                p.standardOutput = out
                p.standardError = err
                let input = stdin.map { _ in Pipe() }
                p.standardInput = input ?? FileHandle.nullDevice
                do { try p.run() } catch {
                    cont.resume(returning: ProcessResult(stdout: Data(), stderr: Data("\(error)".utf8), status: -1, timedOut: false))
                    return
                }
                if let input, let stdin {
                    let writer = input.fileHandleForWriting
                    // A process that exits without reading must cost an error here, not a SIGPIPE.
                    _ = fcntl(writer.fileDescriptor, F_SETNOSIGPIPE, 1)
                    DispatchQueue.global().async {
                        try? writer.write(contentsOf: stdin)
                        try? writer.close()
                    }
                }
                let timedOut = DataBox()
                let box = ProcBox(p)
                DispatchQueue.global().asyncAfter(deadline: .now() + timeout) {
                    if box.process.isRunning { timedOut.set(Data([1])); box.process.terminate() }
                }
                let errBox = DataBox()
                let group = DispatchGroup()
                group.enter()
                DispatchQueue.global().async {
                    errBox.set(err.fileHandleForReading.readDataToEndOfFile())
                    group.leave()
                }
                let data = out.fileHandleForReading.readDataToEndOfFile()
                group.wait()
                p.waitUntilExit()
                cont.resume(returning: ProcessResult(stdout: data, stderr: errBox.get(), status: p.terminationStatus, timedOut: !timedOut.get().isEmpty))
            }
        }
    }

    public func run(_ args: [String], stdin: Data? = nil, timeout: TimeInterval = 15) async -> ProcessResult {
        await Self.runProcess(path, args, stdin: stdin, timeout: timeout)
    }

    public func shell(_ serial: String, _ command: String, timeout: TimeInterval = 15) async -> ProcessResult {
        await run(["-s", serial, "shell", command], timeout: timeout)
    }

    /// Runs a command as root through the watch's local telnetd. Nil if no markers came back.
    /// A `secret` command never appears in adb's arguments, where any user of this Mac could
    /// read it with `ps`: `adb shell` is started with no command and reads the script from its
    /// standard input.
    public func root(_ serial: String, _ command: String, secret: Bool = false, timeout: TimeInterval = 20) async -> RootResult? {
        let r = secret
            ? await run(["-s", serial, "shell"], stdin: RootShell.adbShellInput(for: command), timeout: timeout)
            : await run(["-s", serial, "shell", RootShell.adbShellArgument(for: command)], timeout: timeout)
        return RootShell.parse(r.stdout)
    }
}
