import Foundation
import Shared

/// What stamps and stickers are found by: their names (`Stamps.xcstrings`, written by `scripts/ios-stamp-names.py` from
/// Android's) and the Unicode keywords of the emoji in the app's language and in English (`emoji-keywords`, Android's files).
struct StickerWords {
    private var tables: [[String: String]] = []

    static func name(_ key: String) -> String { NSLocalizedString(key, tableName: "Stamps", comment: "") }

    static func load() async -> StickerWords {
        let language = String((Bundle.main.preferredLocalizations.first ?? "en").prefix(2))
        return await Task.detached { StickerWords(tables: (language == "en" ? ["en"] : [language, "en"]).map(table)) }.value
    }

    private static func table(_ language: String) -> [String: String] {
        guard let file = Bundle.main.url(forResource: language, withExtension: "tsv"), let text = try? String(contentsOf: file, encoding: .utf8) else { return [:] }
        var words: [String: String] = [:]
        for line in text.split(whereSeparator: \.isNewline) {
            let parts = line.split(separator: "\t", maxSplits: 1)
            if parts.count == 2 { words[key(String(parts[0]))] = parts[1].replacingOccurrences(of: "|", with: " ") }
        }
        return words
    }

    /// Without the variation selector, so "❤" and "❤️" are the same sticker.
    private static func key(_ emoji: String) -> String {
        String(String.UnicodeScalarView(emoji.unicodeScalars.filter { $0.value != 0xFE0F && $0.value != 0xFEFF }))
    }
    private func words(_ emoji: String) -> [String] { tables.compactMap { $0[Self.key(emoji)] } }

    func emoji(_ query: String, in all: [String]) -> [String] {
        var seen = Set<String>()
        return all.filter { seen.insert($0).inserted && SearchMatchKt.matchesAll(query: query, texts: words($0)) }
    }

    func diagrams(_ query: String) -> [String] {
        AnatomyDiagrams.shared.ids.filter { SearchMatchKt.matchesAll(query: query, texts: [Self.name("diagram." + $0), $0.replacingOccurrences(of: "-", with: " ")]) }
    }

    /// Those found by name first, then those found by a tag or the keywords of their emoji.
    func stamps(_ query: String) -> [Stamps.Stamp] {
        let ranked = Stamps.shared.all.compactMap { stamp -> (Int32, Stamps.Stamp)? in
            let names = [Self.name("stamp." + stamp.id), Self.name("group." + stamp.group), stamp.id.replacingOccurrences(of: "-", with: " ")]
            let tags = StampTags.shared.tagsOf(id: stamp.id) + StampTags.shared.emojiOf(id: stamp.id).flatMap(words)
            return StampTagsKt.stampMatchRank(query: query, nameTexts: names, tagTexts: tags).map { ($0.int32Value, stamp) }
        }
        return ranked.filter { $0.0 == 0 }.map(\.1) + ranked.filter { $0.0 == 1 }.map(\.1)
    }
}
