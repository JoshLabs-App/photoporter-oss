import CryptoKit
import Darwin
import XCTest

@testable import PhotoPorterMac

final class ReceiveServerTests: XCTestCase {
    func testPingRequiresToken() throws {
        let token = "aaaaaaaaaaaaaaaa"
        let port = Self.freePort()
        let server = ReceiveServer(token: token, port: port, device: "TestMac") {}
        server.start()
        defer { server.stop() }
        Thread.sleep(forTimeInterval: 0.2)

        var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)/v1/ping")!)
        request.httpMethod = "GET"
        request.setValue("Bearer wrong", forHTTPHeaderField: "Authorization")
        let (_, response) = try Self.syncData(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 401)

        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        let (data, ok) = try Self.syncData(for: request)
        XCTAssertEqual((ok as? HTTPURLResponse)?.statusCode, 200)
        let body = String(data: data, encoding: .utf8) ?? ""
        XCTAssertEqual(deviceFromPing(body), "TestMac")
    }

    func testPutPhotoRoundTrip() throws {
        let token = "aaaaaaaaaaaaaaaa"
        let port = Self.freePort()
        let tmp = FileManager.default.temporaryDirectory
            .appending(path: "mac-rx-\(UUID().uuidString)", directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: tmp) }

        let server = ReceiveServer(token: token, port: port, device: "TestMac") {}
        server.start()
        defer { server.stop() }
        Thread.sleep(forTimeInterval: 0.2)

        let payload = Data(repeating: 9, count: 4096)
        let hex = SHA256.hash(data: payload).map { String(format: "%02x", $0) }.joined()

        var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)/v1/photo")!)
        request.httpMethod = "PUT"
        request.httpBody = payload
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("Sender", forHTTPHeaderField: "X-Device")
        request.setValue("shot.jpg", forHTTPHeaderField: "X-Filename")
        request.setValue("Camera", forHTTPHeaderField: "X-Album")
        request.setValue(hex, forHTTPHeaderField: "X-Sha256")
        request.setValue("\(payload.count)", forHTTPHeaderField: "Content-Length")
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")

        let (data, response) = try Self.syncData(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
        let body = String(data: data, encoding: .utf8) ?? ""
        XCTAssertTrue(body.contains(hex))

        let home = FileManager.default.homeDirectoryForCurrentUser
        let dest = home.appending(path: "Pictures/PhoneInbox/Sender/Camera/shot.jpg")
        XCTAssertTrue(FileManager.default.fileExists(atPath: dest.path))
        try? FileManager.default.removeItem(at: dest)
    }

    func testPutManySequential() throws {
        let token = "aaaaaaaaaaaaaaaa"
        let port = Self.freePort()
        var received = 0
        let server = ReceiveServer(token: token, port: port, device: "TestMac") {
            received += 1
        }
        server.start()
        defer { server.stop() }
        Thread.sleep(forTimeInterval: 0.2)

        for index in 0..<20 {
            let payload = Data(repeating: UInt8(index), count: 8192)
            let hex = SHA256.hash(data: payload).map { String(format: "%02x", $0) }.joined()

            var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)/v1/file")!)
            request.httpMethod = "PUT"
            request.httpBody = payload
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            request.setValue("Sender", forHTTPHeaderField: "X-Device")
            request.setValue("batch-\(index).jpg", forHTTPHeaderField: "X-Filename")
            request.setValue("Batch", forHTTPHeaderField: "X-Album")
            request.setValue(hex, forHTTPHeaderField: "X-Sha256")
            request.setValue("\(payload.count)", forHTTPHeaderField: "Content-Length")
            request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")

            let (data, response) = try Self.syncData(for: request)
            XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
            let body = String(data: data, encoding: .utf8) ?? ""
            XCTAssertTrue(body.contains(hex))
        }
        XCTAssertEqual(received, 20)
    }

    func testRestartListenerStillAccepts() throws {
        let token = "aaaaaaaaaaaaaaaa"
        let port = Self.freePort()
        let server = ReceiveServer(token: token, port: port, device: "TestMac") {}
        server.start()
        defer { server.stop() }
        Thread.sleep(forTimeInterval: 0.2)

        server.stop()
        server.start()
        Thread.sleep(forTimeInterval: 0.2)

        let payload = Data(repeating: 7, count: 512)
        let hex = SHA256.hash(data: payload).map { String(format: "%02x", $0) }.joined()
        var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)/v1/photo")!)
        request.httpMethod = "PUT"
        request.httpBody = payload
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("Sender", forHTTPHeaderField: "X-Device")
        request.setValue("after-restart.jpg", forHTTPHeaderField: "X-Filename")
        request.setValue("Camera", forHTTPHeaderField: "X-Album")
        request.setValue(hex, forHTTPHeaderField: "X-Sha256")
        request.setValue("\(payload.count)", forHTTPHeaderField: "Content-Length")
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")

        let (_, response) = try Self.syncData(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
    }

    private static func syncData(for request: URLRequest) throws -> (Data, URLResponse) {
        let sem = DispatchSemaphore(value: 0)
        var outData = Data()
        var outResponse: URLResponse?
        var outError: Error?
        let task = URLSession.shared.dataTask(with: request) { data, response, error in
            outData = data ?? Data()
            outResponse = response
            outError = error
            sem.signal()
        }
        task.resume()
        sem.wait()
        if let outError { throw outError }
        return (outData, outResponse!)
    }

    private static func freePort() -> Int {
        let fd = Darwin.socket(AF_INET, SOCK_STREAM, 0)
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = 0
        addr.sin_addr = in_addr(s_addr: INADDR_ANY)
        withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                Darwin.bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        var len = socklen_t(MemoryLayout<sockaddr_in>.size)
        getsockname(fd, withUnsafeMutablePointer(to: &addr) {
            UnsafeMutableRawPointer($0).assumingMemoryBound(to: sockaddr.self)
        }, &len)
        close(fd)
        return Int(UInt16(bigEndian: addr.sin_port))
    }
}
