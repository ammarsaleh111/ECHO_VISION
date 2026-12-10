# Echo Vision improvement plan

The next release should let a blind or low-vision student capture or open a bilingual study page, follow its reading order, and retrieve a detail independently. Keep these tasks available offline. Publish each engineering phase as its own GitHub commit and use the same reading tasks to check changes across releases.

| Phase | Work | Verification |
| --- | --- | --- |
| 1. Independent capture | Add explicit recovery after a failed Android automatic capture. Prepare the first participant pilot. | Check that a rejected shot announces its reason, offers a retry, and resumes capture only when the page is stable. Run the pilot when participants and phones are available. |
| 2. Bilingual playback | Check Arabic and English voice availability, play a short sample, and switch voices within mixed-language passages. | Try both screen readers and built-in playback offline with both voices installed and with one voice missing. Check that headings, numbers, and both languages remain accessible. |
| 3. Exact STEM reading | Preserve symbol-level uncertainty, and let students repeat equations and reactions symbol by symbol. | Exercise minus signs, multiplication, decimal values, units, subscripts, and charges. Compare accepted transcriptions with a disjoint set of printed and photographed pages. |
| 4. PDF import | Import PDFs into the existing reading session. Prefer embedded text with coordinates and use offline OCR for scans. | Compare digitally generated and scanned Arabic, English, and mixed pages. Check multi-page order, encrypted or unreadable files, and the session limit. |

## First accessibility pilot

The [pilot kit](pilot/README.md) includes the printable worksheet, facilitator prompts, device checks, and a scorecard.

Recruit 5–8 blind or low-vision students for an initial usability round, with the appropriate consent and school arrangements. Include people who use TalkBack and people who use VoiceOver. Use their familiar navigation settings and original study pages. Keep the optional online description service off. Bring one typical low-cost Android phone and an iPhone when participants cannot use their own device.

Ask each participant to complete these tasks, using one bilingual worksheet with a heading, a short table, and a formula.

1. Scan the worksheet from a flat surface. After a rejected shot, retry using the app guidance.
2. Navigate from the page overview to the named heading and repeat its first passage.
3. Find a specific table value, then repeat the formula and say what the app marked as uncertain.

Start timing each task when the instruction finishes. For capture, also time the first useful page audio from the shutter action. Let each participant ask for help as they normally would. Record completion independently, completion with help, or incomplete. Ask which cue they relied on and where they lost their place.

| Participant code | Device and screen reader | Task | Outcome | Time to first useful audio | Task time | Retakes | Help requested | Spoken result and observation |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P01 | | | | | | | | |

Record device model, screen-reader version, installed voices, lighting, and the worksheet used. Record participant codes and task observations only. Review consent separately for any recordings. Report counts and median times by platform, with the participant count. Prioritize any repeated blocker that prevents independent completion and any incorrectly spoken STEM value. Record the result as pending until the participant sessions are run.


## STEM verification before a school pilot

Use pages that were excluded from OCR tuning. Include a negative decimal with a unit, a multiplication sign between variables, and a reaction with a subscript and an ionic charge. Photograph both sharp and difficult versions. At each formula, record the printed glyph, the recognized glyph, whether uncertainty was announced, and whether **Repeat symbols** named the glyph correctly. Report false accepts and unreadable symbols separately. Also record formulas that the app failed to detect as equations or reactions.


## PDF acceptance checks

Import a digital worksheet with Arabic, English, and a two-column page. Import a second worksheet with scanned pages and no text layer. Try a file that contains both page types, a page with no recoverable text, and a password-protected file. Turn on airplane mode before opening files already saved on the phone. Confirm that **Next page** follows the file order and that a long file fills only the remaining session slots. Compare the spoken headings, mixed-language lines, numbers, and formulas against the source.
