import Foundation
import SQLite3

enum PhotoStatus {
    static let pending = "pending"
    static let sent = "sent"
    static let deleted = "deleted"
}

/// A queued row is either a library photo or a hand-picked file waiting in the outbox.
enum ItemKind {
    static let photo = "photo"
    static let file = "file"
}

struct PhotoRow: Identifiable, Equatable, Sendable {
    /// The asset's local identifier for photos, the outbox name for files.
    let assetId: String
    var filename: String
    var album: String
    var size: Int64
    var dateTaken: Double
    var sha256: String?
    var status: String
    var lastError: String?
    var kind: String = ItemKind.photo

    var id: String { assetId }
    var isPhoto: Bool { kind == ItemKind.photo }
}

/// The ledger the product promises: 未传 / 已传 / 已删, kept across launches.
actor Ledger {
    private var db: OpaquePointer?

    init(url: URL) {
        try? FileManager.default.createDirectory(
            at: url.deletingLastPathComponent(),
            withIntermediateDirectories: true,
        )
        guard sqlite3_open(url.path, &db) == SQLITE_OK else {
            db = nil
            return
        }
        exec("PRAGMA journal_mode=WAL;")
        exec(
            """
            CREATE TABLE IF NOT EXISTS photos(
              assetId TEXT PRIMARY KEY,
              filename TEXT NOT NULL,
              album TEXT NOT NULL,
              size INTEGER NOT NULL,
              dateTaken REAL NOT NULL,
              sha256 TEXT,
              status TEXT NOT NULL,
              lastError TEXT,
              kind TEXT NOT NULL DEFAULT '\(ItemKind.photo)'
            );
            """,
        )
        // Ledgers written before hand-picked files existed; sent history has to survive.
        exec("ALTER TABLE photos ADD COLUMN kind TEXT NOT NULL DEFAULT '\(ItemKind.photo)';")
        exec("CREATE INDEX IF NOT EXISTS photos_status ON photos(status, dateTaken);")
    }

    deinit {
        if let db { sqlite3_close(db) }
    }

    func knownIds() -> Set<String> {
        var out = Set<String>()
        query("SELECT assetId FROM photos;") { stmt in
            out.insert(text(stmt, 0))
        }
        return out
    }

    func insertIgnore(_ rows: [PhotoRow]) {
        guard !rows.isEmpty else { return }
        exec("BEGIN;")
        for row in rows {
            let sql = """
            INSERT OR IGNORE INTO photos(assetId, filename, album, size, dateTaken, sha256, status, lastError, kind)
            VALUES(?,?,?,?,?,NULL,?,NULL,?);
            """
            var stmt: OpaquePointer?
            guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { continue }
            bind(stmt, 1, row.assetId)
            bind(stmt, 2, row.filename)
            bind(stmt, 3, row.album)
            sqlite3_bind_int64(stmt, 4, row.size)
            sqlite3_bind_double(stmt, 5, row.dateTaken)
            bind(stmt, 6, row.status)
            bind(stmt, 7, row.kind)
            sqlite3_step(stmt)
            sqlite3_finalize(stmt)
        }
        exec("COMMIT;")
    }

    /// Oldest first, so a big album drains in the order the photos were taken.
    func nextPending() -> PhotoRow? {
        var out: PhotoRow?
        query("SELECT * FROM photos WHERE status = 'pending' ORDER BY dateTaken ASC LIMIT 1;") { stmt in
            out = read(stmt)
        }
        return out
    }

    func count(_ status: String) -> Int {
        var out = 0
        query("SELECT COUNT(*) FROM photos WHERE status = '\(status)';") { stmt in
            out = Int(sqlite3_column_int64(stmt, 0))
        }
        return out
    }

    func count(_ status: String, kind: String) -> Int {
        var out = 0
        query("SELECT COUNT(*) FROM photos WHERE status = '\(status)' AND kind = '\(kind)';") { stmt in
            out = Int(sqlite3_column_int64(stmt, 0))
        }
        return out
    }

    func list(_ status: String, limit: Int) -> [PhotoRow] {
        var out: [PhotoRow] = []
        query("SELECT * FROM photos WHERE status = '\(status)' ORDER BY dateTaken DESC LIMIT \(limit);") { stmt in
            out.append(read(stmt))
        }
        return out
    }

    func ids(_ status: String, kind: String) -> [String] {
        var out: [String] = []
        query("SELECT assetId FROM photos WHERE status = '\(status)' AND kind = '\(kind)';") { stmt in
            out.append(text(stmt, 0))
        }
        return out
    }

    func setStatus(_ assetId: String, _ status: String, error: String? = nil, sha256: String? = nil, size: Int64? = nil) {
        let sql = """
        UPDATE photos SET status = ?, lastError = ?,
          sha256 = COALESCE(?, sha256), size = COALESCE(?, size)
        WHERE assetId = ?;
        """
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        bind(stmt, 1, status)
        bind(stmt, 2, error)
        bind(stmt, 3, sha256)
        if let size { sqlite3_bind_int64(stmt, 4, size) } else { sqlite3_bind_null(stmt, 4) }
        bind(stmt, 5, assetId)
        sqlite3_step(stmt)
        sqlite3_finalize(stmt)
    }

    /// For a queued row whose bytes are gone: it can never be sent, and leaving
    /// it pending would stall everything behind it.
    func delete(_ assetId: String) {
        let sql = "DELETE FROM photos WHERE assetId = ?;"
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        bind(stmt, 1, assetId)
        sqlite3_step(stmt)
        sqlite3_finalize(stmt)
    }

    /// Changing the album set drops the queued photos but keeps sent/deleted
    /// history, and leaves hand-picked files alone: those were asked for once.
    func deletePending() {
        exec("DELETE FROM photos WHERE status = 'pending' AND kind = '\(ItemKind.photo)';")
    }

    /// Drops queued one-shot files/folders without touching album sources or history.
    func deletePendingFiles() {
        exec("DELETE FROM photos WHERE status = 'pending' AND kind = '\(ItemKind.file)';")
    }

    // MARK: - SQLite plumbing

    private func exec(_ sql: String) {
        sqlite3_exec(db, sql, nil, nil, nil)
    }

    private func query(_ sql: String, each: (OpaquePointer) -> Void) {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        while sqlite3_step(stmt) == SQLITE_ROW, let stmt {
            each(stmt)
        }
        sqlite3_finalize(stmt)
    }

    private func bind(_ stmt: OpaquePointer?, _ index: Int32, _ value: String?) {
        if let value {
            sqlite3_bind_text(stmt, index, value, -1, SQLITE_TRANSIENT)
        } else {
            sqlite3_bind_null(stmt, index)
        }
    }

    private func text(_ stmt: OpaquePointer, _ index: Int32) -> String {
        guard let raw = sqlite3_column_text(stmt, index) else { return "" }
        return String(cString: raw)
    }

    private func optionalText(_ stmt: OpaquePointer, _ index: Int32) -> String? {
        guard let raw = sqlite3_column_text(stmt, index) else { return nil }
        let value = String(cString: raw)
        return value.isEmpty ? nil : value
    }

    private func read(_ stmt: OpaquePointer) -> PhotoRow {
        PhotoRow(
            assetId: text(stmt, 0),
            filename: text(stmt, 1),
            album: text(stmt, 2),
            size: sqlite3_column_int64(stmt, 3),
            dateTaken: sqlite3_column_double(stmt, 4),
            sha256: optionalText(stmt, 5),
            status: text(stmt, 6),
            lastError: optionalText(stmt, 7),
            kind: text(stmt, 8),
        )
    }
}

private let SQLITE_TRANSIENT = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
