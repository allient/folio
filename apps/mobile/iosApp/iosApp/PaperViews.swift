import SwiftUI
import PhotosUI
import Shared

/// The page's paper colour and template, painted by the same code as Android.
struct PaperBackground: View {
    let template: String
    let paperColor: String
    @Environment(\.displayScale) private var scale

    var body: some View {
        GeometryReader { space in
            let width = Int32(space.size.width * scale), height = Int32(space.size.height * scale)
            if width > 0, height > 0,
               let image = UIImage(data: IosPaperKt.paperPng(template: template, paperColor: paperColor, width: width, height: height)) {
                Image(uiImage: image).resizable()
            }
        }
    }
}

/// Chooses the paper colour and template of the page being read.
struct PaperSheet: View {
    /// A picture of the person's own as the page, or nil to remove it; the flag says whether it goes on every page.
    var picture: (UIImage?, Bool) -> Void = { _, _ in }
    @State private var everyPage = false
    @State private var picked: PhotosPickerItem?
    @State var template: String
    @State var paperColor: String
    let apply: (String, String, Bool) -> Void
    @Environment(\.dismiss) private var dismiss

    /// A custom paper colour is stored as "#RRGGBB", as on Android.
    static func stored(_ color: Color) -> String {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a)
        let byte = { (v: CGFloat) in Int((min(max(v, 0), 1) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", byte(r), byte(g), byte(b))
    }

    static func color(of stored: String) -> Color {
        guard stored.hasPrefix("#"), let value = Int32(exactly: Int(stored.dropFirst(), radix: 16) ?? -1) else { return .white }
        return Color(red: Double(value >> 16 & 255) / 255, green: Double(value >> 8 & 255) / 255, blue: Double(value & 255) / 255)
    }

    private let own = IosTemplates()

    @ViewBuilder
    private var ownPictures: some View {
        let items = own.list()
        if !items.isEmpty {
            ScrollView(.horizontal) {
                HStack(spacing: 12) {
                    ForEach(items, id: \.id) { item in
                        if let image = UIImage(contentsOfFile: own.path(id: item.id)) {
                            Button { picture(image, everyPage) } label: {
                                Image(uiImage: image).resizable().scaledToFit().frame(height: 110)
                                    .overlay(Rectangle().stroke(Color(.separator)))
                            }
                            .accessibilityLabel("Use my own picture")
                        }
                    }
                }
                .padding(.horizontal)
            }
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                ownPictures
                Toggle("All pages", isOn: $everyPage).padding(.horizontal)
                HStack {
                    PhotosPicker(selection: $picked, matching: .images) { Label("Use my own picture", systemImage: "photo") }
                    Spacer()
                    Button("Remove picture", role: .destructive) { picture(nil, everyPage) }
                }
                .padding()
                .onChange(of: picked) { _, item in
                    Task {
                        if let data = try? await item?.loadTransferable(type: Data.self), let image = UIImage(data: data) {
                            picture(image, everyPage)
                        }
                        picked = nil
                    }
                }
                ScrollView(.horizontal) {
                    HStack(spacing: 12) {
                        ForEach(IosPaperKt.paperPresets(), id: \.id) { preset in
                            let stored = preset.id == "white" ? "" : preset.id
                            Button { paperColor = stored; apply(template, paperColor, everyPage) } label: {
                                Circle().fill(Color(argb: preset.argb)).frame(width: 34, height: 34)
                                    .overlay(Circle().stroke(paperColor == stored ? Color.accentColor : Color(.separator), lineWidth: paperColor == stored ? 3 : 1))
                                    .frame(width: 44, height: 44)
                            }
                            .accessibilityLabel(paperName(preset.id))
                        }
                        ColorPicker("Custom colour", selection: Binding(get: { Self.color(of: paperColor) }, set: {
                            paperColor = Self.stored($0)
                            apply(template, paperColor, everyPage)
                        }), supportsOpacity: false)
                        .labelsHidden()
                    }
                    .padding(.horizontal)
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 110), spacing: 16)], spacing: 16) {
                    ForEach(IosPaperKt.pageTemplates(), id: \.id) { item in
                        Button { template = item.id; apply(template, paperColor, everyPage) } label: {
                            VStack {
                                PaperBackground(template: item.id, paperColor: paperColor)
                                    .aspectRatio(0.625, contentMode: .fit)
                                    .overlay(Rectangle().stroke(template == item.id ? Color.accentColor : Color(.separator), lineWidth: template == item.id ? 3 : 1))
                                Text(item.name).font(.caption).foregroundStyle(.primary).lineLimit(1)
                            }
                        }
                    }
                }
                .padding()
            }
            .navigationTitle("Paper")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
    }
}

extension Color {
    init(argb: Int32) {
        let value = UInt32(bitPattern: argb)
        self.init(red: Double((value >> 16) & 255) / 255, green: Double((value >> 8) & 255) / 255, blue: Double(value & 255) / 255)
    }
}

/// The name of a paper preset, as the library's colour menu shows it.
func paperName(_ id: String) -> Text {
    switch id {
    case "", "white": Text("White")
    case "beige": Text("Beige")
    case "dark": Text("Dark")
    case "#ECECEC": Text("Light gray")
    case "#FFF9D6": Text("Cream yellow")
    case "#E4F2E4": Text("Pale green")
    case "#E3EEF8": Text("Pale blue")
    case "#FBE6EA": Text("Pale pink")
    case "#111111": Text("Black")
    default: Text(verbatim: id)
    }
}
