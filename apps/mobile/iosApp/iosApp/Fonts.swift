import CoreText
import SwiftUI

/// The faces a text can be written in: three system ones and the handwritten fonts Folio ships on both platforms.
enum TextFace {
    static let system = ["Sans", "Serif", "Mono"]
    static let hand = ["Excalifont", "Caveat", "PatrickHand", "Kalam", "ArchitectsDaughter", "IndieFlower",
                       "ShadowsIntoLight", "GochiHand", "Handlee", "DancingScript"]

    static func bundled(_ name: String) -> String { Bundle.main.url(forResource: name, withExtension: "ttf")?.path ?? "" }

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
