import SwiftUI

struct ReceiveScreen: View {
    @StateObject private var model = ReceiveModel.shared
    @Environment(\.openURL) private var openURL

    var body: some View {
        NavigationStack {
            List {
                Section {
                    LabeledContent(L("device_name"), value: model.deviceName)
                    LabeledContent(L("label_address"), value: "\(model.ip):\(model.port)")
                    LabeledContent(L("label_received"), value: "\(model.receivedCount)")
                } footer: {
                    Text(L("inbox_path"))
                }

                Section(L("qr_cd")) {
                    VStack(spacing: 12) {
                        if let qr = model.qrImage {
                            qr
                                .interpolation(.none)
                                .padding(8)
                                .background(Color.white)
                                .frame(width: 200, height: 200)
                        }
                        Text(model.pairingCode)
                            .font(.caption.monospaced())
                            .textSelection(.enabled)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .listRowInsets(EdgeInsets(top: 16, leading: 16, bottom: 16, trailing: 16))
                }

                if model.inbox.folders.isEmpty {
                    Section(L("inbox_folders")) {
                        ForEach(model.inboxRoots) { root in
                            Button {
                                model.revealInFinder(at: root.url)
                            } label: {
                                DiscloseRow(label: L(root.labelKey))
                            }
                            .buttonStyle(.plain)
                        }
                        Text(L("inbox_empty"))
                            .foregroundStyle(.secondary)
                    }
                } else {
                    Section(L("inbox_folders")) {
                        ForEach(model.inbox.folders) { folder in
                            Button {
                                model.revealInFinder(at: folder.url)
                            } label: {
                                DiscloseRow(
                                    label: folder.label,
                                    value: L("source_count", folder.count),
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    Section(L("inbox_recent")) {
                        ForEach(model.inbox.recent) { item in
                            Button {
                                model.open(item)
                            } label: {
                                HStack {
                                    Image(systemName: item.isVideo ? "film" : "photo")
                                        .foregroundStyle(.secondary)
                                    Text(item.url.lastPathComponent)
                                        .lineLimit(1)
                                }
                            }
                            .contextMenu {
                                Button(L("reveal_finder")) {
                                    model.revealInFinder(item)
                                }
                            }
                        }
                    }
                }

                aboutSection
            }
            .navigationTitle(L("role_receive"))
        }
        .tint(Theme.accent)
    }

    private var aboutSection: some View {
        Section(L("section_about")) {
            Button { openURL(About.site) } label: {
                DiscloseRow(label: L("about_site"), value: About.siteLabel)
            }
            .buttonStyle(.plain)
            Button { openURL(About.feedback) } label: {
                DiscloseRow(label: L("about_feedback"), value: About.email)
            }
            .buttonStyle(.plain)
            LabeledContent(L("about_version"), value: About.version)
        }
    }
}
