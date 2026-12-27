import Foundation

private let fileAllowed = Set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-()+ ")
private let deviceAllowed = Set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-")
private let albumBanned = Set("/\\:*?\"<>|")

private func isControl(_ ch: Character) -> Bool {
    ch.unicodeScalars.contains { CharacterSet.controlCharacters.contains($0) }
}

/// Mirrors Kotlin `substringAfterLast('/').substringAfterLast('\\')`.
private func lastPathPart(_ name: String) -> String {
    let afterSlash = name.split(separator: "/", omittingEmptySubsequences: false).last.map(String.init) ?? name
    return afterSlash.split(separator: "\\", omittingEmptySubsequences: false).last.map(String.init) ?? afterSlash
}

let fallbackPhotoName = "photo.jpg"
let fallbackVideoName = "video.mp4"
let fallbackFileName = "file.bin"

func safeFileName(_ name: String, fallback: String = fallbackPhotoName) -> String {
    let base = lastPathPart(name).trimmingCharacters(in: .whitespaces)
    let cleaned = String(base.map { fileAllowed.contains($0) ? $0 : "_" })
    return String((cleaned.isEmpty ? fallback : cleaned).prefix(120))
}

func safeAlbumName(_ name: String) -> String {
    let base = lastPathPart(name)
    let cleaned = String(base.map { isControl($0) || albumBanned.contains($0) ? "_" : $0 })
    let trimmed = cleaned.trimmingCharacters(in: CharacterSet(charactersIn: " ."))
    return trimmed.isEmpty ? "album" : String(trimmed.prefix(60))
}

func safeDeviceName(_ name: String) -> String {
    let base = name.trimmingCharacters(in: .whitespacesAndNewlines)
    let cleaned = String(base.map { deviceAllowed.contains($0) ? $0 : "_" })
    return String((cleaned.isEmpty ? "phone" : cleaned).prefix(40))
}

private let videoExtensions: Set<String> = [
    "mp4", "m4v", "mov", "3gp", "3gpp", "mkv", "webm", "avi",
]

func uniqueName(existing: Set<String>, name: String, fallback: String = fallbackPhotoName) -> String {
    let safe = safeFileName(name, fallback: fallback)
    if !existing.contains(safe) { return safe }
    let dot = safe.lastIndex(of: ".")
    let base: String
    let ext: String
    if let dot {
        base = String(safe[..<dot])
        ext = String(safe[dot...])
    } else {
        base = safe
        ext = ""
    }
    var index = 2
    while existing.contains("\(base)-\(index)\(ext)") { index += 1 }
    return "\(base)-\(index)\(ext)"
}

/// The gallery endpoint carries photos and videos alike; the receiver reads the
/// extension to know which folder the bytes belong in.
func isVideoName(_ name: String) -> Bool {
    let ext = name.split(separator: ".").last.map { String($0).lowercased() } ?? ""
    return videoExtensions.contains(ext)
}

private let pingDevice = try? NSRegularExpression(pattern: "\"device\"\\s*:\\s*\"([^\"]*)\"")

/// Receivers older than this field just answer `{"ok":true}`; then we have no name.
func deviceFromPing(_ body: String) -> String {
    guard let regex = pingDevice else { return "" }
    let range = NSRange(body.startIndex..., in: body)
    guard let match = regex.firstMatch(in: body, range: range),
          let captured = Range(match.range(at: 1), in: body) else {
        return ""
    }
    let raw = String(body[captured])
    return raw.isEmpty ? "" : safeDeviceName(raw)
}

/// The receiver always sits on a private address, so nothing here ever leaves
/// the local link — a hotspot host reads as cellular while its bytes stay on
/// its own subnet. Only a phone with no link at all has nowhere to send.
func networkAllowed(hasWifi: Bool, hasCellular: Bool) -> Bool {
    hasWifi || hasCellular
}
