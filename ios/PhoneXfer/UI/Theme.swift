import SwiftUI
import UIKit

enum Theme {
    /// iOS has no wallpaper palette to follow, so it always wears the teal the
    /// Android build falls back to. The two phones then look like one app.
    static let accent = Color(UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 0.298, green: 0.855, blue: 0.855, alpha: 1)
            : UIColor(red: 0.0, green: 0.416, blue: 0.416, alpha: 1)
    })
}

/// A row that opens something, wearing the chevron Settings puts on those rows.
/// `NavigationLink` would draw it for us, but these rows raise sheets and
/// pickers rather than pushing a page.
struct DiscloseRow: View {
    let label: String

    var body: some View {
        HStack {
            Text(label)
            Spacer(minLength: 8)
            Image(systemName: "chevron.right")
                .font(.footnote.weight(.semibold))
                .foregroundStyle(.tertiary)
        }
        .contentShape(Rectangle())
    }
}

/// One paired receiver. The one getting the photos right now carries the check.
struct DeviceTile: View {
    let peer: Peer
    let active: Bool

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "iphone")
            VStack(alignment: .leading, spacing: 2) {
                Text(peer.name.isEmpty ? peer.host : peer.name).lineLimit(1)
                Text(L("listening", peer.host, peer.port))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            if active {
                Image(systemName: "checkmark")
                    .accessibilityLabel(L("peer_active"))
            }
        }
    }
}
