import AVFoundation
import Combine
import Speech
import UIKit

@MainActor
final class VoiceControl: ObservableObject {
    private let playback = AVSpeechSynthesizer()
    private let engine = AVAudioEngine()
    private var recognition: SFSpeechRecognitionTask?
    private var input: SFSpeechAudioBufferRecognitionRequest?
    private var timeout: Task<Void, Never>?
    private var tapped = false
    private var generation = 0

    func speak(_ text: String, rate: Float) {
        stop()
        if UIAccessibility.isVoiceOverRunning {
            UIAccessibility.post(notification: .announcement, argument: text)
            return
        }
        let utterance = AVSpeechUtterance(string: text)
        utterance.voice = AVSpeechSynthesisVoice(language: StudyPage.arabicDominates(text)
                                                ? "ar-SA" : "en-US")
        utterance.rate = rate
        playback.speak(utterance)
    }

    func stop() {
        playback.stopSpeaking(at: .immediate)
        if tapped {
            engine.stop()
            engine.inputNode.removeTap(onBus: 0)
            tapped = false
        }
        generation += 1
        input?.endAudio()
        input = nil
        recognition?.cancel()
        recognition = nil
        timeout?.cancel()
        timeout = nil
    }

    func listen(language: String, report: @escaping (String?) -> Void) async {
        stop()
        let id = generation
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: language)),
              recognizer.supportsOnDeviceRecognition, recognizer.isAvailable else {
            report(nil)
            return
        }
        let authorized = await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0 == .authorized) }
        }
        guard authorized, await AVAudioApplication.requestRecordPermission(),
              id == generation else {
            if id == generation { report(nil) }
            return
        }
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.requiresOnDeviceRecognition = true
        request.shouldReportPartialResults = false
        input = request
        do {
            try AVAudioSession.sharedInstance().setCategory(.playAndRecord, mode: .default,
                                                            options: [.defaultToSpeaker])
            let node = engine.inputNode
            let format = node.outputFormat(forBus: 0)
            guard format.sampleRate > 0 && format.channelCount > 0 else {
                stop()
                report(nil)
                return
            }
            node.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
                request.append(buffer)
            }
            tapped = true
            engine.prepare()
            try engine.start()
            recognition = recognizer.recognitionTask(with: request) { result, error in
                let final = result?.isFinal == true ? result?.bestTranscription.formattedString : nil
                guard final != nil || error != nil else { return }
                Task { @MainActor in
                    guard id == self.generation else { return }
                    self.stop()
                    report(final)
                }
            }
            timeout = Task {
                try? await Task.sleep(for: .seconds(10))
                guard !Task.isCancelled, id == generation else { return }
                stop()
                report(nil)
            }
        } catch {
            stop()
            report(nil)
        }
    }
}
