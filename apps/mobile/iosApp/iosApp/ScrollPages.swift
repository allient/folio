import SwiftUI
import Shared

/// The notebook's pages one under another; the one in the middle is the current page.
struct ScrollPages: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @Binding var index: Int
    let aspect: CGFloat
    @State private var shown = 0
    @AppStorage("page-boundary") private var boundary = false
    /// The zoom every page shares, applied when the fingers lift (Android's issue #13: resizing every page on each
    /// frame froze heavy documents). While pinching the list is scaled as one picture.
    @State private var zoom: CGFloat = 1
    @GestureState private var pinch: CGFloat = 1
    @State private var pinchAnchor = UnitPoint.center

    var body: some View {
        let pages = library.core.notebook(id: noteId)?.pages ?? []
        // Every page gets a fixed size from the width: a lazy stack that has to ask each canvas for one never settles.
        GeometryReader { space in
        let width = max(space.size.width - 16, 1) * zoom
        ScrollViewReader { scroller in
        ScrollView(zoom > 1 ? [.vertical, .horizontal] : .vertical) {
            LazyVStack(spacing: 8) {
                ForEach(pages, id: \.id) { page in
                    // A canvas has no size of its own inside a scroll view: the clear sheet gives it one.
                    Color.clear.frame(width: width, height: width / aspect).overlay {
                        PenPage(library: library, noteId: noteId, pageId: page.id, dark: IosPaperKt.paperIsDark(paperColor: page.paperColor), version: library.inkVersion, pencilOnly: true)
                            // A canvas places its strokes for one size: a new zoom draws the page again.
                            .id(page.id + page.paperColor + layerKey(page) + "\(zoom)")
                            .background(PageObjectsLayer(page: page).id(library.revision))
                            .background(PaperBackground(template: page.template_, paperColor: page.paperColor))
                            .overlay(Rectangle().stroke(boundary ? Color.gray : Color(.separator), lineWidth: boundary ? 2 : 0.5).allowsHitTesting(false))
                    }
                }
            }
            .scrollTargetLayout()
            .frame(minWidth: space.size.width)
        }
        .scaleEffect(pinch, anchor: pinchAnchor)
        // Two fingers zoom; the Pencil writes and one finger scrolls.
        .simultaneousGesture(MagnifyGesture()
            .updating($pinch) { value, state, _ in state = value.magnification }
            .onChanged { value in pinchAnchor = value.startAnchor }
            .onEnded { value in
                let next = min(max(zoom * value.magnification, 0.5), 4)
                guard abs(next - zoom) > 0.01 else { return }
                zoom = abs(next - 1) < 0.05 ? 1 : next
                let page = shown
                DispatchQueue.main.async { if pages.indices.contains(page) { scroller.scrollTo(pages[page].id, anchor: .top) } }
            })
        // The page in the middle becomes the current one; choosing a page elsewhere scrolls to it.
        .onScrollTargetVisibilityChange(idType: String.self, threshold: 0.5) { visible in
            guard let id = visible.first, let found = pages.firstIndex(where: { $0.id == id }) else { return }
            shown = found
            index = found
        }
        .onChange(of: index) { _, now in
            if now != shown, pages.indices.contains(now) { scroller.scrollTo(pages[now].id, anchor: .top) }
        }
        .task { if index > 0, pages.indices.contains(index) { scroller.scrollTo(pages[index].id, anchor: .top) } }
        .overlay(alignment: .trailing) {
            FastScrollHandle(page: shown, total: pages.count) { page in
                guard pages.indices.contains(page) else { return }
                shown = page
                index = page
                scroller.scrollTo(pages[page].id, anchor: .top)
            }
        }
        }
        }
    }
}

/// Android's fast-scroll handle: shows while the pages move, fades 1.5 s after, and dragging it jumps through the
/// pages with "page / total" beside it. A fixed dark ink with a white edge, so it shows on any paper.
struct FastScrollHandle: View {
    let page: Int
    let total: Int
    let jump: (Int) -> Void
    @State private var visible = false
    @State private var dragging = false
    @State private var hide: Task<Void, Never>?

    var body: some View {
        GeometryReader { box in
            let track = max(box.size.height - 64, 1)
            let fraction = total > 1 ? CGFloat(page) / CGFloat(total - 1) : 0
            ZStack(alignment: .topTrailing) {
                if visible && total > 1 {
                    HStack(spacing: 8) {
                        if dragging {
                            Text("\(page + 1) / \(total)").font(.callout.monospacedDigit()).padding(.horizontal, 10).padding(.vertical, 6)
                                .background(Color(red: 0.12, green: 0.17, blue: 0.16), in: Capsule()).foregroundStyle(.white)
                        }
                        Capsule().fill(Color(red: 0.12, green: 0.17, blue: 0.16)).frame(width: 8, height: 48)
                            .overlay(Capsule().stroke(.white, lineWidth: 1.5))
                            .frame(width: 48, height: 64)
                            .contentShape(Rectangle())
                            .gesture(DragGesture(minimumDistance: 0).onChanged { drag in
                                dragging = true
                                hide?.cancel()
                                let at = Float(min(max((drag.location.y + fraction * track - 32) / track, 0), 1))
                                let target = Int(FastScrollKt.fastScrollIndex(fraction: at, total: Int32(total)))
                                if target != page { jump(target) }
                            }.onEnded { _ in dragging = false; fadeLater() })
                            .accessibilityLabel("Scroll pages")
                            .accessibilityIdentifier("fast-scroll")
                    }
                    .offset(y: fraction * track)
                    .transition(.opacity)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
        }
        .frame(width: dragging ? 160 : 48)
        .onChange(of: page) { _, _ in withAnimation { visible = true }; if !dragging { fadeLater() } }
    }

    private func fadeLater() {
        hide?.cancel()
        hide = Task { @MainActor in
            try? await Task.sleep(for: .seconds(1.5))
            guard !Task.isCancelled, !dragging else { return }
            withAnimation { visible = false }
        }
    }
}
