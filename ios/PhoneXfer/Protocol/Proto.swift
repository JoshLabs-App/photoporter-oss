import Foundation

/// Wire contract shared with the Android app. Keep both sides in step.
enum Proto {
    static let port = 17412
    static let putPath = "/v1/photo"

    /// Same headers as a photo; the payload lands outside the picture folders.
    static let putFilePath = "/v1/file"
    static let pingPath = "/v1/ping"
    static let headerDevice = "X-Device"
    static let headerFilename = "X-Filename"
    static let headerAlbum = "X-Album"
    static let headerSha256 = "X-Sha256"
    static let serviceType = "_phonexfer._tcp"
    /// Not a product limit, just a guard against an absurd size. What really
    /// decides is free space: on this phone to stage it, on the receiver to keep it.
    static let maxBytes: Int64 = 64 * 1024 * 1024 * 1024

    /// Never fill the phone to the last byte.
    static let spaceReserveBytes: Int64 = 256 * 1024 * 1024
    static let probeTimeout: TimeInterval = 4
    static let uploadTimeout: TimeInterval = 120
}
