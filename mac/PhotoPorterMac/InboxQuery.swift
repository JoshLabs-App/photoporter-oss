import Foundation

struct InboxFolder: Identifiable, Hashable {
    var id: String { label }
    let label: String
    let count: Int
    let url: URL
}

struct InboxItem: Identifiable, Hashable {
    let id: URL
    let url: URL
    let isVideo: Bool
}

struct Inbox {
    let folders: [InboxFolder]
    let recent: [InboxItem]
}

enum InboxQuery {
    struct Root: Identifiable {
        let id: String
        let labelKey: String
        let url: URL
    }

    private static let roots: [(URL, Bool)] = {
        let home = FileManager.default.homeDirectoryForCurrentUser
        return [
            (home.appending(path: "Pictures"), false),
            (home.appending(path: "Movies"), true),
            (home.appending(path: "Downloads"), false),
        ]
    }()

    static func inboxRoots() -> [Root] {
        [
            Root(id: "photos", labelKey: "inbox_root_photos", url: phoneInboxRoot(at: 0)),
            Root(id: "movies", labelKey: "inbox_root_movies", url: phoneInboxRoot(at: 1)),
            Root(id: "files", labelKey: "inbox_root_files", url: phoneInboxRoot(at: 2)),
        ]
    }

    private static func phoneInboxRoot(at index: Int) -> URL {
        roots[index].0.appending(path: "PhoneInbox", directoryHint: .isDirectory)
    }

    static func read(recentLimit: Int = 60) -> Inbox {
        var counts: [String: Int] = [:]
        var folderURLs: [String: URL] = [:]
        var recent: [InboxItem] = []

        for (root, defaultVideo) in roots {
            let inbox = root.appending(path: "PhoneInbox", directoryHint: .isDirectory)
            guard let devices = try? FileManager.default.contentsOfDirectory(
                at: inbox,
                includingPropertiesForKeys: [.isDirectoryKey],
                options: [.skipsHiddenFiles],
            ) else { continue }

            for deviceDir in devices where (try? deviceDir.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true {
                guard let albums = try? FileManager.default.contentsOfDirectory(
                    at: deviceDir,
                    includingPropertiesForKeys: [.isDirectoryKey, .contentModificationDateKey],
                    options: [.skipsHiddenFiles],
                ) else { continue }

                let deviceName = deviceDir.lastPathComponent
                for albumDir in albums where (try? albumDir.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true {
                    let albumName = albumDir.lastPathComponent
                    let label = "\(deviceName)/\(albumName)"
                    folderURLs[label] = albumDir
                    guard let files = try? FileManager.default.contentsOfDirectory(
                        at: albumDir,
                        includingPropertiesForKeys: [.contentModificationDateKey],
                        options: [.skipsHiddenFiles],
                    ) else { continue }

                    for file in files where !file.hasDirectoryPath {
                        counts[label, default: 0] += 1
                        if recent.count < recentLimit {
                            recent.append(InboxItem(
                                id: file,
                                url: file,
                                isVideo: defaultVideo || isVideoName(file.lastPathComponent),
                            ))
                        }
                    }
                }
            }
        }

        recent.sort { lhs, rhs in
            let lDate = (try? lhs.url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
            let rDate = (try? rhs.url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
            return lDate > rDate
        }

        let folders = counts.keys.sorted().map { label in
            InboxFolder(label: label, count: counts[label] ?? 0, url: folderURLs[label]!)
        }
        return Inbox(folders: folders, recent: Array(recent.prefix(recentLimit)))
    }
}
