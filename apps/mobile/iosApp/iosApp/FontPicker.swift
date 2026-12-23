import SafariServices
import SwiftUI
import UniformTypeIdentifiers
import Shared

/// The row that opens the font list, with the chosen face written in itself.
struct FontRow: View {
    @Binding var font: String

    var body: some View {
        NavigationLink { FontPicker(font: $font) } label: {
            LabeledContent("Font") {
                if font.isEmpty { Text("Original") } else { Text(verbatim: TextFace.label(font)).font(TextFace.sample(font, size: 18)) }
            }
        }
    }
}

/// Every face, each written in itself: the person's own, the handwritten ones and the typed ones.
struct FontPicker: View {
    @Binding var font: String
    @State private var query = ""
    @State private var own = TextFace.own
    @State private var adding = false
    @Environment(\.dismiss) private var dismiss

    private func found(_ names: [String]) -> [String] {
        query.isEmpty ? names : names.filter { TextFace.label($0).localizedStandardContains(query) }
    }

    var body: some View {
        List {
            if font.isEmpty && query.isEmpty { Label("Original", systemImage: "checkmark") }
            section("Yours", found(own), removable: true)
            section("Handwritten", found(TextFace.hand))
            section("Typed", found(TextFace.system))
        }
        .overlay { if found(own + TextFace.hand + TextFace.system).isEmpty { ContentUnavailableView.search(text: query) } }
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search fonts")
        .navigationTitle("Font")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .primaryAction) { Button("Add font", systemImage: "plus") { adding = true }.labelStyle(.titleAndIcon) } }
        .sheet(isPresented: $adding) {
            AddFont { name in
                adding = false
                own = TextFace.own
                font = name
            }
            .tint(Color.sage)
        }
    }

    @ViewBuilder
    private func section(_ title: LocalizedStringKey, _ names: [String], removable: Bool = false) -> some View {
        if !names.isEmpty {
            Section(title) {
                ForEach(names, id: \.self) { name in
                    Button { font = name; dismiss() } label: {
                        HStack {
                            Text(verbatim: TextFace.label(name)).font(TextFace.sample(name, size: 22)).foregroundStyle(Color.primary)
                            Spacer()
                            if name == font { Image(systemName: "checkmark") }
                        }
                        .frame(minHeight: 34).contentShape(Rectangle())
                    }
                    .accessibilityAddTraits(name == font ? .isSelected : [])
                    .swipeActions {
                        // Notes keep the copy they were written with.
                        if removable {
                            Button("Remove", systemImage: "trash", role: .destructive) {
                                TextFace.remove(name)
                                own = TextFace.own
                                if font == name { font = "Caveat" }
                            }
                        }
                    }
                }
            }
        }
    }
}

/// A gallery of free handwritten fonts, added with one tap, and the steps to use a font file. The samples are pictures in
/// the app: Google Fonts is asked only for a font that is tapped.
private struct AddFont: View {
    let added: (String) -> Void
    @State private var query = ""
    @State private var style = FontGallery.Style.cursive
    @State private var fetching: String?
    @State private var problem: LocalizedStringKey?
    @Environment(\.dismiss) private var dismiss

    private static let styles: [(style: FontGallery.Style, title: LocalizedStringKey)] = [
        (.cursive, "Cursive"), (.print, "Neat print"), (.notes, "Quick notes"), (.marker, "Marker and brush"), (.hindi, "Hindi"), (.chinese, "Chinese")]

    private var typed: String { FontGallery.shared.cleanName(typed: query) }
    private var matches: [FontGallery.Entry] {
        FontGallery.shared.fonts.filter { typed.isEmpty ? $0.style == style : $0.name.localizedStandardContains(typed) }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("Tap a font to add it. They are free and come from Google Fonts. Google sees the font's name and your internet address, never your notes.")
                        .font(.subheadline).foregroundStyle(.secondary)
                    if typed.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(Self.styles, id: \.style.name) { item in
                                    Chip(selected: style == item.style) { style = item.style } label: { Text(item.title).font(.subheadline) }
                                }
                            }
                        }
                    }
                    if let problem { Text(problem).font(.subheadline).foregroundStyle(.red) }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 190), spacing: 10)], spacing: 10) {
                        ForEach(matches, id: \.name) { card($0) }
                    }
                    if typed.count >= 2, !matches.contains(where: { $0.name.caseInsensitiveCompare(typed) == .orderedSame }) {
                        Button { add(typed) } label: {
                            HStack {
                                if fetching == typed { ProgressView() } else { Image(systemName: "arrow.down.circle") }
                                Text("Add “\(typed)” from Google Fonts")
                            }
                            .frame(maxWidth: .infinity, minHeight: 32)
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding()
            }
            .disabled(fetching != nil)
            .background(Color(.systemGroupedBackground))
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search fonts")
            .onChange(of: query) { problem = nil }
            .navigationTitle("Add font")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { NavigationLink("Use a font file") { FontFileGuide(added: added) } }
            }
        }
    }

    private func card(_ entry: FontGallery.Entry) -> some View {
        let owned = TextFace.owned(entry.name) != nil
        return Button { add(entry.name) } label: {
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    if let path = Bundle.main.path(forResource: entry.sample, ofType: "webp"), let picture = UIImage(contentsOfFile: path) {
                        Image(uiImage: picture).renderingMode(.template).resizable().scaledToFit().foregroundStyle(Color.primary)
                            .frame(maxWidth: .infinity, minHeight: 34, maxHeight: 34, alignment: .leading)
                    }
                    Text(verbatim: entry.name).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
                if fetching == entry.name { ProgressView() } else { Image(systemName: owned ? "checkmark" : "arrow.down.circle") }
            }
            .padding(12)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .foregroundStyle(Color.accentColor)
        .accessibilityLabel(owned ? "Use \(entry.name)" : "Add \(entry.name)")
    }

    private func add(_ name: String) {
        if let had = TextFace.owned(name) { return added(had) }
        guard fetching == nil else { return }
        fetching = name
        problem = nil
        Task { @MainActor in
            let answer = await GoogleFonts.fetch(name)
            fetching = nil
            switch answer {
            case .added(let font): added(font)
            case .unknown: problem = "Couldn't get “\(name)” from Google Fonts. Check the spelling and your connection."
            case .failed: problem = "Couldn't download the font. Check your connection, or use a font file instead."
            }
        }
    }
}

/// Fonts straight from Google Fonts. Only the font's name is sent: no cookies, and a plain browser name, for which
/// Google answers with the whole font as TrueType.
enum GoogleFonts {
    enum Answer { case added(String), unknown, failed }

    static func fetch(_ typed: String) async -> Answer {
        let session = URLSession(configuration: .ephemeral)
        defer { session.finishTasksAndInvalidate() }
        // Google's names are case-sensitive: "great vibes" is tried as "Great Vibes" too.
        let capitals = typed.split(separator: " ").map { $0.prefix(1).uppercased() + $0.dropFirst() }.joined(separator: " ")
        for name in typed == capitals ? [typed] : [typed, capitals] {
            var address = URLComponents(string: "https://fonts.googleapis.com/css2")!
            address.queryItems = [URLQueryItem(name: "family", value: name)]
            guard let url = address.url else { return .unknown }
            do {
                let (sheet, answer) = try await session.data(for: request(url))
                let status = (answer as? HTTPURLResponse)?.statusCode ?? 0
                if status == 400 || status == 404 { continue }
                guard status == 200, let found = String(decoding: sheet, as: UTF8.self).firstMatch(of: /url\((https:\/\/fonts\.gstatic\.com\/[^)\s]+\.(?:ttf|otf))\)/),
                      let file = URL(string: String(found.1)) else { return .failed }
                let (saved, reply) = try await session.download(for: request(file))
                defer { try? FileManager.default.removeItem(at: saved) }
                guard (reply as? HTTPURLResponse)?.statusCode == 200, let font = TextFace.keep(saved, as: name) else { return .failed }
                return .added(font)
            } catch { return .failed }
        }
        return .unknown
    }

    private static func request(_ url: URL) -> URLRequest {
        var request = URLRequest(url: url, timeoutInterval: 20)
        request.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        return request
    }
}

/// How to get a font from a website, for someone who never has.
private struct FontFileGuide: View {
    let added: (String) -> Void
    @State private var browsing = false
    @State private var choosing = false
    @State private var problem: LocalizedStringKey?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                step(1, "Find a font you like", "Google Fonts is free and needs no account. Other font sites work too.") {
                    Button("Open Google Fonts", systemImage: "safari") { browsing = true }.buttonStyle(.bordered)
                }
                step(2, "Download it", "Open the font, tap “Get font”, then “Download all”. The file goes to your Downloads folder. You don't need to open or unzip it.") { EmptyView() }
                step(3, "Add it to Folio", "Come back here, tap the button and pick the file you downloaded: ZIP, TTF or OTF.") {
                    Button("Choose the file", systemImage: "folder") { choosing = true }.buttonStyle(.borderedProminent)
                    if let problem { Text(problem).font(.subheadline).foregroundStyle(.red) }
                }
                Text("Use only fonts you have the right to use. They stay on this device.").font(.footnote).foregroundStyle(.secondary)
            }
            .controlSize(.large)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(24)
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Use a font file")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $browsing) { FontSite().ignoresSafeArea() }
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.font, .zip]) { result in
            guard case .success(let url) = result else { return }
            switch TextFace.add(url) {
            case .added(let name): added(name)
            case .refused(let why): problem = why
            }
        }
    }

    private func step(_ number: Int, _ title: LocalizedStringKey, _ detail: LocalizedStringKey, @ViewBuilder action: () -> some View) -> some View {
        HStack(alignment: .top, spacing: 16) {
            Text(verbatim: "\(number)").font(TextFace.sample("Caveat", size: 44)).foregroundStyle(Color.accentColor).frame(width: 28)
            VStack(alignment: .leading, spacing: 8) {
                Text(title).font(.headline)
                Text(detail).font(.subheadline).foregroundStyle(.secondary)
                action()
            }
        }
    }
}

private struct FontSite: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> SFSafariViewController { SFSafariViewController(url: URL(string: "https://fonts.google.com/")!) }
    func updateUIViewController(_ controller: SFSafariViewController, context: Context) {}
}
