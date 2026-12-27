import Foundation

/// Where a user goes when the app is not doing what they expect. Shown at the
/// bottom of the screen on all three platforms, with the build spelled out so a
/// report says which one it came from.
enum About {
    static let email = "hello@joshlabs.app"
    static let siteLabel = "joshlabs.app"

    static let site = URL(string: "https://joshlabs.app/photo-porter/")!

    static var feedback: URL {
        let subject = "PhotoPorter Desktop \(version) feedback"
            .addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "feedback"
        return URL(string: "mailto:\(email)?subject=\(subject)")!
    }

    static var version: String {
        let info = Bundle.main.infoDictionary
        let marketing = info?["CFBundleShortVersionString"] as? String ?? "?"
        let build = info?["CFBundleVersion"] as? String ?? "?"
        return "\(marketing) (\(build))"
    }
}
