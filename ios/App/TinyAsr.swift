import AVFoundation
import CryptoKit
import Darwin
import Foundation

enum TinyAsrError: LocalizedError {
    case load(String)
    case download(String)

    var errorDescription: String? {
        switch self {
        case .load(let message): return message
        case .download(let message): return message
        }
    }
}

/// One loaded TinyASR pack (C ABI in core/include/humming_tinyasr.h). Calls are serialized: the engine is not
/// thread-safe per object.
final class TinyAsrRecognizer {
    private let handle: OpaquePointer
    private let queue = DispatchQueue(label: "com.humming.tinyasr.engine")
    let languages: [String]

    init(asr: URL, vad: URL, lid: URL?, threads: Int = TinyAsrRecognizer.defaultThreads()) throws {
        var err = [CChar](repeating: 0, count: 512)
        let loaded: OpaquePointer?
        if let lid {
            loaded = asr.path.withCString { a in
                vad.path.withCString { v in
                    lid.path.withCString { l in
                        humming_tinyasr_load(a, v, l, UInt32(threads), &err, err.count)
                    }
                }
            }
        } else {
            loaded = asr.path.withCString { a in
                vad.path.withCString { v in
                    humming_tinyasr_load(a, v, nil, UInt32(threads), &err, err.count)
                }
            }
        }
        guard let loaded else {
            throw TinyAsrError.load(String(cString: err))
        }
        handle = loaded
        if let raw = humming_tinyasr_languages(loaded) {
            defer { humming_tinyasr_string_free(raw) }
            languages = String(cString: raw).split(separator: ",").map(String.init)
        } else {
            languages = []
        }
    }

    deinit {
        humming_tinyasr_free(handle)
    }

    /// Recognition threads follow the header's advice: the performance cores, at most four.
    static func defaultThreads() -> Int {
        var cores: Int32 = 0
        var size = MemoryLayout<Int32>.size
        if sysctlbyname("hw.perflevel0.physicalcpu", &cores, &size, nil, 0) == 0, cores > 0 {
            return min(Int(cores), 4)
        }
        return min(max(ProcessInfo.processInfo.activeProcessorCount, 1), 4)
    }

    /// Transcribes finished 16 kHz mono float audio. A nil language uses the pack's only language or tinylid.
    func transcribe(pcm: [Float], language: String? = nil, phrases: [String] = []) -> String {
        guard !pcm.isEmpty else { return "" }
        let joined = phrases.joined(separator: "\n")
        return queue.sync {
            let out: UnsafeMutablePointer<CChar>? = pcm.withUnsafeBufferPointer { buffer in
                if let language {
                    return language.withCString { lang in
                        joined.withCString { words in
                            humming_tinyasr_transcribe(handle, buffer.baseAddress, buffer.count, lang, 4, words)
                        }
                    }
                }
                return joined.withCString { words in
                    humming_tinyasr_transcribe(handle, buffer.baseAddress, buffer.count, nil, 4, words)
                }
            }
            guard let out else { return "" }
            defer { humming_tinyasr_string_free(out) }
            return String(cString: out)
        }
    }
}

/// Keeps one loaded pack resident; switching packs releases the previous engine.
final class TinyAsrRuntime {
    static let shared = TinyAsrRuntime()
    private let lock = NSLock()
    private var loadedId: String?
    private var loaded: TinyAsrRecognizer?

    func engine(for pack: TinyAsrPack) throws -> TinyAsrRecognizer {
        lock.lock()
        defer { lock.unlock() }
        if loadedId == pack.id, let loaded { return loaded }
        let dir = TinyAsrModelStore.directory(pack)
        let asr = dir.appendingPathComponent(TinyAsrModelStore.asrName(pack))
        let vad = dir.appendingPathComponent("silero_vad.onnx")
        let lid = pack.needsLid ? dir.appendingPathComponent("tinylid.bin") : nil
        let engine = try TinyAsrRecognizer(asr: asr, vad: vad, lid: lid)
        loaded = engine
        loadedId = pack.id
        return engine
    }

    func unload() {
        lock.lock()
        loaded = nil
        loadedId = nil
        lock.unlock()
    }
}

/// Downloads, verifies, unpacks and tracks TinyASR packs in Application Support.
final class TinyAsrModelStore: ObservableObject {
    static let shared = TinyAsrModelStore()
    @Published private(set) var installed: Set<String> = []
    @Published var downloading: String?
    @Published var progress: Double = 0
    @Published var error: String?

    init() {
        refresh()
    }

    static func modelsRoot() -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("Humming/TinyASR", isDirectory: true)
    }

    static func directory(_ pack: TinyAsrPack) -> URL {
        modelsRoot().appendingPathComponent(pack.id, isDirectory: true)
    }

    static func asrName(_ pack: TinyAsrPack) -> String {
        String(pack.file.dropLast(3))
    }

    static func requiredFiles(_ pack: TinyAsrPack) -> [String] {
        [asrName(pack), "silero_vad.onnx"] + (pack.needsLid ? ["tinylid.bin"] : [])
    }

    static func isInstalled(_ pack: TinyAsrPack) -> Bool {
        let dir = directory(pack)
        return requiredFiles(pack).allSatisfy { FileManager.default.fileExists(atPath: dir.appendingPathComponent($0).path) }
    }

    func refresh() {
        installed = Set(TinyAsrCatalog.packs.filter { TinyAsrModelStore.isInstalled($0) }.map { $0.id })
    }

    func remove(_ pack: TinyAsrPack) {
        if downloading == pack.id { return }
        try? FileManager.default.removeItem(at: TinyAsrModelStore.directory(pack))
        TinyAsrRuntime.shared.unload()
        refresh()
    }

    func download(_ pack: TinyAsrPack) {
        guard downloading == nil else { return }
        downloading = pack.id
        progress = 0
        error = nil
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            do {
                try Self.fetch(pack) { fraction in
                    DispatchQueue.main.async { self?.progress = fraction }
                }
                DispatchQueue.main.async {
                    self?.downloading = nil
                    self?.progress = 1
                    self?.refresh()
                }
            } catch {
                DispatchQueue.main.async {
                    self?.downloading = nil
                    self?.error = error.localizedDescription
                }
            }
        }
    }

    private static func fetch(_ pack: TinyAsrPack, report: @escaping (Double) -> Void) throws {
        guard let base = URL(string: TinyAsrCatalog.baseURL) else { throw TinyAsrError.download("bad model base URL") }
        let fm = FileManager.default
        let root = modelsRoot()
        try fm.createDirectory(at: root, withIntermediateDirectories: true)
        let staging = root.appendingPathComponent("\(pack.id).staging", isDirectory: true)
        try? fm.removeItem(at: staging)
        try fm.createDirectory(at: staging, withIntermediateDirectories: true)
        do {
            var entries: [(String, String, String, Int64)] = [
                (pack.file, asrName(pack), pack.sha256, pack.bytes),
                (TinyAsrCatalog.vadFile, "silero_vad.onnx", TinyAsrCatalog.vadSha256, TinyAsrCatalog.vadBytes),
            ]
            if pack.needsLid {
                entries.append((TinyAsrCatalog.lidFile, "tinylid.bin", TinyAsrCatalog.lidSha256, TinyAsrCatalog.lidBytes))
            }
            let total = entries.reduce(Int64(0)) { $0 + $1.3 }
            var done = Int64(0)
            for (remote, final, sha, bytes) in entries {
                guard let url = URL(string: remote, relativeTo: base) else { throw TinyAsrError.download("bad URL for \(remote)") }
                let data = try Data(contentsOf: url)
                let gz = staging.appendingPathComponent(remote)
                try data.write(to: gz, options: .atomic)
                guard try sha256Hex(of: gz) == sha else {
                    throw TinyAsrError.download("integrity check failed for \(remote)")
                }
                try gunzip(gz, to: staging.appendingPathComponent(final))
                try? fm.removeItem(at: gz)
                done += bytes
                report(min(1, Double(done) / Double(max(total, 1))))
            }
            let dest = directory(pack)
            try? fm.removeItem(at: dest)
            try fm.moveItem(at: staging, to: dest)
        } catch {
            try? fm.removeItem(at: staging)
            throw error
        }
    }

    private static func sha256Hex(of url: URL) throws -> String {
        var hasher = SHA256()
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        while true {
            let chunk = try handle.read(upToCount: 1 << 20) ?? Data()
            if chunk.isEmpty { break }
            hasher.update(data: chunk)
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }

    /// Inflates a gzip file with zlib (libz is linked by the app target).
    private static func gunzip(_ src: URL, to dst: URL) throws {
        guard let gz = gzopen(src.path, "rb") else { throw TinyAsrError.download("cannot open \(src.lastPathComponent)") }
        defer { gzclose(gz) }
        FileManager.default.createFile(atPath: dst.path, contents: nil)
        guard let out = FileHandle(forWritingTo: dst) else { throw TinyAsrError.download("cannot create \(dst.lastPathComponent)") }
        defer { try? out.close() }
        var buffer = [UInt8](repeating: 0, count: 1 << 16)
        while true {
            let n = buffer.withUnsafeMutableBytes { gzread(gz, $0.baseAddress, UInt32($0.count)) }
            if n < 0 { throw TinyAsrError.download("cannot unpack \(src.lastPathComponent)") }
            if n == 0 { break }
            try out.write(contentsOf: Data(buffer[0..<Int(n)]))
        }
    }
}
