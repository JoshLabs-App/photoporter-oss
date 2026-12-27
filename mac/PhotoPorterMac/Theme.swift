import AppKit
import SwiftUI

enum Theme {
    static let accent = Color(nsColor: NSColor(name: nil) { appearance in
        appearance.name == .darkAqua
            ? NSColor(red: 0.298, green: 0.855, blue: 0.855, alpha: 1)
            : NSColor(red: 0.0, green: 0.416, blue: 0.416, alpha: 1)
    })
}

struct DiscloseRow: View {
    let label: String
    var value: String?

    var body: some View {
        HStack {
            Text(label)
            Spacer(minLength: 8)
            if let value {
                Text(value)
                    .foregroundStyle(.secondary)
            }
            Image(systemName: "chevron.right")
                .font(.footnote.weight(.semibold))
                .foregroundStyle(.tertiary)
        }
        .contentShape(Rectangle())
    }
}

func L(_ key: String, _ args: CVarArg...) -> String {
    let format = NSLocalizedString(key, comment: "")
    guard !args.isEmpty else { return format }
    return String(format: format, locale: Locale.current, arguments: args)
}
