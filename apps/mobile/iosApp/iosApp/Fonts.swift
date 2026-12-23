import CoreText
import SwiftUI
import Shared

/// The faces a text can be written in: three system ones and the handwritten fonts Folio ships on both platforms.
enum TextFace {
    static let system = ["Sans", "Serif", "Mono"]
    static let hand = ["Excalifont", "Caveat", "PatrickHand", "Kalam", "ArchitectsDaughter", "IndieFlower",
                       "ShadowsIntoLight", "GochiHand", "Handlee", "DancingScript", "GreatVibes", "Sacramento", "Courgette",
                       "Pacifico", "Delius", "Neucha", "NothingYouCouldDo", "CoveredByYourGrace"]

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

    /// A face's name as it is shown: "PatrickHand" is Patrick Hand.
    static func label(_ name: String) -> String {
        system.contains(name) ? name : FontFiles.shared.familyName(file: name.hasPrefix("own-") ? String(name.dropFirst(4)) : name)
    }

    /// The person's font called [label], if they have it.
    static func owned(_ label: String) -> String? { own.first { $0 == "own-" + label } }

    /// A face to show its own name in.
    static func sample(_ name: String, size: CGFloat) -> Font {
        let file = source(name)
        if !file.isEmpty, let face = font(file: file, size: size) { return Font(face) }
        return .system(size: size, design: name == "Serif" ? .serif : name == "Mono" ? .monospaced : .default)
    }

    enum Picked { case added(String), refused(LocalizedStringKey) }
    private static let limit = 20 * 1024 * 1024

    /// Keeps the font in a file the person picked: TrueType, OpenType, or the ZIP font sites hand out, whose families
    /// each give their regular style. The first one is the one to use.
    static func add(_ url: URL) -> Picked {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize else { return .refused("Folio couldn't read that file. Try again.") }
        if url.pathExtension.lowercased() == "zip" {
            let folder = NSTemporaryDirectory() + "fonts-" + UUID().uuidString
            defer { try? FileManager.default.removeItem(atPath: folder) }
            let kept = IosFontsKt.unpackFonts(path: url.path, folder: folder).compactMap { keep(URL(fileURLWithPath: $0.path), as: $0.name) }
            return kept.first.map { .added($0) } ?? .refused("There is no TTF or OTF font inside that ZIP.")
        }
        if size > limit { return .refused("The font is larger than 20 MB.") }
        guard ["ttf", "otf"].contains(url.pathExtension.lowercased()), let name = keep(url, as: FontFiles.shared.familyName(file: url.lastPathComponent))
        else { return .refused("That file isn't a TrueType or OpenType font.") }
        return .added(name)
    }

    /// Copies a font file into the person's fonts. A font file is untrusted: at most 20 MB, TrueType or OpenType (no web
    /// font or collection) and readable as a font; its name never becomes a path as it came.
    static func keep(_ url: URL, as label: String) -> String? {
        guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= limit,
              let file = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? file.close() }
        guard let start = try? file.read(upToCount: 4), [Data([0, 1, 0, 0]), Data("OTTO".utf8), Data("true".utf8)].contains(start),
              let faces = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor], !faces.isEmpty else { return nil }
        let name = String(label.filter { $0.isLetter || $0.isNumber || " -_".contains($0) }.prefix(48)).trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return nil }
        try? FileManager.default.createDirectory(atPath: added, withIntermediateDirectories: true)
        // Another font of the same name stays: this one gets a number.
        for copy in 1...50 {
            let kept = "own-" + name + (copy == 1 ? "" : " \(copy)")
            let target = "\(added)/\(kept).ttf"
            if FileManager.default.contentsEqual(atPath: url.path, andPath: target) { return kept }
            // Nor may it take the name of a removed font that notes still carry a copy of.
            let used = "\((added as NSString).deletingLastPathComponent)/hand-fonts/\(kept).ttf"
            if FileManager.default.fileExists(atPath: target)
                || FileManager.default.fileExists(atPath: used) && !FileManager.default.contentsEqual(atPath: url.path, andPath: used) { continue }
            return (try? FileManager.default.copyItem(at: url, to: URL(fileURLWithPath: target))) == nil ? nil : kept
        }
        return nil
    }

    static func remove(_ name: String) {
        guard own.contains(name) else { return }
        faces[source(name)] = nil
        try? FileManager.default.removeItem(atPath: source(name))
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

/// The outlines of typed letters, for Beautify when it keeps them as ink.
enum LetterOutlines {
    /// One entry per letter as it is read (a consonant with its vowel sign is one), each its closed outlines in page
    /// fractions. [size] is a text block's size, in units of a 600-wide page.
    static func of(_ text: String, font name: String, size: CGFloat, x: CGFloat, y: CGFloat, aspect: CGFloat) -> [[[CGPoint]]] {
        let width: CGFloat = 1200, height = width / aspect
        let points = size * width / 600
        let file = TextFace.source(name)
        var font = CTFontCreateWithName((name == "Serif" ? "Times New Roman" : name == "Mono" ? "Courier" : "Helvetica") as CFString, points, nil)
        if !file.isEmpty, let faces = CTFontManagerCreateFontDescriptorsFromURL(URL(fileURLWithPath: file) as CFURL) as? [CTFontDescriptor], let face = faces.first {
            font = CTFontCreateWithFontDescriptor(face, points, nil)
        }
        var letters: [[[CGPoint]]] = []
        for (row, line) in text.components(separatedBy: "\n").enumerated() {
            let typed = CTLineCreateWithAttributedString(NSAttributedString(string: line, attributes: [.init(kCTFontAttributeName as String): font]))
            let baseline = y * height + points * (0.8 + CGFloat(row) * 1.25)
            let whole = line as NSString
            var clusters: [Int: [[CGPoint]]] = [:]
            for run in CTLineGetGlyphRuns(typed) as? [CTRun] ?? [] {
                let count = CTRunGetGlyphCount(run)
                var glyphs = [CGGlyph](repeating: 0, count: count), places = [CGPoint](repeating: .zero, count: count)
                var indices = [CFIndex](repeating: 0, count: count)
                CTRunGetGlyphs(run, CFRange(), &glyphs)
                CTRunGetPositions(run, CFRange(), &places)
                CTRunGetStringIndices(run, CFRange(), &indices)
                // A script the face lacks is drawn with another one.
                let used = (CTRunGetAttributes(run) as NSDictionary)[kCTFontAttributeName as String] as! CTFont
                for i in 0..<count {
                    guard let path = CTFontCreatePathForGlyph(used, glyphs[i], nil) else { continue }
                    let start = whole.rangeOfComposedCharacterSequence(at: indices[i]).location
                    let origin = CGPoint(x: x * width + places[i].x, y: baseline - places[i].y)
                    clusters[start, default: []] += flatten(path).map { $0.map { CGPoint(x: (origin.x + $0.x) / width, y: (origin.y - $0.y) / height) } }
                }
            }
            letters += clusters.keys.sorted().compactMap { clusters[$0] }
        }
        return letters
    }

    private static func flatten(_ path: CGPath) -> [[CGPoint]] {
        var contours: [[CGPoint]] = [], current: [CGPoint] = []
        func curve(_ points: Int, _ at: (CGFloat) -> CGPoint) { for i in 1...points { current.append(at(CGFloat(i) / CGFloat(points))) } }
        path.applyWithBlock { element in
            let p = element.pointee.points
            let last = current.last ?? .zero
            switch element.pointee.type {
            case .moveToPoint: if current.count >= 3 { contours.append(current) }; current = [p[0]]
            case .addLineToPoint: current.append(p[0])
            case .addQuadCurveToPoint:
                let c = p[0], end = p[1]
                curve(8) { t in let u = 1 - t; return CGPoint(x: u * u * last.x + 2 * u * t * c.x + t * t * end.x, y: u * u * last.y + 2 * u * t * c.y + t * t * end.y) }
            case .addCurveToPoint:
                let a = p[0], b = p[1], end = p[2]
                curve(10) { t in let u = 1 - t
                    return CGPoint(x: u * u * u * last.x + 3 * u * u * t * a.x + 3 * u * t * t * b.x + t * t * t * end.x,
                                   y: u * u * u * last.y + 3 * u * u * t * a.y + 3 * u * t * t * b.y + t * t * t * end.y)
                }
            case .closeSubpath: if current.count >= 3 { contours.append(current) }; current = []
            @unknown default: break
            }
        }
        if current.count >= 3 { contours.append(current) }
        return contours
    }
}
