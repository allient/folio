import CoreText
import SwiftUI

/// The faces a text can be written in: three system ones and the handwritten fonts Folio ships on both platforms.
enum TextFace {
    static let system = ["Sans", "Serif", "Mono"]
    static let hand = ["Excalifont", "Caveat", "PatrickHand", "Kalam", "ArchitectsDaughter", "IndieFlower",
                       "ShadowsIntoLight", "GochiHand", "Handlee", "DancingScript"]

    static func bundled(_ name: String) -> String { Bundle.main.url(forResource: name, withExtension: "ttf")?.path ?? "" }

    private static let added = NSSearchPathForDirectoriesInDomains(.documentDirectory, .userDomainMask, true)[0] + "/media/user-fonts"

    /// Fonts the person added, by file name without extension.
    static var own: [String] {
        ((try? FileManager.default.contentsOfDirectory(atPath: added)) ?? []).filter { $0.hasSuffix(".ttf") }
            .map { ($0 as NSString).deletingPathExtension }.sorted()
    }

    /// The file a chosen face is copied from; empty for a system face.
    static func source(_ name: String) -> String {
        if hand.contains(name) { return bundled(name) }
        return own.contains(name) ? "\(added)/\(name).ttf" : ""
    }

    /// Keeps a copy of a TrueType or OpenType file the person picked. A font file is untrusted: it must be
    /// at most 20 MB and readable as a font. Returns its name, or nil when it is refused.
    static func add(_ url: URL) -> String? {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard ["ttf", "otf"].contains(url.pathExtension.lowercased()),
              let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= 20 * 1024 * 1024,
              let faces = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor], !faces.isEmpty
        else { return nil }
        let name = url.deletingPathExtension().lastPathComponent.filter { $0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" }
        let safe = "own-" + String(name.prefix(48))
        let target = URL(fileURLWithPath: "\(added)/\(safe).ttf")
        try? FileManager.default.createDirectory(atPath: added, withIntermediateDirectories: true)
        if !FileManager.default.fileExists(atPath: target.path), (try? FileManager.default.copyItem(at: url, to: target)) == nil { return nil }
        return safe
    }

    private static var faces: [String: CTFontDescriptor] = [:]

    /// The face in a font file a note names: where it says, in the library's media, or the app's own copy.
    static func font(file stored: String, size: CGFloat) -> UIFont? {
        if let face = faces[stored] { return CTFontCreateWithFontDescriptor(face, size, nil) as UIFont }
        let name = (stored as NSString).lastPathComponent
        let documents = NSSearchPathForDirectoriesInDomains(.documentDirectory, .userDomainMask, true)[0]
        let places = [stored, "\(documents)/media/\(name)", "\(documents)/media/hand-fonts/\(name)",
                      bundled((name as NSString).deletingPathExtension)]
        guard let path = places.first(where: { FileManager.default.fileExists(atPath: $0) }),
              let found = (CTFontManagerCreateFontDescriptorsFromURL(URL(fileURLWithPath: path) as CFURL) as? [CTFontDescriptor])?.first
        else { return nil }
        faces[stored] = found
        return CTFontCreateWithFontDescriptor(found, size, nil) as UIFont
    }
}
