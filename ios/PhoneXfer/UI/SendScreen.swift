import Photos
import PhotosUI
import SwiftUI

private enum DocumentPick: Identifiable {
    case files
    case folder

    var id: Self { self }

    var mode: DocumentPickerView.Mode {
        switch self {
        case .files: return .files
        case .folder: return .folder
        }
    }
}

/// Everything the sender does lives on this one page, in the order it is needed:
/// who the photos go to, what else can be sent by hand, the two settings that
/// decide what counts as a source, and the ledger last because it is the only
/// part that grows without limit.
struct SendScreen: View {
    @ObservedObject var model: SendModel
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    @State private var pairText = ""
    @State private var scanning = false
    @State private var picking = false
    @State private var documentPick: DocumentPick?
    @State private var photoPicks: [PhotosPickerItem] = []

    var body: some View {
        NavigationStack {
            List {
                if !model.readyToSend {
                    accessSection
                } else {
                    destinationSection
                    handPickSection
                    settingsSection
                    ledgerSection
                }
                aboutSection
            }
            .listStyle(.insetGrouped)
            .navigationTitle(L("role_send"))
            .onChange(of: photoPicks) { _, items in
                let ids = items.compactMap(\.itemIdentifier)
                photoPicks = []
                guard !ids.isEmpty else { return }
                Task { await model.addPhotos(ids) }
            }
            .sheet(isPresented: $scanning) {
                NavigationStack {
                    QRScannerView { text in
                        scanning = false
                        Task { await model.savePairing(text) }
                    }
                    .ignoresSafeArea()
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(L("back")) { scanning = false }
                        }
                    }
                }
            }
            .sheet(isPresented: $picking) {
                SourcePickerScreen(model: model)
            }
            .sheet(item: $documentPick) { pick in
                DocumentPickerView(mode: pick.mode) { urls in
                    documentPick = nil
                    guard !urls.isEmpty else { return }
                    Task {
                        switch pick {
                        case .files:
                            await model.addFiles(urls)
                        case .folder:
                            if let url = urls.first {
                                await model.addFolder(url)
                            }
                        }
                    }
                } onCancel: {
                    documentPick = nil
                }
            }
        }
        .tint(Theme.accent)
        .task {
            if model.access == .notDetermined { await model.requestAccess() }
            await model.refresh()
            model.start()
        }
        .onChange(of: scenePhase) { _, phase in
            // iOS has no foreground service: off screen means stopped.
            if phase == .active {
                model.start()
            } else {
                model.stop()
            }
        }
    }

    private var accessSection: some View {
        Section {
            Text(L("need_photo_access"))
            Button(L("grant_photo_access")) {
                Task { await model.requestAccess() }
            }
        }
    }

    private var destinationSection: some View {
        Section {
            if model.prefs.destReady {
                ForEach(model.prefs.peers) { peer in
                    Button {
                        model.selectPeer(peer.token)
                    } label: {
                        DeviceTile(peer: peer, active: peer.token == model.prefs.destToken)
                    }
                    .tint(.primary)
                }
                if let inFlight = model.transfer {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(L(inFlight.hashing ? "xfer_checking" : "notify_sending", inFlight.name))
                            .lineLimit(1)
                        ProgressView(value: inFlight.fraction)
                    }
                    .padding(.vertical, 2)
                } else {
                    Text(model.pendingCount > 0
                        ? L("queue_waiting", model.pendingCount)
                        : L("queue_clear"))
                }
                if model.stagingFiles || model.pendingFileCount > 0 {
                    Button(L("cancel_picked"), role: .destructive) {
                        Task { await model.cancelPickedFiles() }
                    }
                }
            } else {
                TextField(L("pair_hint"), text: $pairText)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button(L("save_pair")) {
                    let text = pairText
                    pairText = ""
                    Task { await model.savePairing(text) }
                }
                .disabled(Pairing.parse(pairText) == nil)
            }
            // Last row of the group, the way Settings ends a list of accounts
            // with the one that adds another.
            Button(L("scan_qr")) { scanning = true }
            if !model.statusText.isEmpty {
                Text(model.statusText)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        } header: {
            Text(L("section_dest"))
        } footer: {
            Text(L("hotspot_hint"))
        }
    }

    /// One shot: whatever is picked here is sent once and not remembered.
    private var handPickSection: some View {
        Section {
            PhotosPicker(
                selection: $photoPicks,
                matching: .any(of: [.images, .videos]),
                photoLibrary: .shared(),
            ) {
                DiscloseRow(label: L("pick_photos"))
            }
            Button { documentPick = .files } label: {
                DiscloseRow(label: L("pick_files"))
            }
            Button { documentPick = .folder } label: {
                DiscloseRow(label: L("pick_folder"))
            }
            if !model.pickNote.isEmpty {
                Text(model.pickNote)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        } header: {
            Text(L("section_pick"))
        } footer: {
            Text(L("pick_hint"))
        }
        // Rows that open something, not tinted verbs: the label stays black and
        // the chevron carries the meaning.
        .buttonStyle(.plain)
    }

    private var settingsSection: some View {
        Section {
            Button { picking = true } label: {
                DiscloseRow(label: sourceLabel)
            }
            .buttonStyle(.plain)
            if model.limitedAccess {
                Text(L("limited_access_hint"))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Toggle(L("auto_delete"), isOn: Binding(
                get: { model.prefs.autoDelete },
                set: { _ in model.toggleAutoDelete() },
            ))
            if model.prefs.autoDelete {
                Text(L("auto_delete_prompts"))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        } header: {
            Text(L("section_settings"))
        } footer: {
            Text(L("source_hint"))
        }
    }

    private var ledgerSection: some View {
        Section {
            Picker(L("section_ledger"), selection: Binding(
                get: { model.tab },
                set: { value in Task { await model.select(tab: value) } },
            )) {
                Text(L("tab_pending", model.pendingCount)).tag(PhotoStatus.pending)
                Text(L("tab_sent", model.sentCount)).tag(PhotoStatus.sent)
                Text(L("tab_deleted", model.deletedCount)).tag(PhotoStatus.deleted)
            }
            .pickerStyle(.segmented)
            if model.tab == PhotoStatus.pending, model.stagingFiles || model.pendingFileCount > 0 {
                Button(L("cancel_picked"), role: .destructive) {
                    Task { await model.cancelPickedFiles() }
                }
            }
            if model.tab == PhotoStatus.sent, model.sentCount > 0 {
                Button(L("delete_sent"), role: .destructive) {
                    Task { await model.deleteSent() }
                }
            }
            if model.rows.isEmpty {
                Text(L("ledger_empty")).foregroundStyle(.secondary)
            } else {
                ForEach(model.rows) { row in
                    photoRow(row)
                }
            }
        } header: {
            Text(L("section_ledger"))
        }
    }

    private func photoRow(_ row: PhotoRow) -> some View {
        HStack(spacing: 12) {
            if row.isPhoto {
                Thumb(assetId: row.assetId, side: 44)
            } else {
                Image(systemName: "doc")
                    .foregroundStyle(.secondary)
                    .frame(width: 44, height: 44)
                    .accessibilityLabel(L("pick_files"))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(row.filename).lineLimit(1)
                Text(row.size > 0 ? L("photo_meta", row.album, row.size / 1024) : row.album)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                if let error = row.lastError {
                    Text(error).font(.caption2).foregroundStyle(.red).lineLimit(2)
                }
            }
        }
    }

    private var aboutSection: some View {
        Section {
            Button { openURL(About.site) } label: {
                LabeledContent(L("about_site"), value: About.siteLabel)
            }
            .buttonStyle(.plain)
            Button { openURL(About.feedback) } label: {
                LabeledContent(L("about_feedback"), value: About.email)
            }
            .buttonStyle(.plain)
            LabeledContent(L("about_version"), value: About.version)
        } header: {
            Text(L("section_about"))
        }
    }

    private var sourceLabel: String {
        let names = model.prefs.sourceAlbumNames
        switch names.count {
        case 0: return L("source_all_new")
        case 1: return L("source_current", names[0])
        default: return L("source_multi", names[0], names.count)
        }
    }
}
