import XCTest
@testable import EchoVision

final class ReadingTests: XCTestCase {
    func testBilingualSpeechKeepsDigitsAndPunctuationInOrder() {
        let text = "١. الإزاحة: Displacement −2.75 m. ثم السرعة"
        let runs = SpeechRun.split(text, defaultLanguage: .english)
        XCTAssertEqual(runs.map(\.language), [.arabic, .english, .arabic])
        XCTAssertEqual(runs.map(\.text), ["١. الإزاحة: ", "Displacement −2.75 m. ", "ثم السرعة"])
        XCTAssertEqual(runs.map(\.text).joined(), text)
        XCTAssertEqual(SpeechRun.split("٢٫٧٥", defaultLanguage: .arabic).first?.language, .arabic)
    }

    func testSTEMReviewReportsUncertainGlyphsAndKeepsUnits() {
        let literal = "d = −2.75 m"
        let glyphs = literal.filter { !$0.isWhitespace }.map {
            Notation.Glyph(text: String($0), confidence: $0 == "−" ? 55 : 98)
        }
        let evidence = Notation.align(literal, with: glyphs)
        XCTAssertTrue(evidence.available)
        let spoken = Notation.review(literal, evidence: evidence, confidence: 97, nameEverySymbol: true)
        XCTAssertEqual(spoken, "lowercase d. equals. Uncertain: minus. 2. decimal point. 7. 5. lowercase m")
    }

    func testRepeatSymbolsReadsSubscriptAndIonicCharge() {
        let result = Notation.review("SO₄²⁻", evidence: .embeddedText, confidence: 100, nameEverySymbol: true)
        XCTAssertEqual(result, "capital S. capital O. subscript 4. superscript 2. superscript minus")
    }
}
