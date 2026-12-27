import CryptoKit
import Foundation

enum Hashing {
    private static let chunk = 64 * 1024

    /// Streams the file so a 25 MB raw photo never lands in memory whole.
    static func sha256Hex(
        fileAt url: URL,
        isCancelled: (@Sendable () -> Bool)? = nil,
        onBytes: ((Int64) -> Void)? = nil,
    ) throws -> String {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var digest = SHA256()
        var done: Int64 = 0
        while true {
            if isCancelled?() == true || Task.isCancelled { throw CancellationError() }
            guard let data = try handle.read(upToCount: chunk), !data.isEmpty else { break }
            if isCancelled?() == true || Task.isCancelled { throw CancellationError() }
            digest.update(data: data)
            done += Int64(data.count)
            onBytes?(done)
        }
        return digest.finalize().map { String(format: "%02x", $0) }.joined()
    }
}
