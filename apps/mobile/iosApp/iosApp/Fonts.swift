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
