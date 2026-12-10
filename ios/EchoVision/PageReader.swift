import CoreGraphics
import Foundation
import libtesseract
import UIKit

struct PageBlock: Identifiable, Sendable {
    enum Kind: String, Sendable {
        case title, heading, text, list, table, equation, reaction, caption, figure, graph, diagram

        var notation: Bool { self == .equation || self == .reaction }
        var visual: Bool { self == .figure || self == .graph || self == .diagram }
        var section: Bool { self == .title || self == .heading }
    }

    let id: Int
    let kind: Kind
    let literal: String
    let bounds: CGRect
    let confidence: Float
    var symbols: Notation.Evidence = .unavailable
    var readable: Bool { confidence >= (kind.notation ? 85 : 60) }
}

struct PageLine {
    let literal: String
    let bounds: CGRect
    let confidence: Float
    var symbols: Notation.Evidence = .unavailable
}

struct StudyPage: Sendable {
    var blocks: [PageBlock]

    static func read(_ image: Data, arabic: Bool) throws -> Self {
        guard let models = Bundle.main.url(forResource: "tessdata", withExtension: nil),
              let api = TessBaseAPICreate() else {
            throw ReadError.unavailable
        }
        defer { TessBaseAPIDelete(api) }
        guard TessBaseAPIInit3(api, models.path, arabic ? "ara+eng" : "eng+ara") == 0 else {
            throw ReadError.unavailable
        }
        var pix = image.withUnsafeBytes {
            pixReadMem($0.bindMemory(to: UInt8.self).baseAddress, image.count)
        }
        guard let bitmap = pix else { throw ReadError.invalidImage }
        defer { pixDestroy(&pix) }
        TessBaseAPISetPageSegMode(api, PSM_AUTO)
        TessBaseAPISetImage2(api, bitmap)
        TessBaseAPISetSourceResolution(api, 300)
        guard TessBaseAPIRecognize(api, nil) == 0 else { throw ReadError.unavailable }
        guard let result = TessBaseAPIGetIterator(api) else { return StudyPage(blocks: []) }
        defer { TessResultIteratorDelete(result) }
        guard let iterator = TessResultIteratorGetPageIterator(result) else {
            return StudyPage(blocks: [])
        }

        let width = CGFloat(pixGetWidth(bitmap))
        let height = CGFloat(pixGetHeight(bitmap))
        var lines: [PageLine] = []
        repeat {
            if let pointer = TessResultIteratorGetUTF8Text(result, RIL_TEXTLINE) {
                let text = String(cString: pointer).trimmingCharacters(in: .whitespacesAndNewlines)
                TessDeleteText(pointer)
                var left: Int32 = 0
                var top: Int32 = 0
                var right: Int32 = 0
                var bottom: Int32 = 0
                if !text.isEmpty && TessPageIteratorBoundingBox(
                    iterator, RIL_TEXTLINE, &left, &top, &right, &bottom
                ) != 0 {
                    let bounds = CGRect(x: CGFloat(left) / width, y: CGFloat(top) / height,
                                        width: CGFloat(right - left) / width,
                                        height: CGFloat(bottom - top) / height)
                    let confidence = TessResultIteratorConfidence(result, RIL_TEXTLINE)
                    let symbols = notationKind(text) != nil
                        ? notationEvidence(text, result: result, iterator: iterator) : .unavailable
                    lines.append(PageLine(literal: text, bounds: bounds, confidence: confidence, symbols: symbols))
                }
            }
        } while lines.count < 300 && TessResultIteratorNext(result, RIL_TEXTLINE) != 0
        return fromLines(lines)
    }

    static func fromLines(_ lines: [PageLine]) -> Self {
        guard !lines.isEmpty else { return StudyPage(blocks: []) }
        let heights = lines.map(\.bounds.height).sorted()
        let median = heights[heights.count / 2]
        let rtl = arabicDominates(lines.map(\.literal).joined(separator: " "))
        let ordered = readingOrder(lines, rtl: rtl)
        return StudyPage(blocks: ordered.enumerated().map { index, line in
            let literal = line.literal
            let bounds = line.bounds
            let kind: PageBlock.Kind
            if literal.range(of: #"^(figure|fig\.|graph|diagram|table|الشكل|الرسم|الجدول)\s"#,
                             options: [.regularExpression, .caseInsensitive]) != nil {
                kind = .caption
            } else if literal.contains("|") {
                kind = .table
            } else if let notation = notationKind(literal) {
                kind = notation
            } else if literal.range(of: #"^(?:[•●-]|\p{Nd}{1,2}[.)])\s"#,
                                    options: .regularExpression) != nil {
                kind = .list
            } else if bounds.height > median * 1.22 && literal.count < 100 {
                kind = index == 0 ? .title : .heading
            } else {
                kind = .text
            }
            return PageBlock(id: index, kind: kind, literal: literal, bounds: bounds,
                             confidence: line.confidence, symbols: line.symbols)
        })
    }

    private static func notationKind(_ text: String) -> PageBlock.Kind? {
        guard text.count <= 120 else { return nil }
        if ["→", "⇌", "⟶", "->", "⇄"].contains(where: text.contains) { return .reaction }
        return text.contains("=") && text.count <= 100 ? .equation : nil
    }

    private static func notationEvidence(_ literal: String, result: OpaquePointer, iterator: OpaquePointer)
        -> Notation.Evidence {
        var symbols: [Notation.Glyph] = []
        while symbols.count < 256 {
            guard let pointer = TessResultIteratorGetUTF8Text(result, RIL_SYMBOL) else { return .unavailable }
            let symbol = String(cString: pointer)
            TessDeleteText(pointer)
            symbols.append(Notation.Glyph(text: symbol, confidence: TessResultIteratorConfidence(result, RIL_SYMBOL)))
            if TessPageIteratorIsAtFinalElement(iterator, RIL_TEXTLINE, RIL_SYMBOL) != 0 {
                return Notation.align(literal, with: symbols)
            }
            if TessResultIteratorNext(result, RIL_SYMBOL) == 0 { break }
        }
        return .unavailable
    }

    private static func readingOrder(_ lines: [PageLine], rtl: Bool) -> [PageLine] {
        let sorted = lines.sorted {
            if $0.bounds.midY != $1.bounds.midY { return $0.bounds.midY < $1.bounds.midY }
            return rtl ? $0.bounds.midX > $1.bounds.midX : $0.bounds.midX < $1.bounds.midX
        }
        let left = sorted.filter { $0.bounds.maxX <= 0.5 }
        let right = sorted.filter { $0.bounds.minX >= 0.5 }
        guard left.count >= 3, right.count >= 3, let leftFirst = left.first,
              let leftLast = left.last, let rightFirst = right.first, let rightLast = right.last,
              leftLast.bounds.maxY >= rightFirst.bounds.minY, rightLast.bounds.maxY >= leftFirst.bounds.minY else {
            return sorted
        }
        var result: [PageLine] = []
        var first: [PageLine] = []
        var second: [PageLine] = []
        for line in sorted {
            if line.bounds.minX < 0.5 && line.bounds.maxX > 0.5 {
                result += first + second + [line]
                first.removeAll()
                second.removeAll()
            } else if (line.bounds.maxX <= 0.5) != rtl {
                first.append(line)
            } else {
                second.append(line)
            }
        }
        return result + first + second
    }

    static func arabicDominates(_ text: String) -> Bool {
        var arabic = 0
        var latin = 0
        for character in text.unicodeScalars where CharacterSet.letters.contains(character) {
            if (0x0600...0x08FF).contains(character.value) { arabic += 1 }
            if (0x0041...0x007A).contains(character.value) { latin += 1 }
        }
        return arabic > 0 && arabic >= latin
    }

    enum ReadError: Error { case unavailable, invalidImage }
}

extension UIImage {
    func echoJPEG() -> Data? {
        let length = max(size.width, size.height)
        guard length > 0 else { return nil }
        let ratio = min(1, 1800 / length)
        let target = CGSize(width: size.width * ratio, height: size.height * ratio)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: target, format: format).jpegData(
            withCompressionQuality: 0.9
        ) { _ in draw(in: CGRect(origin: .zero, size: target)) }
    }
}
