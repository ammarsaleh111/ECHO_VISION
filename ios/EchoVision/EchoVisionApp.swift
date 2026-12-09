import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import VisionKit

@main
struct EchoVisionApp: App {
    var body: some Scene {
        WindowGroup { ReaderScreen() }
    }
}

struct ReaderScreen: View {
    enum Mode: String, CaseIterable {
        case quick = "Quick", standard = "Standard", full = "Full detail", exact = "Exact"
    }

    @Environment(\.scenePhase) private var phase
    @StateObject private var speaker = VoiceControl()
    @AppStorage("speechRate") private var rate = 0.48
    @AppStorage("readingMode") private var mode = Mode.standard.rawValue
    @AppStorage("commandLanguage") private var commandLanguage = "device"
    @State private var pages: [StudyPage] = []
    @State private var pageIndex = 0
    @State private var blockIndex: Int?
    @State private var checkingVoices = false
    @State private var scanning = false
    @State private var processing = false
    @State private var picker: PhotosPickerItem?
    @State private var choosingPDF = false
    @State private var asking = false
    @State private var confirmingClear = false
    @State private var question = ""
    @State private var passage = ""
    @State private var progress = ""
    @State private var recentImage: Data?
    @State private var visualTask: Task<Void, Never>?
    @State private var configuringServer = false
    @State private var confirmingUpload = false
    @State private var server = ""
    @State private var token = ""

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Button("Scan study pages") {
                        if VNDocumentCameraViewController.isSupported { scanning = true }
                        else { report(local("Camera scanner is unavailable. Choose a photo instead.")) }
                    }
                    .disabled(processing || pages.count >= 20)
                    PhotosPicker(selection: $picker, matching: .images) {
                        Text("Choose a page photo")
                    }
                    .disabled(processing || pages.count >= 20)
                    Button("Choose a PDF") { choosingPDF = true }
                        .disabled(processing || pages.count >= 20)
                    if !progress.isEmpty { Text(progress) }
                }
                if !pages.isEmpty {
                    Section("Read the page") {
                        Text(passage).textSelection(.enabled)
                        Picker("Reading detail", selection: $mode) {
                            ForEach(Mode.allCases, id: \.rawValue) { entry in
                                Text(local(entry.rawValue)).tag(entry.rawValue)
                            }
                        }
                        Button("Page overview") { overview() }
                        Button("Next block") { move(1) }
                        Button("Previous block") { move(-1) }
                        Button("Next section") { move(1, section: true) }
                        Button("Previous section") { move(-1, section: true) }
                        Button("Skip figures") { move(1, skipVisuals: true) }
                        Button("Repeat passage") { present(current()) }
                        Button("Repeat symbols") { repeatSymbols() }
                        Button("Stop speech") { speaker.stop() }
                    }
                    Section("Page session") {
                        Button("Previous page") { movePage(-1) }
                        Button("Next page") { movePage(1) }
                        Button("Ask or give a command") {
                            question = ""
                            asking = true
                        }
                        Button("Speak a command or question") {
                            let language = commandLanguage == "device"
                                ? (arabic ? "ar-EG" : "en-US") : commandLanguage
                            Task {
                                await speaker.listen(language: language) { value in
                                    if let value { command(value) }
                                    else { report(local("On-device voice input is unavailable or did not understand.")) }
                                }
                            }
                        }
                        Button("Clear session", role: .destructive) { confirmingClear = true }
                            .disabled(processing)
                    }
                }
                Section("Settings") {
                    Button("Check reading voices") { checkingVoices = true }
                    Picker("Speech rate", selection: $rate) {
                        Text("Slow").tag(0.40)
                        Text("Normal").tag(0.48)
                        Text("Fast").tag(0.58)
                    }
                    Picker("Command language", selection: $commandLanguage) {
                        Text("Device language").tag("device")
                        Text("Arabic (Egypt)").tag("ar-EG")
                        Text("English").tag("en-US")
                    }
                    Button("Analysis server") { configuringServer = true }
                    if recentImage != nil && pageIndex == pages.count - 1 {
                        if visualTask != nil {
                            Button("Cancel visual analysis") { cancelVisual() }
                        } else {
                            Button("Describe visuals online") {
                                if VisualAnalysis.endpoint(server) != nil { confirmingUpload = true }
                                else { configuringServer = true }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Echo Vision")
            .sheet(isPresented: $scanning) {
                DocumentScanner(limit: 20 - pages.count) { images in
                    scanning = false
                    importPages(images)
                } failed: {
                    scanning = false
                    report(local("Could not capture a page. Try again."))
                } cancelled: {
                    scanning = false
                }
                .ignoresSafeArea()
            }
            .fileImporter(isPresented: $choosingPDF, allowedContentTypes: [.pdf]) { result in
                switch result {
                case .success(let url): importPDF(url)
                case .failure: report(local("Could not read this PDF. Choose an unlocked PDF up to 25 MB with readable text."))
                }
            }
            .onChange(of: picker) { _, item in
                if let item {
                    picker = nil
                    Task {
                        if let data = try? await item.loadTransferable(type: Data.self),
                           let image = UIImage(data: data), let jpeg = image.echoJPEG() {
                            importPages([jpeg])
                        } else {
                            report(local("Could not open this photo."))
                        }
                    }
                }
            }
            .onChange(of: phase) { _, value in
                if value == .background {
                    speaker.stop()
                    cancelVisual()
                }
            }
            .alert("Check reading voices", isPresented: $checkingVoices) {
                Button("Play bilingual sample") {
                    speaker.speak("الدرس الأول. Lesson one. المسافة ٣ أمتار. The distance is 3 meters.",
                                  rate: Float(rate), defaultLanguage: readingLanguage)
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(voiceCheckMessage)
            }
            .alert("Ask or give a command", isPresented: $asking) {
                TextField("Question or command", text: $question)
                Button("Submit") { command(question) }
                Button("Cancel", role: .cancel) {}
            }
            .alert("Clear session?", isPresented: $confirmingClear) {
                Button("Clear session", role: .destructive) {
                    cancelVisual()
                    pages.removeAll()
                    pageIndex = 0
                    blockIndex = nil
                    recentImage = nil
                    passage = ""
                    report(local("Session cleared."))
                }
                Button("Cancel", role: .cancel) {}
            }
            .alert("Analysis server", isPresented: $configuringServer) {
                TextField("HTTPS analysis URL", text: $server).keyboardType(.URL)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                SecureField("Session access token", text: $token)
                Button("Done") {
                    if VisualAnalysis.endpoint(server) == nil {
                        report(local("Enter a valid HTTPS analysis URL."))
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .alert("Send cropped page?", isPresented: $confirmingUpload) {
                Button("Send") { analyzeVisuals() }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("Sends the page to your server and its model provider. Use only pages you can share.")
            }
        }
    }

    private var arabic: Bool { Locale.current.language.languageCode?.identifier == "ar" }
    private var readingLanguage: SpeechRun.Language { arabic ? .arabic : .english }

    private var voiceCheckMessage: String {
        let voices = speaker.availableLanguages()
        let arabicStatus = local(voices.contains(.arabic) ? "Available" : "Needs download")
        let englishStatus = local(voices.contains(.english) ? "Available" : "Needs download")
        return String(format: local("Arabic: %@\nEnglish: %@\n\nInstall missing voices in Settings under Accessibility → Spoken Content → Voices. Try the sample with VoiceOver enabled if you use it."),
                      arabicStatus, englishStatus)
    }

    private func local(_ key: String) -> String { NSLocalizedString(key, comment: "") }

    private func importPages(_ images: [Data]) {
        guard !processing, !images.isEmpty else { return }
        processing = true
        cancelVisual()
        report(local("Reading the captured pages."))
        let language = arabic
        let limit = 20 - pages.count
        Task {
            var imported = 0
            for image in images.prefix(limit) {
                let result = await Task.detached { try? StudyPage.read(image, arabic: language) }.value
                if let result {
                    pages.append(result)
                    pageIndex = pages.count - 1
                    recentImage = image
                    overview()
                    imported += 1
                }
            }
            processing = false
            if imported == 0 { report(local("Could not read the page. Try another photo.")) }
            else { progress = "" }
        }
    }

    private func importPDF(_ url: URL) {
        let limit = 20 - pages.count
        guard !processing, limit > 0 else { return }
        processing = true
        cancelVisual()
        report(local("Opening the PDF and reading its pages offline."))
        let arabic = self.arabic
        Task {
            let result = await Task.detached { try? PDFImport.read(url, limit: limit, arabic: arabic) }.value
            processing = false
            guard let result, result.pages.contains(where: { !$0.blocks.isEmpty }) else {
                report(local("Could not read this PDF. Choose an unlocked PDF up to 25 MB with readable text."))
                return
            }
            pageIndex = pages.count
            pages.append(contentsOf: result.pages)
            recentImage = nil
            blockIndex = nil
            progress = ""
            let overview = current()
            if result.omitted > 0 {
                present(local("Only the pages that fit in this session were added.") + " " + overview)
            } else { present(overview) }
        }
    }

    private func overview() {
        blockIndex = nil
        present(current())
    }

    private func current() -> String {
        guard pages.indices.contains(pageIndex) else { return local("No captured pages.") }
        let page = pages[pageIndex]
        guard let index = blockIndex, page.blocks.indices.contains(index) else {
            guard page.blocks.contains(where: \.readable) else {
                return String(format: local("Page %d of %d. There is no readable text on this page."),
                              pageIndex + 1, pages.count)
            }
            let headings = page.blocks.filter { $0.kind.section }.count
            let visuals = page.blocks.filter { $0.kind.visual || $0.kind == .table }.count
            let uncertain = page.blocks.filter { !$0.readable }.count
            let overview = String(format: local("Page %d of %d. %d headings, %d visuals or tables, %d uncertain blocks."),
                                  pageIndex + 1, pages.count, headings, visuals, uncertain)
            if mode == Mode.exact.rawValue {
                return overview + " " + local("Exact mode reads recognized text. Verify important wording.")
            }
            if let title = page.blocks.first(where: { $0.kind.section && $0.readable }) {
                return overview + " " + local("First heading.") + " " + title.literal
            }
            return overview
        }
        let block = page.blocks[index]
        let kind = local(block.kind.rawValue.capitalized)
        if mode == Mode.exact.rawValue, block.kind.notation, block.confidence >= 60 {
            return kind + ". " + local("The page says.") + " " + reviewNotation(block)
        }
        if !block.readable { return kind + ". " + local("This block is uncertain or unreadable.") }
        if block.kind.visual && mode == Mode.exact.rawValue {
            return kind + ". " + local("Visual description is available in Standard or Full detail.")
        }
        var literal = block.literal
        if mode != Mode.exact.rawValue {
            if block.kind.notation { literal = spokenNotation(literal) }
            if block.kind == .table {
                literal = block.literal.split(separator: "|").map {
                    $0.trimmingCharacters(in: .whitespaces)
                }.filter { !$0.isEmpty }.enumerated().map {
                    String(format: local("Cell %d. %@"), $0.offset + 1, $0.element)
                }.joined(separator: " ")
            }
            if block.kind.visual && mode != Mode.full.rawValue {
                literal = String(literal.split(separator: "\n", maxSplits: 1).first ?? "")
            }
            if mode == Mode.quick.rawValue && literal.count > 150 { literal = String(literal.prefix(150)) + "…" }
        }
        return kind + ". " + local(block.kind.visual ? "Assistant description." : "The page says.") + " " + literal
    }

    private func spokenNotation(_ input: String) -> String {
        let names = ["=": "equals", "+": "plus", "−": "minus", "-": "minus", "×": "times",
                     "/": "divided by", "÷": "divided by", "→": "yields", "⇌": "in equilibrium with",
                     "(": "open parenthesis", ")": "close parenthesis", "^": "to the power of"]
        return input.replacingOccurrences(of: "->", with: "→").map { character in
            let key = String(character)
            if let word = names[key] { return " " + local(word) + " " }
            if let index = Array("₀₁₂₃₄₅₆₇₈₉").firstIndex(of: character) {
                return " " + local("subscript") + " \(index) "
            }
            return key
        }.joined()
    }

    private func move(_ step: Int, section: Bool = false, skipVisuals: Bool = false) {
        guard pages.indices.contains(pageIndex) else { return }
        let blocks = pages[pageIndex].blocks
        var next = (blockIndex ?? -1) + step
        while blocks.indices.contains(next) {
            let kind = blocks[next].kind
            if (!section || kind.section) && (!skipVisuals || (!kind.visual && kind != .caption)) {
                blockIndex = next
                present(current())
                return
            }
            next += step
        }
        if step < 0 && blockIndex != nil { overview() }
        else { present(local("No more matching blocks.")) }
    }

    private func movePage(_ step: Int) {
        guard pages.indices.contains(pageIndex + step) else {
            present(local("No more pages in this direction."))
            return
        }
        pageIndex += step
        overview()
    }

    private func command(_ raw: String) {
        let value = search(raw)
        switch value {
        case "next", "next block", "التالي": move(1)
        case "previous", "back", "السابق": move(-1)
        case "next section", "القسم التالي": move(1, section: true)
        case "previous section", "القسم السابق": move(-1, section: true)
        case "next page", "الصفحة التالية": movePage(1)
        case "previous page", "الصفحة السابقة": movePage(-1)
        case "skip figures", "تخطي الاشكال": move(1, skipVisuals: true)
        case "overview", "ملخص": overview()
        case "repeat", "كرر": present(current())
        case "repeat symbols", "read symbols", "كرر الرموز", "اقرا الرموز": repeatSymbols()
        case "exact", "حرفيا": mode = Mode.exact.rawValue; present(current())
        case "go deeper", "التفاصيل": mode = Mode.full.rawValue; present(current())
        default:
            if value.hasPrefix("go to ") || value.hasPrefix("اذهب الي ") {
                let needle = value.hasPrefix("go to ") ? String(value.dropFirst(6))
                    : String(value.dropFirst(9))
                let indices = pages[pageIndex].blocks.indices.filter { index in
                    let block = pages[pageIndex].blocks[index]
                    return block.kind.section && block.readable && search(block.literal).contains(needle)
                }
                if indices.count == 1 { blockIndex = indices[0]; present(current()) }
                else { present(local("I could not find one matching heading.")) }
            } else { answer(value) }
        }
    }

    private func search(_ text: String) -> String {
        text.lowercased().folding(options: .diacriticInsensitive, locale: Locale(identifier: "ar"))
            .replacingOccurrences(of: "[أإآٱ]", with: "ا", options: .regularExpression)
            .replacingOccurrences(of: "ى", with: "ي")
            .replacingOccurrences(of: "[^\\p{L}\\p{Nd}]+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
    }

    private func answer(_ value: String) {
        let stop: Set<String> = ["the", "what", "is", "page", "pages", "say", "all", "about",
                                 "does", "how", "في", "عن", "هذه", "ما", "هي", "الصفحة", "الصفحات"]
        let tokens = Set(value.split(separator: " ").filter { $0.count > 1 }.map(String.init))
            .subtracting(stop)
        let all = value.contains("all pages") || value.contains("كل الصفحات")
        let kind: PageBlock.Kind? = value.contains("equation") || value.contains("formula")
            || value.contains("معادلة") ? .equation : nil
        var best = 0
        var matches: [(Int, PageBlock)] = []
        for (index, page) in pages.enumerated() where all || index == pageIndex {
            for block in page.blocks where block.readable && (kind == nil || kind == block.kind) {
                let words = Set(search(block.literal).split(separator: " ").map(String.init))
                let score = tokens.intersection(words).count + (kind == nil ? 0 : 1)
                if score > best {
                    matches = [(index, block)]
                    best = score
                } else if score == best && score > 0 { matches.append((index, block)) }
            }
        }
        guard matches.count == 1, let match = matches.first else {
            present(local("I could not find a clear answer in the captured text."))
            return
        }
        let block = match.1
        let literal = block.kind.notation ? reviewNotation(block) : block.literal
        present(String(format: local("Page %d."), match.0 + 1) + " "
                + local(block.kind.visual ? "Assistant description." : "The page says.") + " " + literal)
    }

    private func repeatSymbols() {
        guard pages.indices.contains(pageIndex), let blockIndex,
              pages[pageIndex].blocks.indices.contains(blockIndex) else {
            present(local("Choose an equation or reaction first."))
            return
        }
        let block = pages[pageIndex].blocks[blockIndex]
        if !block.kind.notation { present(local("Choose an equation or reaction first.")) }
        else if block.confidence < 60 { present(local("This block is uncertain or unreadable.")) }
        else { present(reviewNotation(block, nameEverySymbol: true)) }
    }

    private func reviewNotation(_ block: PageBlock, nameEverySymbol: Bool = false) -> String {
        let reviewed = Notation.review(block.literal, evidence: block.symbols, confidence: block.confidence,
                                       nameEverySymbol: nameEverySymbol)
        return block.symbols.available ? reviewed : local("Symbol confidence is unavailable.") + " " + reviewed
    }

    private func present(_ text: String) {
        passage = text
        speaker.speak(text, rate: Float(rate), defaultLanguage: readingLanguage)
    }

    private func report(_ text: String) {
        progress = text
        speaker.speak(text, rate: Float(rate), defaultLanguage: readingLanguage)
    }

    private func analyzeVisuals() {
        guard let image = recentImage, let endpoint = VisualAnalysis.endpoint(server),
              pages.indices.contains(pageIndex), pageIndex == pages.count - 1 else { return }
        let index = pageIndex
        let captured = pages[index]
        report(local("Checking visuals. You can keep reading."))
        visualTask = Task {
            let updated = try? await VisualAnalysis.analyze(image: image, page: captured,
                                                           endpoint: endpoint, token: token)
            guard !Task.isCancelled else { return }
            visualTask = nil
            guard let updated, pages.indices.contains(index) else {
                report(local("Visual analysis is unavailable."))
                return
            }
            if index == pageIndex, let blockIndex,
               captured.blocks.indices.contains(blockIndex) {
                let id = captured.blocks[blockIndex].id
                self.blockIndex = updated.blocks.firstIndex { $0.id == id }
            }
            pages[index] = updated
            report(local(updated.blocks.contains(where: { $0.kind.visual })
                       ? "Visual descriptions are ready." : "No supported visual descriptions were found."))
        }
    }

    private func cancelVisual() {
        guard let visualTask else { return }
        visualTask.cancel()
        self.visualTask = nil
        progress = ""
    }
}
