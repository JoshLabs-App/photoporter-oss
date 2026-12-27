import Foundation

struct SendClient {
    let host: String
    let port: Int
    let token: String

    enum Failure: Error {
        case badAddress
        case status(Int)
        case ack(String)
    }

    /// The receiver's own name on success, empty from receivers that do not send it.
    /// `nil` means we could not reach it at all.
    func ping(timeout: TimeInterval = Proto.probeTimeout) async -> String? {
        guard let request = try? request(Proto.pingPath, method: "GET", timeout: timeout) else { return nil }
        let session = URLSession(configuration: config(timeout: timeout))
        defer { session.finishTasksAndInvalidate() }
        guard let (data, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse,
              http.statusCode == 200 else {
            return nil
        }
        return deviceFromPing(String(decoding: data, as: UTF8.self))
    }

    func putPhoto(
        fileURL: URL,
        device: String,
        filename: String,
        album: String,
        sha256: String,
        onBytes: (@Sendable (Int64) -> Void)? = nil,
    ) async throws {
        try await put(Proto.putPath, fileURL, device, filename, album, sha256, onBytes)
    }

    /// Same envelope as a photo; the receiver keeps it out of the gallery.
    func putFile(
        fileURL: URL,
        device: String,
        filename: String,
        folder: String,
        sha256: String,
        onBytes: (@Sendable (Int64) -> Void)? = nil,
    ) async throws {
        try await put(Proto.putFilePath, fileURL, device, filename, folder, sha256, onBytes)
    }

    private func put(
        _ path: String,
        _ fileURL: URL,
        _ device: String,
        _ filename: String,
        _ album: String,
        _ sha256: String,
        _ onBytes: (@Sendable (Int64) -> Void)?,
    ) async throws {
        var request = try request(path, method: "PUT", timeout: Proto.uploadTimeout)
        request.setValue(device, forHTTPHeaderField: Proto.headerDevice)
        request.setValue(filename, forHTTPHeaderField: Proto.headerFilename)
        // Header values are ISO-8859-1 on the wire; album names can be non-ASCII.
        request.setValue(percentEncoded(album), forHTTPHeaderField: Proto.headerAlbum)
        request.setValue(sha256, forHTTPHeaderField: Proto.headerSha256)
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        let session = URLSession(configuration: config(timeout: Proto.uploadTimeout))
        defer { session.finishTasksAndInvalidate() }
        let (data, response) = try await session.upload(
            for: request,
            fromFile: fileURL,
            delegate: onBytes.map(UploadWatch.init),
        )
        guard let http = response as? HTTPURLResponse else { throw Failure.status(0) }
        let body = String(decoding: data, as: UTF8.self)
        guard http.statusCode == 200 else { throw Failure.status(http.statusCode) }
        // The receiver only echoes the hash once the bytes landed and verified.
        guard body.lowercased().contains(sha256.lowercased()) else { throw Failure.ack(body) }
    }

    private func request(_ path: String, method: String, timeout: TimeInterval) throws -> URLRequest {
        guard let url = URL(string: "http://\(host):\(port)\(path)") else { throw Failure.badAddress }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = timeout
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        return request
    }

    private func config(timeout: TimeInterval) -> URLSessionConfiguration {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = timeout
        config.waitsForConnectivity = false
        config.allowsCellularAccess = true
        return config
    }

    /// `upload(for:fromFile:)` says nothing while the body goes out, so the only
    /// way to follow it is the task delegate.
    private final class UploadWatch: NSObject, URLSessionTaskDelegate {
        private let report: @Sendable (Int64) -> Void

        init(_ report: @escaping @Sendable (Int64) -> Void) {
            self.report = report
        }

        func urlSession(
            _ session: URLSession,
            task: URLSessionTask,
            didSendBodyData bytesSent: Int64,
            totalBytesSent: Int64,
            totalBytesExpectedToSend: Int64,
        ) {
            report(totalBytesSent)
        }
    }

    /// Java's `URLDecoder` on the receiver reads `+` as a space, so encode it.
    private func percentEncoded(_ text: String) -> String {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._")
        return text.addingPercentEncoding(withAllowedCharacters: allowed) ?? text
    }
}
