import SwiftUI

/// Picking albums means their whole contents, old photos included. Picking none
/// means only what arrives after sending was switched on.
struct SourcePickerScreen: View {
    @ObservedObject var model: SendModel
    @Environment(\.dismiss) private var dismiss

    @State private var albums: [AlbumInfo] = []
    @State private var selected: Set<String> = []
    @State private var loading = true

    var body: some View {
        NavigationStack {
            List {
                if loading {
                    Text(L("source_loading")).foregroundStyle(.secondary)
                } else if albums.isEmpty {
                    Text(L("source_empty")).foregroundStyle(.secondary)
                } else {
                    ForEach(albums) { album in
                        Button {
                            toggle(album.id)
                        } label: {
                            HStack(spacing: 12) {
                                Thumb(assetId: album.coverAssetId, side: 48)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(album.name).lineLimit(1)
                                    Text(L("source_count", album.count))
                                        .font(.footnote)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                if selected.contains(album.id) {
                                    Image(systemName: "checkmark")
                                        .accessibilityLabel(L("source_unpick"))
                                }
                            }
                        }
                        .tint(.primary)
                    }
                }
            }
            .navigationTitle(L("source_pick_title"))
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L("back")) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(saveLabel) {
                        let picked = albums.filter { selected.contains($0.id) }
                            .map { (id: $0.id, name: $0.name) }
                        dismiss()
                        Task { await model.saveSources(picked) }
                    }
                }
            }
            .task { await load() }
        }
    }

    private var saveLabel: String {
        let picked = albums.filter { selected.contains($0.id) }
        guard !picked.isEmpty else { return L("source_save_none") }
        return L("source_save", picked.count, picked.reduce(0) { $0 + $1.count })
    }

    private func toggle(_ id: String) {
        if selected.contains(id) {
            selected.remove(id)
        } else {
            selected.insert(id)
        }
    }

    private func load() async {
        selected = Set(model.prefs.sourceAlbumIds)
        albums = await Task.detached { PhotoAlbums.albums() }.value
        loading = false
    }
}
