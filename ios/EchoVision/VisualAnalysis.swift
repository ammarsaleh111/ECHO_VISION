import Foundation

enum VisualAnalysis {
    struct Candidate: Decodable {
        let kind: String
        let box: [Double]
        let summary: String
        let details: [String]
    }

    private struct Event: Decodable {
        let version: Int
        let type: String
        let visuals: [Candidate]?
    }

    private final class NoRedirect: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask,
                        willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
                        completionHandler: @escaping (URLRequest?) -> Void) {
            completionHandler(nil)
        }
    }

    static func endpoint(_ value: String) -> URL? {
        guard let parts = URLComponents(string: value.trimmingCharacters(in: .whitespacesAndNewlines)),
              parts.scheme == "https", let host = parts.host, !host.isEmpty, parts.user == nil,
              parts.password == nil, parts.query == nil, parts.fragment == nil else { return nil }
        return parts.url
    }

    static func analyze(image: Data, page: StudyPage, endpoint: URL, token: String) async throws -> StudyPage {
        guard image.count <= 2_000_000 else { throw Failure.invalid }
        var request = URLRequest(url: endpoint, timeoutInterval: 20)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/x-ndjson", forHTTPHeaderField: "Accept")
        request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        let arabic = Locale.current.language.languageCode?.identifier == "ar"
        request.httpBody = try JSONEncoder().encode(["language": arabic ? "ar" : "en",
                                                     "image": image.base64EncodedString()])
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForResource = 22
        let session = URLSession(configuration: config, delegate: NoRedirect(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        let (stream, response) = try await session.bytes(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw Failure.invalid }
        var line = Data()
        for try await byte in stream {
            try Task.checkCancellation()
            guard line.count < 32768 else { throw Failure.invalid }
            if byte == 10 {
                let event = try JSONDecoder().decode(Event.self, from: line)
                guard event.version == 1, event.type != "error" else { throw Failure.invalid }
                if event.type == "complete", let candidates = event.visuals {
                    return attach(candidates, to: page)
                }
                line.removeAll(keepingCapacity: true)
            } else {
                line.append(byte)
            }
        }
        throw Failure.invalid
    }

    private static func attach(_ candidates: [Candidate], to page: StudyPage) -> StudyPage {
        var blocks = page.blocks.filter { !$0.kind.visual }
        var id = (blocks.map(\.id).max() ?? 0) + 1
        for candidate in candidates.prefix(8) {
            guard let kind = PageBlock.Kind(rawValue: candidate.kind), kind.visual,
                  candidate.box.count == 4, candidate.box.allSatisfy({ (0...1).contains($0) }),
                  candidate.box[2] - candidate.box[0] >= 0.02,
                  candidate.box[3] - candidate.box[1] >= 0.02,
                  (5...350).contains(candidate.summary.count) else { continue }
            let area = CGRect(x: candidate.box[0], y: candidate.box[1],
                              width: candidate.box[2] - candidate.box[0],
                              height: candidate.box[3] - candidate.box[1])
            let nearby = area.insetBy(dx: -0.035, dy: -0.035)
            let evidence = wordsWithNumbers(blocks.filter { $0.readable && nearby.intersects($0.bounds) }
                .map(\.literal).joined(separator: " "))
            guard wordsWithNumbers(candidate.summary).isSubset(of: evidence) else { continue }
            let details = candidate.details.prefix(8).filter {
                (5...240).contains($0.count) && wordsWithNumbers($0).isSubset(of: evidence)
            }
            let nearestCaption = blocks.filter { $0.kind == .caption && $0.readable
                && $0.bounds.maxX >= area.minX && $0.bounds.minX <= area.maxX
                && abs($0.bounds.minY - area.maxY) < 0.09
            }.min { abs($0.bounds.minY - area.maxY) < abs($1.bounds.minY - area.maxY) }
            let literal = ([candidate.summary] + details).joined(separator: "\n")
            let index = blocks.firstIndex { block in
                if let caption = nearestCaption { return block.id == caption.id }
                return block.bounds.midY > area.midY
            } ?? blocks.count
            blocks.insert(PageBlock(id: id, kind: kind, literal: literal, bounds: area,
                                    confidence: 60), at: index)
            id += 1
        }
        return StudyPage(blocks: blocks)
    }

    private static func wordsWithNumbers(_ text: String) -> Set<String> {
        guard let regex = try? NSRegularExpression(pattern: #"\p{Nd}+(?:[.٫]\p{Nd}+)?"#) else { return [] }
        return Set(regex.matches(in: text, range: NSRange(text.startIndex..., in: text)).compactMap {
            guard let range = Range($0.range, in: text) else { return nil }
            return text[range].map { $0.wholeNumberValue.map(String.init) ?? "." }.joined()
        })
    }

    enum Failure: Error { case invalid }
}
