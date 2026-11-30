# Phase 4. Evaluation

This is an engineering evaluation of the source release. It covers original synthetic study pages, a text and layout comparison, a simple chart detector, and automated app and server checks. A participant study, school pilot, and physical-device audit are still pending.

## Reproduce the benchmark

Use Linux with Tesseract 5, JDK 17, Python 3.10 or later, Fontconfig, DejaVu Sans, Noto Naskh Arabic and Noto Nastaliq Urdu. Pillow needs libraqm to shape Arabic. The benchmark uses the models bundled in the app. Choose an empty directory for generated fixtures and results.

```sh
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r evaluation/requirements.txt
python evaluation/evaluate.py --out /tmp/echo-vision-evaluation
python -m unittest -v server.test_echo_server
./run.sh check
```

The generator writes 11 JPEG pages and a `results.json` file with reference text, returned blocks, types, confidence decisions and per-page scores. The corpus includes three languages or language combinations across printed, simulated scan, and handwriting-style typography, plus English and Arabic two-column pages. Content is original physics, chemistry, and biology teaching material. The plotted line, ruled table, and labeled diagram are generated from source. Scripted font effects and scan impairments are synthetic proxies. They do not represent collected student handwriting or actual phone capture.

## Methods and results

The measured baseline is a v1-style flat OCR path with Tesseract in single-block mode. It uses the same image and language packs as the structured comparison. The structured path uses automatic segmentation, a confidence-triggered alternate pass, and the Android reader's Java ordering and block classification. The host harness uses word boxes from the Tesseract CLI and uses the same Java chart detector. It does not exercise CameraX, iOS OCR integration, Android native table detection, or playback.

CER and WER are Levenshtein edits divided by reference units, macro-averaged over pages. Scoring normalizes Unicode to NFC, removes directional controls, and collapses whitespace. Case, punctuation, diacritics and numerals remain. Reported text error counts include reading-order mistakes and unrelated text insertions. Column pairs are measured only among exact matched reference anchors, with anchor coverage reported separately. Confidence-filtered results describe the text eligible for ordinary spoken reading.

| Path | Mean CER | Mean WER | Median host time per page |
| --- | ---: | ---: | ---: |
| Flat OCR baseline | 30.0% | 45.6% | 0.435 s |
| Structured OCR, all lines | 16.9% | 30.7% | 0.887 s |
| Structured OCR, confidence-filtered | 18.0% | 30.3% | Same pass |

Measured with Tesseract 5.5.0, Leptonica 1.84.1, JDK 17, and Pillow 11.3.0 on a Linux host. The host times include CLI and Java process startup. They give no estimate of phone playback latency, and the structured timing includes chart detection.

| Slice | Flat OCR CER / WER | Structured CER / WER |
| --- | --- | --- |
| English printed | 3.3% / 21.7% | 3.3% / 21.7% |
| English simulated scan | 16.4% / 33.3% | 19.1% / 33.3% |
| English handwriting-style | 6.8% / 14.3% | 4.2% / 14.3% |
| Arabic printed | 0.0% / 0.0% | 0.0% / 0.0% |
| Arabic simulated scan | 69.8% / 76.5% | 30.2% / 41.2% |
| Arabic handwriting-style | 32.7% / 78.9% | 32.7% / 78.9% |
| Mixed print | 4.2% / 29.4% | 4.2% / 29.4% |
| Mixed simulated scan | 20.6% / 35.0% | 5.2% / 25.0% |
| Mixed handwriting-style | 86.7% / 94.1% | 86.7% / 94.1% |
| English two-column | 51.1% / 66.7% | 0.0% / 0.0% |
| Arabic two-column | 38.0% / 52.0% | 0.0% / 0.0% |

The structured path placed all 36 comparable anchor pairs in the reference order for each column fixture. Flat OCR placed 30 of 36 English pairs and 13 of 15 Arabic pairs in order. Flat Arabic OCR contained exact matches for 6 of 9 anchors. The structured path matched 9 of 9 in both fixtures. The 11 pages include one example for each slice and were also used to tune segmentation. These are descriptive results, with no estimate of generalization to unseen pages.

For notation, 2 of 5 printed or simulated-scan formulas/reactions were found and recognized exactly after removing whitespace. Two accepted `v = d / t` transcriptions matched. On a separate formula the app accepted an OCR output containing the letter `x` for the multiplication sign. It abstained on a lower-confidence formula, and the scanned chemistry reaction was missed as a reaction. This shows why the exact-mode warning and the remaining STEM fidelity work matter.

The offline chart detector found the expected rising trace on its one positive graph fixture and emitted no chart on the other ten fixtures. The result covers a narrow visual family.

The chart test checks whether the implementation identifies one supported rising line and abstains on the other ten pages. It is a small presence/trend check. It gives no evidence of general axis, unit, data-value or diagram accuracy. The server tests use a deterministic provider fixture and verify the authenticated protocol, response bounds, quota and error behavior. They cannot establish factual accuracy of a live provider.

## What remains to measure

- **Capture and devices.** Capture the same sheets on representative low-cost Android phones and an iPhone. Vary light, glare, distance, tilt and network conditions. Record independent success, sighted help, retakes, quality false accepts/rejects, time to first guidance, time to first useful audio, completion, peak memory, battery and uploaded bytes. Measure both warm and cold launches.
- **Error slices.** Collect permitted, anonymized student handwriting and real scan pairs. Hold out writers. Report CER and WER by language, page type and device. Annotate layout regions, true reading order and caption links. Report block F1 and order accuracy with coverage.
- **Tables and STEM fidelity.** Score grid structure, cell values and headers independently. Score exact symbol sequence and expression structure, preserving subscripts, charges, arrows and units. For charts and diagrams, annotate each shown label, value, trend, relationship and supported takeaway. Count wrong and unsupported claims and report abstention alongside precision.
- **Comprehension and independence.** Recruit blind or low-vision participants or accessibility educators with suitable consent. A sighted audio-only study is an interim fallback. Compare the integrated reader against separate OCR and caption output delivered linearly, on the same captures and in counterbalanced order. Allow the same listening time and repeat actions. Record independent completion and the number of times help was requested. The current report contains no listener participants.
- **Online behavior and privacy.** Use only original pages for provider benchmarks until deployment terms are reviewed. Compare network conditions, timeouts, latency percentiles and request cost. Check cancellation, input deletion and protocol behavior under load. Report actual observed provider and deployment settings.

### Listening rubric

Score each item from 0 to 2. Award 0 for absent or wrong, 1 for partially correct, and 2 for correct with appropriate certainty. Ask the listener for the page topic, how it is organized, a literal detail, a table value or formula, the visual takeaway, and which parts were assistant interpretation. Record time and navigation actions. Separately record dangerous errors in exam wording, values, equations or chemistry. Use paired differences with sample sizes and uncertainty intervals. Compare the new study results with a matched baseline. The historical v1 word-count ratios do not measure transcription accuracy.

No result here establishes independent use with TalkBack or VoiceOver, a comprehension benefit for students, or release-quality fidelity on all page types. See the [roadmap](roadmap.md) for the open checks.
