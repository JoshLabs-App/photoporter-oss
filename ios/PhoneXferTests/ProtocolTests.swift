import XCTest

@testable import PhoneXfer

final class PairingTests: XCTestCase {
    func testRoundTrip() {
        let pairing = Pairing(token: "aaaaaaaaaaaaaaaa", host: "192.168.1.8", port: 17412)
        XCTAssertEqual(pairing, Pairing.parse(pairing.encode()))
    }

    func testRejectsBad() {
        XCTAssertNil(Pairing.parse("http://example"))
        XCTAssertNil(Pairing.parse("phonexfer/1/zz/192.168.1.8/17412"))
        XCTAssertNil(Pairing.parse("phonexfer/1/0123456789abcdef/192.168.1.8/99999"))
    }

    func testTokenLooksLikeAndroids() {
        let token = Pairing.newToken()
        XCTAssertEqual(token.count, 16)
        XCTAssertNotNil(Pairing.parse("phonexfer/1/\(token)/192.168.1.8/17412"))
    }
}

final class NamesTests: XCTestCase {
    func testStripsPath() {
        XCTAssertEqual(safeFileName("../x.jpg"), "x.jpg")
        XCTAssertEqual(safeFileName(""), "photo.jpg")
    }

    func testFallbackFollowsWhatIsBeingSent() {
        XCTAssertEqual(safeFileName(""), fallbackPhotoName)
        XCTAssertEqual(safeFileName("", fallback: fallbackFileName), fallbackFileName)
        // A nameless clip must still land as a video on the receiver, which reads
        // nothing but the extension.
        XCTAssertEqual(safeFileName("", fallback: fallbackVideoName), fallbackVideoName)
    }

    func testAlbumKeepsNameDropsTraversal() {
        XCTAssertEqual(safeAlbumName("AdobeLightroom"), "AdobeLightroom")
        XCTAssertEqual(safeAlbumName("微信"), "微信")
        XCTAssertEqual(safeAlbumName("../.."), "album")
        XCTAssertEqual(safeAlbumName(""), "album")
        XCTAssertEqual(safeAlbumName("../../etc/passwd"), "passwd")
    }

    func testDeviceName() {
        XCTAssertEqual(safeDeviceName("iPhone16,1"), "iPhone16_1")
        XCTAssertEqual(safeDeviceName(""), "phone")
    }
}

final class HashingTests: XCTestCase {
    /// The bar leans on the running total, so it has to climb and land on full.
    func testProgressClimbsToTheFileSize() throws {
        let url = FileManager.default.temporaryDirectory
            .appending(path: "hash-\(UUID().uuidString).bin")
        defer { try? FileManager.default.removeItem(at: url) }
        let bytes = Data(repeating: 7, count: 200 * 1024)
        try bytes.write(to: url)
        var reported: [Int64] = []
        let hex = try Hashing.sha256Hex(fileAt: url) { reported.append($0) }
        XCTAssertEqual(hex.count, 64)
        XCTAssertEqual(reported.last, Int64(bytes.count))
        XCTAssertEqual(reported, reported.sorted())
    }
}

final class PingBodyTests: XCTestCase {
    func testReadsDeviceName() {
        XCTAssertEqual(deviceFromPing("{\"ok\":true,\"device\":\"Pixel_XL\"}"), "Pixel_XL")
    }

    func testOlderReceiverHasNoName() {
        XCTAssertEqual(deviceFromPing("{\"ok\":true}"), "")
        XCTAssertEqual(deviceFromPing("{\"ok\":true,\"device\":\"\"}"), "")
    }

    func testSanitisesWhatItIsGiven() {
        XCTAssertEqual(deviceFromPing("{\"device\":\"a/b\"}"), "a_b")
    }
}

final class NetworkPolicyTests: XCTestCase {
    func testWifiAllowed() {
        XCTAssertTrue(networkAllowed(hasWifi: true, hasCellular: false))
    }

    /// A hotspot host reads as cellular, and its subnet is where the receiver is.
    func testCellularAllowed() {
        XCTAssertTrue(networkAllowed(hasWifi: false, hasCellular: true))
    }

    func testNoLinkBlocked() {
        XCTAssertFalse(networkAllowed(hasWifi: false, hasCellular: false))
    }
}

final class PeersTests: XCTestCase {
    func testRoundTrip() {
        let peers = [
            Peer(token: "1111222233334444", name: "Pixel_XL", host: "192.168.1.5", port: 17412),
            Peer(token: "aaaabbbbccccdddd", name: "", host: "192.168.1.6", port: 17412),
        ]
        XCTAssertEqual(decodePeers(encodePeers(peers)), peers)
    }

    func testUpsertKeepsKnownNameAndCaps() {
        let known = [Peer(token: "1111222233334444", name: "Pixel_XL", host: "192.168.1.5", port: 17412)]
        let moved = Peer(token: "1111222233334444", name: "", host: "192.168.1.9", port: 17412)
        let after = upsertPeer(known, moved)
        XCTAssertEqual(after.count, 1)
        XCTAssertEqual(after[0].name, "Pixel_XL")
        XCTAssertEqual(after[0].host, "192.168.1.9")
    }

    func testRescanSameHostReplacesOldTokenAndKeepsName() {
        let known = [
            Peer(token: "1111222233334444", name: "Pixel_XL", host: "192.168.1.5", port: 17412),
            Peer(token: "aaaabbbbccccdddd", name: "Test_Tablet", host: "192.168.1.9", port: 17412),
        ]
        let retokened = Peer(token: "deadbeefdeadbeef", name: "", host: "192.168.1.5", port: 17412)
        let after = upsertPeer(known, retokened)
        XCTAssertEqual(after.count, 2)
        XCTAssertEqual(after[0].token, "deadbeefdeadbeef")
        XCTAssertEqual(after[0].name, "Pixel_XL")
        XCTAssertEqual(after[1].token, "aaaabbbbccccdddd")
    }

    func testSameLearnedNameCollapsesToNewest() {
        let ghost = Peer(token: "aaaaaaaaaaaaaaaa", name: "Test_MacBook", host: "192.168.2.10", port: 17412)
        let current = Peer(token: "bbbbbbbbbbbbbbbb", name: "Test_MacBook", host: "192.168.2.48", port: 17412)
        XCTAssertEqual(upsertPeer([ghost], current), [current])
    }

    func testDecodeCompactsDuplicateNamesFromOlderScans() {
        let raw = encodePeers([
            Peer(token: "bbbbbbbbbbbbbbbb", name: "Test_MacBook", host: "192.168.2.48", port: 17412),
            Peer(token: "aaaaaaaaaaaaaaaa", name: "Test_MacBook", host: "192.168.2.10", port: 17412),
        ])
        XCTAssertEqual(
            decodePeers(raw),
            [Peer(token: "bbbbbbbbbbbbbbbb", name: "Test_MacBook", host: "192.168.2.48", port: 17412)],
        )
    }

    func testDeletePendingFilesKeepsPhotosAndHistory() async {
        let dir = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let ledger = Ledger(url: dir.appending(path: "ledger.sqlite"))
        await ledger.insertIgnore([
            PhotoRow(assetId: "p1", filename: "a.jpg", album: "Camera", size: 10, dateTaken: 1, sha256: nil, status: PhotoStatus.pending, lastError: nil, kind: ItemKind.photo),
            PhotoRow(assetId: "f1", filename: "b.pdf", album: "Docs", size: 20, dateTaken: 2, sha256: nil, status: PhotoStatus.pending, lastError: nil, kind: ItemKind.file),
            PhotoRow(assetId: "f2", filename: "c.pdf", album: "Docs", size: 30, dateTaken: 3, sha256: "abc", status: PhotoStatus.sent, lastError: nil, kind: ItemKind.file),
        ])
        let before = await ledger.count(PhotoStatus.pending, kind: ItemKind.file)
        XCTAssertEqual(before, 1)
        await ledger.deletePendingFiles()
        let afterFiles = await ledger.count(PhotoStatus.pending, kind: ItemKind.file)
        let afterPhotos = await ledger.count(PhotoStatus.pending, kind: ItemKind.photo)
        let afterSent = await ledger.count(PhotoStatus.sent)
        XCTAssertEqual(afterFiles, 0)
        XCTAssertEqual(afterPhotos, 1)
        XCTAssertEqual(afterSent, 1)
    }

    func testHashStopsWhenCancelled() throws {
        let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: url) }
        try Data(repeating: 7, count: 256 * 1024).write(to: url)
        let flag = LockFlag()
        XCTAssertThrowsError(
            try Hashing.sha256Hex(fileAt: url, isCancelled: { flag.value }) { _ in
                flag.set()
            },
        ) { error in
            XCTAssertTrue(error is CancellationError)
        }
    }
}

private final class LockFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var cancelled = false

    var value: Bool { lock.withLock { cancelled } }

    func set() { lock.withLock { cancelled = true } }
}
