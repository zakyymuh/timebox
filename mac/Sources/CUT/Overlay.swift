import AppKit
import CoreText
import CutCore

/// The bundled fonts (the same files as the phone app), at a weight.
enum FontBook {
    private static let files = [
        Fonts.inter: "inter_regular", Fonts.bebas: "bebas_neue", Fonts.playfair: "playfair_italic",
        Fonts.caveat: "caveat", Fonts.montserrat: "montserrat", Fonts.oswald: "oswald",
    ]
    nonisolated(unsafe) private static var descriptors: [String: CTFontDescriptor] = [:]
    private static let lock = NSLock()

    /// Fonts live in CUT.app/Contents/Resources/Fonts; a debug build reads them from the repo.
    static var folder: URL {
        if let r = Bundle.main.resourceURL?.appendingPathComponent("Fonts"),
           FileManager.default.fileExists(atPath: r.path) { return r }
        return URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("../../Resources/Fonts").standardized
    }

    static func font(_ font: Int, weight: Int, size: CGFloat) -> CTFont {
        let w = min(max(weight, 0), Fonts.weights.count - 1)
        let file = font == Fonts.poppins ? ["poppins_regular", "poppins_medium", "poppins_bold"][w] : files[font] ?? "inter_regular"
        guard let base = descriptor(file) else { return CTFontCreateUIFontForLanguage(.system, size, nil)! }
        var d = base
        if font != Fonts.bebas && font != Fonts.poppins {
            // The weight axis of the variable fonts ('wght').
            d = CTFontDescriptorCreateCopyWithAttributes(base, [
                kCTFontVariationAttribute: [0x7767_6874: Fonts.weights[w]],
            ] as CFDictionary)
        }
        return CTFontCreateWithFontDescriptor(d, size, nil)
    }

    private static func descriptor(_ file: String) -> CTFontDescriptor? {
        lock.lock()
        defer { lock.unlock() }
        if let d = descriptors[file] { return d }
        let url = folder.appendingPathComponent(file + ".ttf") as CFURL
        guard let d = (CTFontManagerCreateFontDescriptorsFromURL(url) as? [CTFontDescriptor])?.first else { return nil }
        descriptors[file] = d
        return d
    }
}

/// One picture on top of the video, placed in the 1080×1920 frame (y down).
struct OverlayItem {
    let image: CGImage
    let rect: CGRect
    /// The text box it shows, if it's one (captions aren't).
    let textId: Int64?
}

/// Draws text boxes and captions at export size. The preview shows the same images scaled down,
/// so what you see is what exports. Works like the phone app's TextRender and CaptionRender.
enum Overlay {
    static let frame = CGSize(width: ExportSpec.width, height: ExportSpec.height)
    nonisolated(unsafe) private static let cache: NSCache<NSString, CGImage> = {
        let c = NSCache<NSString, CGImage>()
        c.countLimit = 120
        return c
    }()

    static func items(at ms: Int64, texts: [TextBox], captions: [Caption], style: CaptionStyle) -> [OverlayItem] {
        var items: [OverlayItem] = []
        for box in texts where box.shows(at: ms) {
            guard let image = textImage(box) else { continue }
            items.append(OverlayItem(image: image, rect: centred(image, x: box.x * frame.width, y: box.y * frame.height), textId: box.id))
        }
        if let line = Captions.at(captions, ms), let image = captionImage(line, spoken: line.spoken(at: ms), style: style) {
            items.append(OverlayItem(image: image, rect: centred(image, x: frame.width / 2, y: style.y * frame.height), textId: nil))
        }
        return items
    }

    private static func centred(_ image: CGImage, x: CGFloat, y: CGFloat) -> CGRect {
        CGRect(x: x - CGFloat(image.width) / 2, y: y - CGFloat(image.height) / 2,
               width: CGFloat(image.width), height: CGFloat(image.height))
    }

    static func textImage(_ box: TextBox) -> CGImage? {
        guard !box.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        let key = "t|\(box.text)|\(box.size)|\(box.font)|\(box.weight)|\(box.color)|\(box.background)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        let textSize = box.size * frame.height
        let color = cgColor(box.color)
        // A highlight box is in the text colour, so the text turns dark or light against it.
        let ink = box.background == 2 ? (luminance(box.color) > 0.6 ? cgColor(0xFF2A_2C31) : cgColor(0xFFFF_FFFF)) : color
        let text = NSMutableAttributedString(string: box.text, attributes: attributes(
            FontBook.font(box.font, weight: box.weight, size: textSize), ink))
        let image = render(text, textSize: textSize, maxWidth: frame.width * 0.9,
                           pad: textSize * (box.background == 0 ? 0.25 : 0.35),
                           fill: box.background == 0 ? nil : (box.background == 2 ? color : CGColor(srgbRed: 0x1C / 255, green: 0x1D / 255, blue: 0x20 / 255, alpha: 200 / 255)),
                           shadow: box.background == 0 ? (0.12, 0.04, 140 / 255) : nil)
        if let image { cache.setObject(image, forKey: key) }
        return image
    }

    static func captionImage(_ caption: Caption, spoken: Int, style: CaptionStyle) -> CGImage? {
        guard !caption.words.isEmpty else { return nil }
        let lit = style.highlightOn ? spoken : -1
        let key = "c|\(caption.text)|\(lit)|\(style)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        let textSize = style.size * frame.height
        let font = FontBook.font(style.font, weight: style.weight, size: textSize)
        let text = NSMutableAttributedString(string: caption.text, attributes: attributes(font, cgColor(style.color)))
        if caption.words.indices.contains(lit) {
            let from = caption.words.prefix(lit).reduce(0) { $0 + ($1.text as NSString).length + 1 }
            let range = NSRange(location: from, length: (caption.words[lit].text as NSString).length)
            text.addAttribute(NSAttributedString.Key(kCTForegroundColorAttributeName as String), value: cgColor(style.highlight), range: range)
        }
        let image = render(text, textSize: textSize, maxWidth: frame.width * 0.86,
                           pad: textSize * (style.box ? 0.4 : 0.3),
                           fill: style.box ? CGColor(srgbRed: 0x1C / 255, green: 0x1D / 255, blue: 0x20 / 255, alpha: 205 / 255) : nil,
                           shadow: style.box ? nil : (0.14, 0.05, 170 / 255))
        if let image { cache.setObject(image, forKey: key) }
        return image
    }

    private static func attributes(_ font: CTFont, _ color: CGColor) -> [NSAttributedString.Key: Any] {
        var align = CTTextAlignment.center
        let paragraph = withUnsafeBytes(of: &align) { raw in
            var setting = CTParagraphStyleSetting(spec: .alignment, valueSize: MemoryLayout<CTTextAlignment>.size, value: raw.baseAddress!)
            return CTParagraphStyleCreate(&setting, 1)
        }
        return [
            NSAttributedString.Key(kCTFontAttributeName as String): font,
            NSAttributedString.Key(kCTForegroundColorAttributeName as String): color,
            NSAttributedString.Key(kCTParagraphStyleAttributeName as String): paragraph,
        ]
    }

    /// Lays the text out centred, at most `maxWidth` wide, on an optional rounded box.
    private static func render(_ text: NSAttributedString, textSize: CGFloat, maxWidth: CGFloat, pad: CGFloat,
                               fill: CGColor?, shadow: (blur: CGFloat, drop: CGFloat, alpha: CGFloat)?) -> CGImage? {
        let setter = CTFramesetterCreateWithAttributedString(text)
        let fit = CTFramesetterSuggestFrameSizeWithConstraints(
            setter, CFRange(location: 0, length: 0), nil, CGSize(width: maxWidth, height: .greatestFiniteMagnitude), nil)
        let w = min(ceil(fit.width) + 1, maxWidth), h = ceil(fit.height) + 1
        let width = Int(ceil(w + pad * 2)), height = Int(ceil(h + pad * 2))
        guard width > 0, height > 0,
              let ctx = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                  bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        if let fill {
            ctx.setFillColor(fill)
            ctx.addPath(CGPath(roundedRect: CGRect(x: 0, y: 0, width: width, height: height),
                               cornerWidth: textSize * 0.3, cornerHeight: textSize * 0.3, transform: nil))
            ctx.fillPath()
        }
        if let shadow {
            ctx.setShadow(offset: CGSize(width: 0, height: -textSize * shadow.drop), blur: textSize * shadow.blur,
                          color: CGColor(gray: 0, alpha: shadow.alpha))
        }
        let frame = CTFramesetterCreateFrame(setter, CFRange(location: 0, length: 0),
                                             CGPath(rect: CGRect(x: pad, y: pad, width: w, height: h), transform: nil), nil)
        CTFrameDraw(frame, ctx)
        return ctx.makeImage()
    }

    /// Draws `items` into a video frame of `size` whose context has y pointing up (a pixel buffer).
    static func draw(_ items: [OverlayItem], into ctx: CGContext, size: CGSize) {
        let s = size.width / frame.width
        for item in items {
            let r = item.rect
            ctx.draw(item.image, in: CGRect(x: r.minX * s, y: size.height - r.maxY * s, width: r.width * s, height: r.height * s))
        }
    }

    static func cgColor(_ argb: UInt32) -> CGColor {
        CGColor(srgbRed: CGFloat((argb >> 16) & 0xFF) / 255, green: CGFloat((argb >> 8) & 0xFF) / 255,
                blue: CGFloat(argb & 0xFF) / 255, alpha: CGFloat((argb >> 24) & 0xFF) / 255)
    }

    static func luminance(_ argb: UInt32) -> Double {
        (0.2126 * Double((argb >> 16) & 0xFF) + 0.7152 * Double((argb >> 8) & 0xFF) + 0.0722 * Double(argb & 0xFF)) / 255
    }
}
