import SwiftUI
import Shared

/// The notebook's pages one under another; the one in the middle is the current page.
struct ScrollPages: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @Binding var index: Int
    let aspect: CGFloat
    @State private var shown = 0

    var body: some View {
        let pages = library.core.notebook(id: noteId)?.pages ?? []
        // Every page gets a fixed size from the width: a lazy stack that has to ask each canvas for one never settles.
        GeometryReader { space in
        let width = max(space.size.width - 16, 1)
        ScrollViewReader { scroller in
        ScrollView {
            LazyVStack(spacing: 8) {
                ForEach(pages, id: \.id) { page in
                    // A canvas has no size of its own inside a scroll view: the clear sheet gives it one.
                    Color.clear.frame(width: width, height: width / aspect).overlay {
                        PenPage(library: library, noteId: noteId, pageId: page.id, dark: IosPaperKt.paperIsDark(paperColor: page.paperColor), pencilOnly: true)
                            .id(page.id + page.paperColor + layerKey(page))
                            .background(PageObjectsLayer(page: page).id(library.revision))
                            .background(PaperBackground(template: page.template_, paperColor: page.paperColor))
                    }
                }
            }
            .scrollTargetLayout()
            .frame(maxWidth: .infinity)
        }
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
        }
        }
    }
}
