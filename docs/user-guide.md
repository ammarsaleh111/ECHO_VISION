# Echo Vision user guide

## Start a page

1. Open Echo Vision. On Android, activate **Allow camera** if prompted. On iPhone, activate **Scan study pages** and follow the system scanner.
2. Put the sheet on a surface that contrasts with the paper. Start with a single flat sheet. Hold the back camera above it. Keep all four corners in view.
3. On Android, listen to the framing guidance. **Repeat guidance** repeats the current instruction. **Turn light on** is available on phones with a camera light. Activate **Capture page** after the page is framed, or turn on **Automatic capture** and hold still. After a failed shot, listen to the reason and activate **Retry automatic capture** to re-arm hands-free capture. **Capture page** is also available for a manual retry.
4. On either platform, you can choose **Choose a page photo** to read an existing image instead. Open a photo that includes the whole page and has enough detail to read.
5. Wait for the page overview. If the app says it could not read the page, try sharper lighting, a flatter page, or a clearer photo.

TalkBack and VoiceOver read the standard controls. Enable a local Arabic or English system voice for app playback. Change the phone's app or system language for Arabic interface labels. If the status needs repeating, activate **Page overview** or **Repeat passage**.

## Read and navigate

- **Page overview** tells you where you are in the session and what the app identified.
- **Next block** and **Previous block** move through the page. **Next section** and **Previous section** jump to detected headings. **Skip figures** moves past a visual description and caption.
- **Repeat passage** reads the selected block again. **Stop speech** stops app playback or active voice input.
- Under **Reading detail**, choose Quick, Standard, Full detail, or Exact. Full detail includes more table rows or available visual details. Exact reads recognized wording and marks uncertain content. On an equation or reaction, listen for uncertainty beside individual symbols. Use **Repeat symbols** to hear names for signs, letters, subscripts, and charges while keeping your place. If symbol confidence is unavailable, the app says so. Check important assessment wording, symbols, and quantities against the source with a trusted reader when necessary.
- Listen for **The page says** before recognized wording and **Assistant description** before a description inferred from an image.

## Ask or give a command

1. Activate **Speak a command or question**. Grant microphone access if you want voice input. Wait for the listening cue.
2. Say “next block,” “next section,” “repeat,” “overview,” “go deeper,” “read exactly,” “repeat symbols,” or “go to” followed by a heading. In Arabic you can say «التالي»، «القسم التالي»، «كرر»، «ملخص»، «التفاصيل»، or «اذهب إلى» followed by a heading.
3. Ask about visible content. For example, say “What is the formula?” or “What does the page say about the spring?” For previous captures, include “all pages” or «كل الصفحات». Echo Vision quotes a matching block and gives its page number when it finds a clear match.
4. If local speech recognition is unavailable, use the buttons or type your question. On Android, use **Ask about the page**. On iPhone, use **Ask or give a command**.

Choose **Reader settings** on Android or **Settings** on iPhone to adjust speech rate or select the command language. Open **Check reading voices** to see which Arabic and English voices are available and play a bilingual sample. Try the sample with your screen reader if you use one. On Android, **System voices** opens the device's voice settings, and **Reading voice** selects an installed voice. On iPhone, manage downloads under **Settings → Accessibility → Spoken Content → Voices**. Playback uses an available voice as a fallback when a passage's language is missing, which can affect pronunciation.

## Open a worksheet PDF

Choose **Choose a PDF** and select an unlocked file up to 25 MB. Echo Vision reads the file on the phone. It uses embedded text when available and runs offline OCR on scanned pages. The first imported page opens when processing finishes. Use **Next page** and **Previous page** for the remaining pages. The app keeps unreadable pages in order so page positions stay aligned with the file.

Imported pages share the 20-page session limit with photos. If the file exceeds the remaining space, Echo Vision reads the first pages that fit and announces the limit. PDF text layers can have incorrect reading order, especially in complex layouts. The reader reports an unreadable page when it cannot recover useful text.

## Work with several pages

Use **Take another photo** on Android or **Scan study pages** on iPhone to capture more pages. Use **Choose a page photo** or **Choose a PDF** to add pages. **Previous page** and **Next page** move between them. The session holds up to 20 pages. Use **Clear session** to discard it. Session content is held in memory and can be lost when the app closes or the system restarts it.

## Describe visuals online

Set up an analysis server only if you want online descriptions. In **Analysis server**, enter the HTTPS endpoint and app access token provided by whoever runs your service. Select the latest page and activate **Describe visuals online**. Read the confirmation before you send the image. Continue reading the local text while the server works. When descriptions are ready, use **Page overview** or **Next block**. Activate the same control again on Android, or **Cancel visual analysis** on iPhone, to cancel the app's wait for a result.

Keep online analysis for pages you have permission to share. For a simple supported line chart, Android can describe the visible line trend offline. Unreadable or unsupported axes, values, or labels may be omitted.
