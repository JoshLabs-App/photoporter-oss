import CryptoKit
import Foundation
import Network

/// HTTP receiver — same wire contract as Android ReceiveServer.
final class ReceiveServer {
    private let token: String
    private let port: Int
    private let device: String
    private let onReceived: () -> Void
    private let queue = DispatchQueue(label: "phonexfer.receive", attributes: .concurrent)
    private let listenQueue = DispatchQueue(label: "phonexfer.listen")
    private var listener: NWListener?
    private var running = false
    private var attempts = 0

    private static let maxAttempts = 20
    private static let retryGap: TimeInterval = 0.25

    init(token: String, port: Int, device: String, onReceived: @escaping () -> Void) {
        self.token = token
        self.port = port
        self.device = device
        self.onReceived = onReceived
    }

    func start() {
        queue.sync(flags: .barrier) {
            guard !self.running else { return }
            self.running = true
            self.attempts = 0
            self.bind()
        }
    }

    func stop() {
        queue.sync(flags: .barrier) {
            self.running = false
            guard let listener = self.listener else { return }
            self.listener = nil
            Self.cancelAndWait(listener)
        }
    }

    /// A listener outlives the object that made it, so without this a released
    /// server leaves one running: it keeps the port bound while every
    /// connection it takes goes to a handler that is gone. Closing the window
    /// and opening it again would then bind onto a dead port for good.
    /// No barrier here — at deinit nobody else can reach these fields.
    deinit {
        listener?.cancel()
        listener = nil
    }

    /// Always called behind the barrier.
    private func bind() {
        guard running, let nwPort = NWEndpoint.Port(rawValue: UInt16(port)) else { return }
        let params = NWParameters.tcp
        params.allowLocalEndpointReuse = true
        let listener: NWListener
        do {
            listener = try NWListener(using: params, on: nwPort)
        } catch {
            NSLog("[receive] listener init failed: %@", String(describing: error))
            return
        }
        listener.stateUpdateHandler = { [weak self] state in
            guard case .failed(let error) = state else { return }
            self?.queue.async(flags: .barrier) { self?.rebind(after: error) }
        }
        listener.newConnectionHandler = { [weak self] connection in
            guard let self else {
                // Nothing left to read it: hang up instead of leaving it open.
                connection.cancel()
                return
            }
            // Its own queue per connection: a blocked read must not hold up the
            // callbacks another transfer is waiting on.
            connection.start(queue: DispatchQueue(label: "phonexfer.conn"))
            self.queue.async { self.handle(connection) }
        }
        self.listener = listener
        listener.start(queue: listenQueue)
    }

    /// The port can still be held for a moment by a listener that was just
    /// cancelled, or by the copy of the app the user is replacing. Giving up on
    /// the first refusal would leave the inbox silently shut, so try again.
    private func rebind(after error: NWError) {
        guard running else { return }
        listener?.cancel()
        listener = nil
        attempts += 1
        guard attempts <= ReceiveServer.maxAttempts else {
            NSLog("[receive] listener gave up on port %d: %@", port, String(describing: error))
            return
        }
        queue.asyncAfter(deadline: .now() + ReceiveServer.retryGap, flags: .barrier) { [weak self] in
            self?.bind()
        }
    }

    /// Cancelling is asynchronous and the port stays bound until it lands, so a
    /// stop followed straight by a start would otherwise hit "address in use".
    private static func cancelAndWait(_ listener: NWListener) {
        let done = DispatchSemaphore(value: 0)
        listener.stateUpdateHandler = { state in
            if case .cancelled = state { done.signal() }
        }
        listener.newConnectionHandler = { $0.cancel() }
        listener.cancel()
        _ = done.wait(timeout: .now() + 2)
    }

    private func handle(_ connection: NWConnection) {
        let stream = Stream(connection)
        defer { stream.close() }

        guard let headers = Self.readHeaders(stream) else {
            Self.writeResponse(stream, code: 400, body: #"{"ok":false}"#)
            return
        }

        let auth = headers["authorization"] ?? ""
        guard auth == "Bearer \(token)" else {
            Self.writeResponse(stream, code: 401, body: #"{"ok":false}"#)
            return
        }

        if headers["expect"]?.localizedCaseInsensitiveContains("100-continue") == true {
            stream.write("HTTP/1.1 100 Continue\r\n\r\n")
        }

        switch (headers.method, headers.path) {
        case ("GET", Proto.pingPath):
            let body = #"{"ok":true,"device":"\#(safeDeviceName(device))"}"#
            Self.writeResponse(stream, code: 200, body: body)
        case ("PUT", Proto.putPath):
            receive(headers: headers, stream: stream, photo: true)
        case ("PUT", Proto.putFilePath):
            receive(headers: headers, stream: stream, photo: false)
        default:
            Self.writeResponse(stream, code: 404, body: #"{"ok":false}"#)
        }
    }

    private func receive(headers: RequestHeaders, stream: Stream, photo: Bool) {
        let sender = safeDeviceName(headers[Proto.headerDevice] ?? "")
        let raw = headers[Proto.headerFilename] ?? ""
        let fallback: String = {
            if !photo { return fallbackFileName }
            return isVideoName(raw) ? fallbackVideoName : fallbackPhotoName
        }()
        let filename = safeFileName(raw, fallback: fallback)
        let album = safeAlbumName(Self.decodeHeader(headers[Proto.headerAlbum] ?? ""))
        let declared = (headers[Proto.headerSha256] ?? "").lowercased()
        guard let length = Int64(headers["content-length"] ?? ""),
              declared.range(of: "^[a-f0-9]{64}$", options: .regularExpression) != nil,
              length >= 1, length <= Proto.maxBytes else {
            Self.writeResponse(stream, code: 400, body: #"{"ok":false}"#)
            return
        }
        guard Self.roomFor(length) else {
            Self.writeResponse(stream, code: 400, body: #"{"ok":false,"error":"space"}"#)
            return
        }

        let target = Self.targetFor(photo: photo, name: filename)
        do {
            let hex = try Self.writeFile(
                stream: stream,
                length: length,
                device: sender,
                album: album,
                filename: filename,
                declared: declared,
                target: target,
            )
            onReceived()
            Self.writeResponse(stream, code: 200, body: #"{"ok":true,"sha256":"\#(hex)"}"#)
        } catch ReceiveError.hashMismatch {
            Self.writeResponse(stream, code: 400, body: #"{"ok":false,"error":"hash"}"#)
        } catch {
            Self.writeResponse(stream, code: 500, body: #"{"ok":false}"#)
        }
    }

    private struct Target {
        let baseURL: URL
        let fallback: String
        let gallery: Bool
        let video: Bool
    }

    private enum ReceiveError: Error {
        case hashMismatch
    }

    private static func targetFor(photo: Bool, name: String) -> Target {
        let home = FileManager.default.homeDirectoryForCurrentUser
        if !photo {
            return Target(
                baseURL: home.appending(path: "Downloads"),
                fallback: fallbackFileName,
                gallery: false,
                video: false,
            )
        }
        if isVideoName(name) {
            return Target(
                baseURL: home.appending(path: "Movies"),
                fallback: fallbackVideoName,
                gallery: true,
                video: true,
            )
        }
        return Target(
            baseURL: home.appending(path: "Pictures"),
            fallback: fallbackPhotoName,
            gallery: true,
            video: false,
        )
    }

    private static func inboxDir(base: URL, device: String, album: String) -> URL {
        base.appending(path: "PhoneInbox/\(device)/\(album)", directoryHint: .isDirectory)
    }

    private static func writeFile(
        stream: Stream,
        length: Int64,
        device: String,
        album: String,
        filename: String,
        declared: String,
        target: Target,
    ) throws -> String {
        let dir = inboxDir(base: target.baseURL, device: device, album: album)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let existing = Set((try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? [])
        let name = uniqueName(existing: existing, name: filename, fallback: target.fallback)
        let dest = dir.appending(path: name)
        let handle = FileHandle(forWritingAtPath: dest.path)
            ?? {
                FileManager.default.createFile(atPath: dest.path, contents: nil)
                return FileHandle(forWritingAtPath: dest.path)
            }()
        guard let out = handle else { throw URLError(.cannotCreateFile) }
        defer { try? out.close() }

        var digest = SHA256()
        var remaining = length
        let chunkSize = 64 * 1024
        while remaining > 0 {
            let want = Int(min(Int64(chunkSize), remaining))
            guard let data = stream.read(upTo: want), !data.isEmpty else {
                throw URLError(.cannotDecodeContentData)
            }
            out.write(data)
            digest.update(data: data)
            remaining -= Int64(data.count)
        }
        try out.synchronize()

        let hex = digest.finalize().map { String(format: "%02x", $0) }.joined()
        if hex != declared {
            try? FileManager.default.removeItem(at: dest)
            throw ReceiveError.hashMismatch
        }
        return hex
    }

    private static func roomFor(_ length: Int64) -> Bool {
        guard let attrs = try? FileManager.default.attributesOfFileSystem(
            forPath: FileManager.default.homeDirectoryForCurrentUser.path,
        ),
              let free = attrs[.systemFreeSize] as? Int64 else {
            return true
        }
        return free - Proto.spaceReserveBytes > length
    }

    private static func decodeHeader(_ raw: String) -> String {
        raw.removingPercentEncoding ?? raw
    }

    private static func writeResponse(_ stream: Stream, code: Int, body: String) {
        let bytes = Array(body.utf8)
        let reason: String = switch code {
        case 200: "OK"
        case 400: "Bad Request"
        case 401: "Unauthorized"
        case 404: "Not Found"
        default: "Error"
        }
        let head = "HTTP/1.1 \(code) \(reason)\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: \(bytes.count)\r\n" +
            "Connection: close\r\n\r\n"
        stream.write(Data(head.utf8) + Data(bytes))
    }

    private struct RequestHeaders {
        let method: String
        let path: String
        private let map: [String: String]

        subscript(_ name: String) -> String? { map[name.lowercased()] }

        init(method: String, path: String, map: [String: String]) {
            self.method = method
            self.path = path
            self.map = map
        }
    }

    private static func readHeaders(_ stream: Stream) -> RequestHeaders? {
        var lines: [String] = []
        while true {
            guard let line = readLine(stream) else { return nil }
            if line.isEmpty { break }
            lines.append(line)
            if lines.count > 128 { return nil }
        }
        guard let first = lines.first else { return nil }
        let parts = first.split(separator: " ", maxSplits: 2).map(String.init)
        guard parts.count >= 2 else { return nil }
        var map: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let idx = line.firstIndex(of: ":") else { continue }
            let key = String(line[..<idx]).trimmingCharacters(in: .whitespaces)
            let value = String(line[line.index(after: idx)...]).trimmingCharacters(in: .whitespaces)
            map[key.lowercased()] = value
        }
        return RequestHeaders(method: parts[0].uppercased(), path: parts[1], map: map)
    }

    private static func readLine(_ stream: Stream) -> String? {
        var chars: [CChar] = []
        while true {
            guard let byte = stream.readByte() else {
                return chars.isEmpty ? nil : String(cString: chars + [0])
            }
            let ch = Int32(byte)
            if ch == Int32(UnicodeScalar("\n").value) {
                while chars.last == CChar(UnicodeScalar("\r").value) { chars.removeLast() }
                return String(cString: chars + [0])
            }
            chars.append(CChar(ch))
            if chars.count > 16 * 1024 { return nil }
        }
    }
}

/// Blocking reads and writes over an `NWConnection`, so the HTTP code above can
/// stay a straight top-to-bottom read of one request. Every handler runs on its
/// own slot of a concurrent queue while the connection's callbacks arrive on a
/// queue of their own, so waiting here never blocks the delivery we wait for.
private final class Stream {
    private static let timeout: TimeInterval = 120
    private static let chunk = 64 * 1024

    private let connection: NWConnection
    private var buffer: [UInt8] = []
    private var offset = 0
    private var ended = false

    init(_ connection: NWConnection) {
        self.connection = connection
    }

    /// True once at least one more byte is buffered.
    private func fill() -> Bool {
        while offset >= buffer.count {
            if ended { return false }
            let waiter = DispatchSemaphore(value: 0)
            var incoming: Data?
            var finished = false
            connection.receive(minimumIncompleteLength: 1, maximumLength: Stream.chunk) {
                data, _, isComplete, error in
                incoming = data
                finished = isComplete || error != nil
                waiter.signal()
            }
            guard waiter.wait(timeout: .now() + Stream.timeout) == .success else {
                ended = true
                return false
            }
            if finished { ended = true }
            if let incoming, !incoming.isEmpty {
                // Drop what has been consumed before growing, so a long upload
                // does not keep every byte it has already written to disk.
                if offset > 0 {
                    buffer.removeFirst(offset)
                    offset = 0
                }
                buffer.append(contentsOf: incoming)
            }
        }
        return true
    }

    func readByte() -> UInt8? {
        guard fill() else { return nil }
        defer { offset += 1 }
        return buffer[offset]
    }

    /// Whatever is available, up to `count`. Short reads are normal.
    func read(upTo count: Int) -> Data? {
        guard fill() else { return nil }
        let take = min(count, buffer.count - offset)
        defer { offset += take }
        return Data(buffer[offset ..< offset + take])
    }

    func write(_ text: String) {
        write(Data(text.utf8))
    }

    func write(_ data: Data) {
        let waiter = DispatchSemaphore(value: 0)
        connection.send(content: data, completion: .contentProcessed { _ in waiter.signal() })
        _ = waiter.wait(timeout: .now() + Stream.timeout)
    }

    func close() {
        connection.cancel()
    }
}
