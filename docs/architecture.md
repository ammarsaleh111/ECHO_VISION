# Phase 2. Architecture and interaction design

## Data flow

```mermaid
flowchart LR
  subgraph phone [Phone]
    A[Camera and accessible guidance] --> B[Still quality and perspective correction]
    B --> C[Local bilingual OCR and simple layout]
    C --> D[Validated ordered page and session]
    D --> E[Speech renderer and navigation]
    I[Touch and push to talk] --> E
  end
  subgraph server [Optional inference server]
    F[Request gateway and usage limits] --> G[Document parser]
    G --> H[Targeted visual extraction and validation]
  end
  B -->|Opted-in cropped page| F
  G -->|Ordered blocks and early overview evidence| D
  H -->|Structured block updates| D
```

The phone owns capture, local playback, and the session. Extraction fills one page model. Navigation, summaries, quotations and questions use that model and refer to the same block IDs. The server adapter returns model data for validation. Model text is treated as page data and cannot change instructions, invoke tools, fetch URLs, or advance the session.

## Capture and feedback

Open straight to capture after explaining camera permission. Show a status and large controls in focus order for Capture, auto-capture, torch where available, and repeat guidance. A screen reader can activate the same controls using standard gestures and switches. The non-screen-reader path uses installed local TTS and native haptics. Configure capture feedback to limit competing speech and suppress rapid updates. Avoid stealing focus when frames update. Use one short haptic for readiness and a distinct confirmation haptic for an accepted photo, plus text and speech cues. Keep all controls usable at large fonts and in RTL.

Analyze downsized grayscale preview frames with backpressure. Estimate a convex quadrilateral, distance from area, offsets in upright camera coordinates, perspective from corner angles and opposing edges, and luma, clipping and sharpness in the interior. Direct instructions describe phone movement in physical left/right terms. Only issue specific steering when a usable contour supports it. Gate automatic capture on roughly 0.65 seconds of stable acceptable geometry. Offer on-demand capture, then rerun checks on the still. After rejection, resume live guidance and switch automatic capture off to avoid repeated failed shots. The user can turn it back on. Stop auto-capture in review or background.

Warp only a supported quadrilateral. Apply camera orientation metadata, keep useful resolution, and preserve color for scientific diagrams. Evaluate conservative lighting correction as part of printed-text extraction. A low-contrast background, whiteboard or spread can defeat paper heuristics. Offer an explicit unverified manual path if future board/slide testing calls for one. For this milestone use single sheets on a contrasting surface. Announce a retake reason instead of passing a failed still downstream.

## Page contract

Use versioned JSON with stable session, page, block and revision IDs. Coordinates are normalized to the upright rectified page. Retain the inverse transform when original-space evidence is needed. Validation caps field lengths and counts, checks bounds, and verifies relationships and evidence references. Unknown schema major versions require a fallback.

| Entity | Required information |
| --- | --- |
| Page | ID, capture index, schema version, revision, direction, language tags, geometry, processing state and explicit reading order. Printed page number is optional and separate from capture index. |
| Block | ID, type, polygon, parent or section ID where applicable, role, order and optional neighboring or anchor IDs. Types cover title, headings, paragraph, list/item, sidebar, table, equation, reaction, figure, graph, diagram, caption, footnote and page number. |
| Text | Verbatim transcription in Unicode logical order, language runs, source spans with confidence state and alignment to regions. Preserve unknown gaps and line breaks. |
| Table | Row/column indices and spans, header scope, value, unit and evidence for each cell. Empty, unreadable and unavailable cells are distinct. |
| Formula or reaction | Raw transcription, validated token tree where available, source region and per-token uncertainty for high-risk symbols. Token trees preserve grouping, subscript, superscript, reaction arrows and charges. |
| Figure or graph | Figure type, axes/units, labels, marked values, trend or visual relationships, with evidence for each. Explain referenced context through typed links. |
| Relationship | Source and target block IDs plus type such as caption-of, refers-to, footnote-for or continuation-of. Cross-page links require evidence and explicit page IDs. |
| Evidence and confidence | Source block, region and optional span plus extractor/version and state: supported, uncertain, unreadable or pending. Calibrate adapter scores per task before using them for display or playback. |
| Interpretation | Separate claims with source evidence IDs and a literal or inferred classification. Inferred claims never populate verbatim fields. |

Reading order respects spanning headings, sections and column bands. Arabic-dominant columns run right to left within a band. Logical order inside a paragraph uses its language spans and bidi semantics. A sidebar is an optional detour from its anchor. Footnotes are offered at references and grouped at the end. Captions are linked to a visual via labels or sufficiently supported proximity. Ambiguous order and relationships are signaled and excluded from exact references. If a page lacks detectable headings, present navigable groups without inventing headings.

## Spoken interaction

Begin with page type and topic if supported, the number of main sections and an inventory of visuals. For example, “Physics worksheet about wave motion. Two sections. One table and one graph.” During partial processing use “So far, I found two sections. I’m still checking the lower half.” Follow with a short pause, section name, content and optional depth. Announce figure numbers and table dimensions before details. Read selected table rows as header-value pairs. Graph detail orders chart type, axes and units, visible values, trend, and interpretation. Announce exact or approximate values explicitly. Speak math with grouping cues such as “fraction, numerator … denominator … end fraction.” For chemical equations, preserve case, coefficients, subscripts, charges, phases and arrow type. Separate “The page says” from “This suggests” and announce “unreadable” at the relevant span.

- **Quick** speaks overview and supported takeaways.
- **Standard** speaks overview, major sections and concise supported descriptions.
- **Full** includes substructure, tables, notation, visuals and details on request.
- **Exact** offers the structural index, then quotes transcribed content with audible unknown spans. It suppresses summaries, added interpretation and guessed corrections. Original image and transcription quality still constrain fidelity.

Use stable cursor coordinates (page ID, block ID, paragraph or row offset), with undoable navigation for next, previous, repeat, skip figures, overview, detail, jump to heading and page change. Clarify duplicate section names by offering numbered choices. The page cursor remains consistent across asynchronous updates. Pause speech before listening. Push-to-talk runs a bilingual command matcher first and a grounded Q&A path second. Retrieve visible evidence from the current page by default and include other captures when requested. Speak the page and section or figure used in an answer. If evidence is insufficient, say which part is unreadable or missing. Touch controls work even without microphone permission or installed recognition.

## Partial results, failures and privacy

Process the offline extraction immediately. Establish the event contract using a streaming HTTP response with ordered, validated `stage`, `overview`, `block_update`, `complete` and `error` messages scoped to a capture ID. The first page overview speaks after a minimum validated structure is available. A revision keeps IDs stable and never interrupts a passage already being spoken. It flags changed facts before they are repeated. Time out to local or partial results. Drop late events from cancelled or superseded captures. Bounded retries use a request ID, with a user action required to retry after timeout. Detect offline state and say which features are unavailable. If critical fields disagree, expose what remains uncertain and offer a retake. Simple local text fallback announces limited structure and disables unsupported relations.

The initial capture prototype used no network permission. The current mobile apps keep camera stills and imported photos in memory and default to transient sessions and local analysis. Each online request requires explicit confirmation and sends a JPEG of the current photo via HTTPS. Upload only needed regions for repeated requests. The server holds inputs and derivatives in request/job memory with a 60-second maximum job lifetime and deletes them on completion or cancellation. Regular logs contain random request IDs, timings and counts only. Provider terms and exceptions must be verified before enabling it for school material. Saved sessions would be opt-in, encrypted with OS-backed protection and deletable. No request of microphone permission until a user activates voice input. Keep voice local unless a distinct opt-in feature is built.

## Performance and evaluation gates

Budgets are provisional. Measure elapsed time from shutter acceptance to audible first speech, separately from actual capture and guidance time. Report by device, network and page complexity.

| Metric | Initial target | Rationale |
| --- | --- | --- |
| Guidance response when ready to announce a stable change | p95 under 0.8 s under supported light | Useful during hand motion without continuous announcements. |
| Capture feedback audible | p95 within 0.7 s of shutter request | Provides immediate progress while image processing runs. This is separate from page content. |
| First useful page audio | p50 ≤ 2.5 s and p95 ≤ 5 s on Wi-Fi | Starts before v1’s reported 5.9 s caption latency. v1’s 0.9 s OCR is a local stage reference only. |
| Full analysis | p50 ≤ 8 s and p95 ≤ 18 s on Wi-Fi | Adds structure and visual checks. Continue local listening during analysis. |
| Slow network | Announce enrichment delay at 5 s and fall back by 20 s | Exposes partial status and keeps navigation responsive. |

Create matched, self-authored Arabic, English and mixed Egyptian secondary-school pages, with paired printed, scanned and real handwritten samples. Annotate structure, order, readable spans, relations and supported visual claims. Keep writers and page templates disjoint across tuning and test. Measure CER/WER from edit distance using published normalization, pairwise order accuracy and block detection F1, table cell exactness and structure, expression tree/exact match, and chemical token exactness. Count chart facts and unsupported statements by field and report abstention alongside precision. Measure retakes and independent capture completion under lighting, glare, tilt and network stress. Assess audio-only comprehension with a blinded, counterbalanced comparison to separate OCR plus caption plus linear reading on identical captures. Score topic, structure, values, cross-references and source fidelity. Recruit blind and low-vision participants or accessibility educators when feasible and report the actual population. Sighted audio-only testing is an interim comparison. Include device, memory, battery, cost and data-retention checks. Report uncertainty and sample sizes with results.

## Implementation order

1. Native Android capture and quality, with bilingual guidance and a retake path.
2. Printed text and simple layout, starting with local Arabic and English and a common contract.
3. Structured text speech and exact reading.
4. Tables, equations and printed reactions.
5. Evidence-backed figures and charts.
6. Voice commands and page-grounded questions.
7. Multi-photo navigation and session controls.
8. iOS parity, device accessibility audit, evaluation report, demo and product guide.

The design keeps Android first and model selection conditional on measured Arabic and camera-image performance. The next change is the capture prototype, with device and screen-reader verification tracked independently from build and unit checks.


## Implemented release profile

Both clients bundle English and Arabic Tesseract data and use native accessibility controls, transient multi-page sessions, and platform audio. Android adds guarded two-column ordering, a confidence-triggered alternate OCR segmentation pass, ruled-grid extraction, and a narrow color-trace chart detector. iPhone uses VisionKit capture, Tesseract spatial results, and a SwiftUI reader. The apps implement a practical subset of the contract above. Internal blocks have normalized bounds, a capture order, an OCR or visual confidence policy, and typed content. Android links visual descriptions to nearby captions. Persistent revisions, arbitrary visual relationships and full semantic formula trees are future work.

The optional HTTP protocol streams a versioned progress event followed by a completion or error event. Local overview and text are available before a student requests enrichment. The server accepts only one HTTPS analysis path behind a reverse proxy, checks a deployment token and bounds request size, budget and concurrency. Mobile clients validate response regions, gate numeric claims on nearby OCR hits and label generated descriptions. These checks reduce unsupported output without proving accuracy. Hosting, provider configuration and student-data review are deployment decisions. See the [evaluation report](evaluation.md) and [known limitations](roadmap.md).
