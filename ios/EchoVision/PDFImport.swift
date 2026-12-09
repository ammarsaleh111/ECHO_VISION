import PDFKit
import UIKit

enum PDFImport {
    private static let maxBytes = 25 * 1024 * 1024
    private static let renderEdge: CGFloat = 1800

    struct Result: Sendable {
        let pages: [StudyPage]
        let omitted: Int
    }

    enum ReadError: Error { case unreadable }

    static func read(_ url: URL, limit: Int, arabic: Bool) throws -> Result {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }
        let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize
        guard let size, size > 0, size <= maxBytes,
              let document = PDFDocument(url: url), !document.isEncrypted else {
            throw ReadError.unreadable
        }

        let count = min(limit, document.pageCount)
        let pages = (0..<count).map { index in
            autoreleasepool {
                guard let page = document.page(at: index), let reference = page.pageRef else {
                    return StudyPage(blocks: [])
                }
                let lines = embeddedLines(page, reference: reference)
                let embedded = StudyPage.fromLines(lines)
                if lines.contains(where: { line in
                    line.literal.unicodeScalars.contains(where: CharacterSet.letters.contains)
                }) { return embedded }

                if let image = rasterize(reference),
                   let scanned = try? StudyPage.read(image, arabic: arabic), !scanned.blocks.isEmpty {
                    return scanned
                }
                return embedded
            }
        }
        return Result(pages: pages, omitted: document.pageCount - count)
    }

    private static func embeddedLines(_ page: PDFPage, reference: CGPDFPage) -> [PageLine] {
        let count = min(page.numberOfCharacters, 45_000)
        guard count > 0, let text = page.selection(for: NSRange(location: 0, length: count)) else {
            return []
        }
        let unit = CGRect(x: 0, y: 0, width: 1, height: 1)
        let transform = reference.getDrawingTransform(.cropBox, rect: unit, rotate: 0,
                                                      preserveAspectRatio: false)
        return text.selectionsByLine().prefix(300).compactMap { selection in
            guard let literal = selection.string?.replacingOccurrences(of: "\u{FFFD}", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines), !literal.isEmpty else { return nil }
            let normalized = selection.bounds(for: page).applying(transform).intersection(unit)
            guard !normalized.isNull, !normalized.isEmpty else { return nil }
            let bounds = CGRect(x: normalized.minX, y: 1 - normalized.maxY,
                                width: normalized.width, height: normalized.height)
            return PageLine(literal: literal, bounds: bounds, confidence: 100, symbols: .embeddedText)
        }
    }

    private static func rasterize(_ page: CGPDFPage) -> Data? {
        let box = page.getBoxRect(.cropBox)
        let sideways = page.rotationAngle % 180 != 0
        let width = sideways ? box.height : box.width
        let height = sideways ? box.width : box.height
        let edge = max(width, height)
        guard edge.isFinite, width > 0, height > 0 else { return nil }
        let size = CGSize(width: max(1, (width / edge * renderEdge).rounded()),
                          height: max(1, (height / edge * renderEdge).rounded()))
        let rect = CGRect(origin: .zero, size: size)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.95) { render in
            let context = render.cgContext
            context.setFillColor(UIColor.white.cgColor)
            context.fill(rect)
            context.translateBy(x: 0, y: size.height)
            context.scaleBy(x: 1, y: -1)
            context.concatenate(page.getDrawingTransform(.cropBox, rect: rect, rotate: 0,
                                                         preserveAspectRatio: true))
            context.drawPDFPage(page)
        }
    }
}
