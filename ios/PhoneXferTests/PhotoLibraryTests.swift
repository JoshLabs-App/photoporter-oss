import Photos
import XCTest

@testable import PhoneXfer

/// Runs against whatever library the host device has. Skips when access is off,
/// so it stays useful on a phone without turning into a flaky gate.
final class PhotoLibraryTests: XCTestCase {
    private var authorized: Bool {
        PHPhotoLibrary.authorizationStatus(for: .readWrite) == .authorized
    }

    func testAlbumsHaveNamesAndCounts() throws {
        try XCTSkipUnless(authorized, "photo access not granted")
        let albums = PhotoAlbums.albums()
        try XCTSkipIf(albums.isEmpty, "library has no photos")
        for album in albums {
            XCTAssertFalse(album.id.isEmpty)
            XCTAssertFalse(album.name.isEmpty)
            XCTAssertGreaterThan(album.count, 0)
        }
    }

    func testScanFindsPhotosAndSkipsKnownOnes() throws {
        try XCTSkipUnless(authorized, "photo access not granted")
        let epoch = Date(timeIntervalSince1970: 1)
        let rows = PhotoScan.newRows(watchSince: epoch, albumIds: [], known: [])
        try XCTSkipIf(rows.isEmpty, "library has no photos")
        for row in rows {
            XCTAssertFalse(row.filename.isEmpty)
            XCTAssertEqual(row.album, PhotoScan.defaultAlbum)
            XCTAssertEqual(row.status, PhotoStatus.pending)
        }
        let known = Set(rows.map(\.assetId))
        XCTAssertTrue(PhotoScan.newRows(watchSince: epoch, albumIds: [], known: known).isEmpty)
    }

    /// A picked album names the photos after itself, which is what the receiver
    /// turns into the inbox folder.
    func testPickedAlbumNamesTheRows() throws {
        try XCTSkipUnless(authorized, "photo access not granted")
        guard let album = PhotoAlbums.albums().first else {
            throw XCTSkip("library has no albums")
        }
        let rows = PhotoScan.newRows(watchSince: Date(), albumIds: [album.id], known: [])
        XCTAssertFalse(rows.isEmpty)
        XCTAssertEqual(Set(rows.map(\.album)), [safeAlbumName(album.name)])
        XCTAssertEqual(rows.count, album.count)
    }

    func testExportedBytesHashToWhatWeSend() async throws {
        try XCTSkipUnless(authorized, "photo access not granted")
        let rows = PhotoScan.newRows(watchSince: Date(timeIntervalSince1970: 1), albumIds: [], known: [])
        guard let first = rows.first else { throw XCTSkip("library has no photos") }
        let exported = try await PhotoExport.writeOriginal(assetId: first.assetId)
        defer { try? FileManager.default.removeItem(at: exported.url) }
        XCTAssertGreaterThan(exported.size, 0)
        XCTAssertEqual(exported.filename, first.filename)
        let hex = try Hashing.sha256Hex(fileAt: exported.url)
        XCTAssertEqual(hex.count, 64)
    }
}

final class LedgerTests: XCTestCase {
    private func makeLedger() -> Ledger {
        let url = FileManager.default.temporaryDirectory
            .appending(path: "ledger-\(UUID().uuidString).sqlite")
        return Ledger(url: url)
    }

    func testQueueDrainsOldestFirstAndCountsByStatus() async {
        let ledger = makeLedger()
        let older = PhotoRow(
            assetId: "a", filename: "a.jpg", album: "Camera", size: 0,
            dateTaken: 100, sha256: nil, status: PhotoStatus.pending, lastError: nil,
        )
        let newer = PhotoRow(
            assetId: "b", filename: "b.jpg", album: "Camera", size: 0,
            dateTaken: 200, sha256: nil, status: PhotoStatus.pending, lastError: nil,
        )
        await ledger.insertIgnore([newer, older])
        let next = await ledger.nextPending()
        XCTAssertEqual(next?.assetId, "a")
        await ledger.setStatus("a", PhotoStatus.sent, sha256: "abc", size: 42)
        let stillPending = await ledger.count(PhotoStatus.pending)
        let nowSent = await ledger.count(PhotoStatus.sent)
        XCTAssertEqual(stillPending, 1)
        XCTAssertEqual(nowSent, 1)
        let sent = await ledger.list(PhotoStatus.sent, limit: 10)
        XCTAssertEqual(sent.first?.sha256, "abc")
        XCTAssertEqual(sent.first?.size, 42)
    }

    /// Changing the album set clears the queue but keeps the sent history.
    func testDeletePendingKeepsSent() async {
        let ledger = makeLedger()
        await ledger.insertIgnore([
            PhotoRow(
                assetId: "a", filename: "a.jpg", album: "Camera", size: 0,
                dateTaken: 1, sha256: nil, status: PhotoStatus.pending, lastError: nil,
            ),
            PhotoRow(
                assetId: "b", filename: "b.jpg", album: "Camera", size: 0,
                dateTaken: 2, sha256: nil, status: PhotoStatus.sent, lastError: nil,
            ),
        ])
        await ledger.deletePending()
        let pending = await ledger.count(PhotoStatus.pending)
        let sent = await ledger.count(PhotoStatus.sent)
        let known = await ledger.knownIds()
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(sent, 1)
        XCTAssertEqual(known, ["b"])
    }

    func testInsertIgnoreDoesNotResurrectSentRows() async {
        let ledger = makeLedger()
        let row = PhotoRow(
            assetId: "a", filename: "a.jpg", album: "Camera", size: 0,
            dateTaken: 1, sha256: nil, status: PhotoStatus.pending, lastError: nil,
        )
        await ledger.insertIgnore([row])
        await ledger.setStatus("a", PhotoStatus.sent)
        await ledger.insertIgnore([row])
        let pending = await ledger.count(PhotoStatus.pending)
        let sent = await ledger.count(PhotoStatus.sent)
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(sent, 1)
    }
}
