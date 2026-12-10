import PDFKit
import UIKit
import XCTest
@testable import EchoVision

final class PDFImportTests: XCTestCase {
    private let bounds = CGRect(x: 0, y: 0, width: 600, height: 800)

    func testReadsDigitalAndScannedPagesAndPreservesBlankPage() throws {
        try withPDF { url in
            let scan = UIGraphicsImageRenderer(size: bounds.size).image { context in
                UIColor.white.setFill()
                context.fill(bounds)
                draw("Photographed worksheet", x: 40, y: 120)
                draw("The container holds water.", x: 40, y: 180)
            }
            try UIGraphicsPDFRenderer(bounds: bounds).writePDF(to: url) { context in
                context.beginPage()
                draw("Digital worksheet", x: 40, y: 70)
                draw("Units of distance", x: 40, y: 190)
                context.beginPage()
                context.beginPage()
                scan.draw(in: bounds)
            }

            let imported = try PDFImport.read(url, limit: 3, arabic: false)
            XCTAssertEqual(imported.pages.count, 3)
            XCTAssertEqual(imported.omitted, 0)
            let digital = imported.pages[0].blocks
            XCTAssertEqual(digital.first?.literal, "Digital worksheet")
            XCTAssertTrue(digital.contains { $0.literal.contains("Units of distance") && $0.symbols.embedded })
            XCTAssertTrue(imported.pages[1].blocks.isEmpty)
            let scanned = try XCTUnwrap(imported.pages[2].blocks.first {
                $0.literal.localizedCaseInsensitiveContains("photographed worksheet")
            })
            XCTAssertFalse(scanned.symbols.embedded)

            let limited = try PDFImport.read(url, limit: 1, arabic: false)
            XCTAssertEqual(limited.pages.count, 1)
            XCTAssertEqual(limited.omitted, 2)
        }
    }

    func testReadsArabicFromThePilotWorksheetTextLayer() throws {
        let fixtures = Bundle(for: Self.self)
        let worksheet = try XCTUnwrap(fixtures.url(forResource: "worksheets", withExtension: "pdf"))
        let result = try PDFImport.read(worksheet, limit: 2, arabic: true)
        let blocks = result.pages.flatMap(\.blocks)
        XCTAssertTrue(blocks.contains {
            $0.symbols.embedded && $0.literal.contains("قياس المسافة")
        }, "Imported PDF text: " + blocks.map(\.literal).joined(separator: " | "))
    }

    func testRejectsPasswordProtectedAndInvalidPDF() throws {
        let fixtures = Bundle(for: Self.self)
        let locked = try XCTUnwrap(fixtures.url(forResource: "encrypted-fixture", withExtension: "pdf"))
        XCTAssertTrue(try XCTUnwrap(PDFDocument(url: locked)).isEncrypted)
        XCTAssertThrowsError(try PDFImport.read(locked, limit: 4, arabic: false))
        try withPDF { url in
            try Data("Invalid PDF fixture".utf8).write(to: url)
            XCTAssertThrowsError(try PDFImport.read(url, limit: 4, arabic: false))
        }
    }

    private func draw(_ text: String, x: CGFloat, y: CGFloat) {
        (text as NSString).draw(at: CGPoint(x: x, y: y), withAttributes: [
            .font: UIFont.systemFont(ofSize: 28), .foregroundColor: UIColor.black
        ])
    }

    private func withPDF(_ test: (URL) throws -> Void) throws {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString).appendingPathExtension("pdf")
        defer { try? FileManager.default.removeItem(at: url) }
        try test(url)
    }
}
