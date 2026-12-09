import Foundation

struct SpeechRun: Equatable {
    enum Language: String, CaseIterable {
        case arabic = "ar"
        case english = "en"

        var preferredLocale: String { self == .arabic ? "ar-EG" : "en-US" }
    }

    let text: String
    let language: Language

    static func split(_ text: String, defaultLanguage: Language) -> [SpeechRun] {
        let scalars = text.unicodeScalars
        guard !scalars.isEmpty else { return [] }
        var result: [SpeechRun] = []
        var current: Language?
        var start = scalars.startIndex
        for index in scalars.indices {
            guard let language = languageOf(scalars[index]), language != current else { continue }
            if let current {
                result.append(SpeechRun(text: String(scalars[start..<index]), language: current))
                start = index
            }
            current = language
        }
        result.append(SpeechRun(text: String(scalars[start...]), language: current ?? defaultLanguage))
        return result
    }

    private static func languageOf(_ scalar: Unicode.Scalar) -> Language? {
        guard CharacterSet.letters.contains(scalar) else { return nil }
        switch scalar.value {
        case 0x0600...0x08FF, 0xFB50...0xFDFF, 0xFE70...0xFEFF: return .arabic
        case 0x0041...0x007A, 0x00C0...0x024F, 0x1E00...0x1EFF, 0xFF21...0xFF5A: return .english
        default: return nil
        }
    }
}
