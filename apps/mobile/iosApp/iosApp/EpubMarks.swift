import SwiftUI
import WebKit
import Shared

/// Selected text in an EPUB, with the words around it so the same place is found again.
struct EpubSelection {
    let quote: String
    let before: String
    let after: String
}

/// The web view of a book, with Folio's marks in the menu of a text selection.
final class MarkingWebView: WKWebView {
    var onMark: (String) -> Void = { _ in }

    override func buildMenu(with builder: UIMenuBuilder) {
        super.buildMenu(with: builder)
        let actions = [("Highlight", "highlight"), ("Underline", "underline"), ("Note", "note")].map { title, kind in
            UIAction(title: String(localized: String.LocalizationValue(title))) { [weak self] _ in self?.onMark(kind) }
        }
        builder.insertSibling(UIMenu(title: "", options: .displayInline, children: actions), beforeMenu: .standardEdit)
    }
}

/// Scripts Folio runs in a chapter. The book's own scripts stay off.
enum EpubScripts {
    static let selection = """
    (function () {
      var s = window.getSelection();
      if (!s || s.isCollapsed || !s.rangeCount) return null;
      var r = s.getRangeAt(0), head = document.createRange(), tail = document.createRange();
      head.selectNodeContents(document.body); head.setEnd(r.startContainer, r.startOffset);
      tail.selectNodeContents(document.body); tail.setStart(r.endContainer, r.endOffset);
      var quote = r.toString();
      s.removeAllRanges();
      return JSON.stringify([quote, head.toString().slice(-40), tail.toString().slice(0, 40)]);
    })();
    """

    /// Wraps each mark's words in a span. Spaces are compared loosely: another reader may have saved them differently.
    /// `reveal` scrolls to one mark's words.
    static func paint(_ marks: [[String: Any]], reveal: String?) -> String {
        let data = (try? JSONSerialization.data(withJSONObject: ["marks": marks, "reveal": reveal ?? ""])) ?? Data("{}".utf8)
        return """
        (function (input) {
          document.querySelectorAll('span[data-folio]').forEach(function (span) {
            var parent = span.parentNode;
            while (span.firstChild) parent.insertBefore(span.firstChild, span);
            parent.removeChild(span); parent.normalize();
          });
          (input.marks || []).forEach(function (mark) {
            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT), text = '', map = [], node;
            while ((node = walker.nextNode())) {
              for (var i = 0; i < node.length; i++) {
                if (/\\s/.test(node.data[i])) continue;
                text += node.data[i].toLowerCase(); map.push([node, i]);
              }
            }
            var squash = function (t) { return (t || '').replace(/\\s+/g, '').toLowerCase(); };
            var quote = squash(mark.quote), before = squash(mark.before);
            if (!quote) return;
            var at = text.indexOf(before + quote);
            at = at >= 0 ? at + before.length : text.indexOf(quote);
            if (at < 0) return;
            var parts = [];
            for (var j = at; j < at + quote.length; j++) {
              var last = parts[parts.length - 1], spot = map[j];
              if (last && last.node === spot[0]) last.end = spot[1] + 1;
              else parts.push({ node: spot[0], start: spot[1], end: spot[1] + 1 });
            }
            var first = null;
            parts.reverse().forEach(function (part) {
              var range = document.createRange();
              range.setStart(part.node, part.start); range.setEnd(part.node, part.end);
              var span = document.createElement('span');
              span.setAttribute('data-folio', mark.id);
              if (mark.underline) span.style.cssText = 'text-decoration: underline 2px ' + mark.color;
              else span.style.cssText = 'background: ' + mark.color + '66';
              range.surroundContents(span);
              first = span;
            });
            if (first && input.reveal === mark.id) first.scrollIntoView({ block: 'center' });
          });
        })(\(String(decoding: data, as: UTF8.self)));
        """
    }
}

/// A saved mark's words and place, from the locator Android also writes.
struct EpubAnchor {
    let href: String
    let progression: Double
    let before: String

    init?(_ json: String) {
        guard let object = (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any],
              let href = object["href"] as? String else { return nil }
        self.href = href.hasPrefix("/") ? String(href.dropFirst()) : href
        progression = (object["locations"] as? [String: Any])?["progression"] as? Double ?? 0
        before = (object["text"] as? [String: Any])?["before"] as? String ?? ""
    }

    static func json(href: String, progression: Double, total: Double, selection: EpubSelection?) -> String {
        var object: [String: Any] = ["href": href, "type": "application/xhtml+xml",
                                     "locations": ["progression": progression, "totalProgression": total]]
        if let selection { object["text"] = ["before": selection.before, "highlight": selection.quote, "after": selection.after] }
        let data = (try? JSONSerialization.data(withJSONObject: object)) ?? Data("{}".utf8)
        return String(decoding: data, as: UTF8.self)
    }
}

struct EpubHit: Identifiable {
    let id: Int
    let chapter: Int
    let progression: Double
    let before: String
    let quote: String
    let after: String
}

/// Contents, marks and search of a book.
struct EpubPanel: View {
    @ObservedObject var model: EpubModel
    let done: () -> Void
    @State private var tab = 0
    @State private var query = ""
    @State private var editing: ReaderAnnotation?
    @State private var note = ""

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("Section", selection: $tab) {
                    Text("Chapters").tag(0)
                    Text("Marks").tag(1)
                    Text("Search").tag(2)
                }
                .pickerStyle(.segmented).padding()
                switch tab {
                case 0: chapters
                case 1: marks
                default: search
                }
            }
            .navigationTitle("Contents")
            .navigationBarTitleDisplayMode(.inline)
            .alert("Note", isPresented: Binding(get: { editing != nil }, set: { if !$0 { editing = nil } })) {
                TextField("Note", text: $note)
                Button("Save") { if let editing { model.setNote(editing, note) } }
                Button("Cancel", role: .cancel) {}
            }
        }
    }

    private var chapters: some View {
        List(Array(model.chapters.enumerated()), id: \.offset) { index, chapter in
            Button(chapter.title) { model.show(index, at: 0); done() }.fontWeight(index == model.index ? .semibold : .regular)
        }
    }

    private var marks: some View {
        List {
            ForEach(model.marks, id: \.id) { mark in
                Button { model.open(mark); done() } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(mark.quote.isEmpty ? mark.note : mark.quote).lineLimit(3)
                        if !mark.quote.isEmpty && !mark.note.isEmpty { Text(mark.note).font(.footnote).foregroundStyle(.secondary) }
                        Text(LocalizedStringKey(mark.kind.name.capitalized)).font(.caption).foregroundStyle(.secondary)
                    }
                }
                .swipeActions {
                    Button("Delete", role: .destructive) { model.remove(mark) }
                    Button("Note") { note = mark.note; editing = mark }
                }
            }
        }
        .overlay { if model.marks.isEmpty { ContentUnavailableView("No marks yet", systemImage: "highlighter", description: Text("Select text to highlight it, or bookmark your place.")) } }
    }

    private var search: some View {
        VStack(spacing: 0) {
            TextField("Search in this book", text: $query)
                .textFieldStyle(.roundedBorder).padding(.horizontal)
                .onSubmit { model.search(query) }
            List(model.hits) { hit in
                Button { model.open(hit); done() } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        (Text(hit.before) + Text(hit.quote).bold() + Text(hit.after)).lineLimit(3)
                        Text(model.chapters[hit.chapter].title).font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
    }
}
