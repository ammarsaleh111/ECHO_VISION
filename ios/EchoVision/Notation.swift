import Foundation

enum Notation {
    struct Glyph {
        let text: String
        let confidence: Float
    }

    struct Evidence: Sendable {
        let confidence: [Float]
        let embedded: Bool

        static let unavailable = Evidence(confidence: [], embedded: false)
        static let embeddedText = Evidence(confidence: [], embedded: true)

        var available: Bool { embedded || !confidence.isEmpty }
    }

    private static let operators: [String: String] = [
        "=": "equals", "+": "plus", "−": "minus", "-": "minus", "±": "plus or minus",
        "×": "times", "*": "times", "/": "divided by", "÷": "divided by", "→": "yields",
        "⇌": "in equilibrium with", "⟶": "right arrow", "⇄": "opposing arrows",
        "(": "open parenthesis", ")": "close parenthesis", "^": "to the power of",
        "√": "square root of", "≈": "approximately equals", "≠": "does not equal",
        "<": "less than", ">": "greater than", "≤": "less than or equal to",
        "≥": "greater than or equal to", ".": "decimal point", "٫": "decimal point",
        ",": "comma", "،": "comma", "·": "centered dot", "%": "percent",
        "[": "open bracket", "]": "close bracket"
    ]
    private static let subscripts = Array("₀₁₂₃₄₅₆₇₈₉₊₋".unicodeScalars)
    private static let superscripts = Array("⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻".unicodeScalars)

    static func align(_ literal: String, with symbols: [Glyph]) -> Evidence {
        let expected = literal.unicodeScalars.filter(spokenGlyph)
        var recognized: [Unicode.Scalar] = []
        var scores: [Float] = []
        for symbol in symbols {
            let scalars = symbol.text.unicodeScalars.filter(spokenGlyph)
            recognized.append(contentsOf: scalars)
            scores.append(contentsOf: repeatElement(symbol.confidence, count: scalars.count))
        }
        guard !expected.isEmpty, expected.elementsEqual(recognized) else { return .unavailable }
        return Evidence(confidence: scores, embedded: false)
    }

    static func review(_ literal: String, evidence: Evidence, confidence: Float,
                       nameEverySymbol: Bool) -> String {
        let scalars = Array(literal.unicodeScalars)
        var result = ""
        var glyph = 0
        for (index, scalar) in scalars.enumerated() {
            guard spokenGlyph(scalar) else {
                if !nameEverySymbol { result.unicodeScalars.append(scalar) }
                continue
            }
            let score = glyph < evidence.confidence.count ? evidence.confidence[glyph] : confidence
            let uncertain = !evidence.embedded && (!(score >= 85) || ambiguousTimes(scalar, index, scalars))
            glyph += 1
            if uncertain || nameEverySymbol {
                if nameEverySymbol, !result.isEmpty { result += ". " }
                let name = symbolName(scalar)
                if uncertain {
                    let marked = String(format: local("Uncertain: %@"), name)
                    if nameEverySymbol { result += marked }
                    else {
                        if let last = result.last, !last.isWhitespace { result += " " }
                        result += "[" + marked + "] "
                    }
                } else { result += name }
            } else { result.unicodeScalars.append(scalar) }
        }
        return result.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func ambiguousTimes(_ scalar: Unicode.Scalar, _ index: Int,
                                       _ scalars: [Unicode.Scalar]) -> Bool {
        guard scalar == "x" || scalar == "X", index > 0, index + 1 < scalars.count,
              scalars[index - 1].properties.isWhitespace, scalars[index + 1].properties.isWhitespace,
              let left = scalars[..<index].last(where: { !$0.properties.isWhitespace }),
              let right = scalars[(index + 1)...].first(where: { !$0.properties.isWhitespace }) else {
            return false
        }
        let operands = CharacterSet.alphanumerics
        return (operands.contains(left) || left == ")") && (operands.contains(right) || right == "(")
    }

    private static func spokenGlyph(_ scalar: Unicode.Scalar) -> Bool {
        !scalar.properties.isWhitespace && scalar.properties.generalCategory != .format
    }

    private static func symbolName(_ scalar: Unicode.Scalar) -> String {
        let symbol = String(scalar)
        if let name = operators[symbol] { return local(name) }
        let subscriptIndex = subscripts.firstIndex(of: scalar)
        if let index = subscriptIndex ?? superscripts.firstIndex(of: scalar) {
            let value = index < 10 ? String(index) : local(index == 10 ? "plus" : "minus")
            return String(format: local(subscriptIndex != nil ? "subscript %@" : "superscript %@"), value)
        }
        switch scalar.value {
        case 65...90: return String(format: local("capital %@"), symbol)
        case 97...122: return String(format: local("lowercase %@"), symbol)
        default: return symbol
        }
    }

    private static func local(_ key: String) -> String { NSLocalizedString(key, comment: "") }
}
