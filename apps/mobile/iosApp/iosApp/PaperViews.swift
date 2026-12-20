import SwiftUI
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
    @State var template: String
    @State var paperColor: String
    let apply: (String, String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                ScrollView(.horizontal) {
                    HStack(spacing: 12) {
                        ForEach(IosPaperKt.paperPresets(), id: \.id) { preset in
                            let stored = preset.id == "white" ? "" : preset.id
                            Button { paperColor = stored; apply(template, paperColor) } label: {
                                Circle().fill(Color(argb: preset.argb)).frame(width: 34, height: 34)
                                    .overlay(Circle().stroke(paperColor == stored ? Color.accentColor : Color(.separator), lineWidth: paperColor == stored ? 3 : 1))
                                    .frame(width: 44, height: 44)
                            }
                            .accessibilityLabel("Paper \(preset.id)")
                        }
                    }
                    .padding(.horizontal)
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 110), spacing: 16)], spacing: 16) {
                    ForEach(IosPaperKt.pageTemplates(), id: \.id) { item in
                        Button { template = item.id; apply(template, paperColor) } label: {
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

private extension Color {
    init(argb: Int32) {
        let value = UInt32(bitPattern: argb)
        self.init(red: Double((value >> 16) & 255) / 255, green: Double((value >> 8) & 255) / 255, blue: Double(value & 255) / 255)
    }
}
