# Echo Vision field pilot

Use this kit with the [implementation and evaluation plan](../improvement-plan.md). The [printable worksheet](worksheets.pdf) has a bilingual reading task on page 1 and held-out STEM checks on page 2. The [HTML source](worksheets.html) provides the same content with headings, language attributes, and table headers. Use the [scorecard](scorecard.csv) to record observations outside GitHub.

## Set up the phones

- Use a physical Android phone with TalkBack and an iPhone with VoiceOver. Record the device model, OS version, and available reading voices.
- Follow the [build and install instructions](../../README.md). On Android, the **echo-vision-debug-apk** GitHub Actions artifact is a ready-to-install build when that artifact is available. For iPhone, sign and install the app in Xcode with the device registered to a development team.
- Save the worksheet PDF on both phones and print it. Record the printed copy used. Keep online analysis off and use airplane mode for the offline checks. Use a flat page with a contrasting background for the first capture.
- Use the study and consent arrangements described in the plan. Use participant codes and keep photos, names, and raw observations out of the public repository.

## Run one participant session

Read one prompt at a time. Start the task timer as soon as you finish reading it. Let the participant decide when to ask for help. If the app does not detect a heading or table, record which navigation attempted and what the app read.

| Task | Prompt for the participant | Answer or success criterion |
| --- | --- | --- |
| Capture | Open Echo Vision and read the first page of this worksheet. | Opens the worksheet and reaches useful page audio. Record whether a manual retry, automatic retry, or sighted help was needed. |
| Heading | Go to **Measuring distance** or **قياس المسافة** and read its instruction. | “Measure the distance from the start marker.” The instruction in Arabic is also acceptable. |
| Table | Find the distance for trial 2. | 9 meters. Record whether the answer came from the table, a quotation, or another reading path. |
| Formula | Find the speed formula and repeat its symbols. Say which symbols the app marked uncertain. | `v = d / t`. Record the app’s spoken symbols and the participant’s answer separately. |
| PDF | Open the saved worksheet, move to the second page, then return to the first. | Hears **Laboratory review** on the second page and returns to **Motion and measurement** on the first. |

Mark each task as **independent**, **with help**, or **incomplete**. For capture, also time the first useful reading audio from the shutter action, and count rejected shots. Ask where the participant lost their place and which cue helped them recover. Use task outcomes and observed accuracy to decide what to fix first.

## Run the physical-device checks

Run these checks once per device with the latest branch build.

1. **Capture recovery.** On Android, turn on **Automatic capture**. Make one shot deliberately unsuitable. Listen for the rejection reason and locate **Retry automatic capture** using TalkBack. Re-arm, frame the clear page, and listen for the overview. Repeat with the screen reader off to check built-in guidance. On iPhone, verify the system scanner and photo picker return to the app with VoiceOver focus on a useful control.
2. **Bilingual speech.** With both voices present, use **Check reading voices** and play the sample. Repeat on a device with one reading voice unavailable, if available. Record whether Arabic, English, and the numbers remain understandable. Check both built-in speech and the platform screen reader.
3. **STEM under capture conditions.** Photograph page 2 in clear light, then repeat with slight tilt or dimmer light. Test **Exact** and **Repeat symbols**. Compare the recognized text and spoken symbols to the reference below. Record whether each mismatch was announced as uncertain, passed through without a warning, or omitted. If the block cannot be found, record that separately.
4. **PDF import.** Open the saved two-page file offline. Confirm its page order and try the table and formula tasks. For scanned input, export the camera photos as an image-only PDF and import it. Record any poor reading order or missed values. Verify that the app announces when it fills the remaining session slots.

| STEM case | Reference | Glyphs to check |
| --- | --- | --- |
| Displacement | `d = −2.75 m` | Minus sign, decimal point, lowercase unit |
| Area | `A = l × w` | Lowercase L, multiplication sign, lowercase W |
| Reaction | `Ca²⁺ + SO₄²⁻ → CaSO₄` | Charges, both subscripts, reaction arrow |

Report participant counts, independent completion per task, median time to first useful audio by device, and STEM mismatches by warning status. Simulator checks are recorded separately. Report the physical checks and participant study as pending until the observations have been collected.

## Desktop check of the worksheet

Page 2 was rendered at 180 DPI and run through Tesseract 5 with the project's bundled English and Arabic models and automatic page segmentation. None of the three reference expressions matched character for character after removing spacing and direction marks. The displacement kept the decimal digits, but OCR substituted a hyphen for the minus and returned an Arabic letter for the unit. The area and reaction lines had multiple recognition errors. This check measures raw OCR on the rendered worksheet. The app's handling of these lines after camera capture and the warnings students hear are field checks.
