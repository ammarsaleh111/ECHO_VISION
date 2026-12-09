package org.echovision.capture;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LocaleSpan;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ReaderPanel extends LinearLayout {
    private final ReadingSession session = new ReadingSession();
    private final TextView passage;
    private final View controls;
    private final Spinner depth;
    private final boolean arabic;
    private final Consumer<CharSequence> speak;
    private final SharedPreferences preferences;

    ReaderPanel(Context context, Consumer<CharSequence> speak, Runnable microphone,
            Runnable stop, Runnable describeVisuals, Runnable clearImages,
            BooleanSupplier canClear) {
        super(context);
        this.speak = speak;
        arabic = context.getResources().getConfiguration().getLocales().get(0)
                .getLanguage().equals("ar");
        preferences = context.getSharedPreferences("reading", Context.MODE_PRIVATE);
        setOrientation(VERTICAL);
        setVisibility(GONE);

        passage = new TextView(context);
        passage.setTextSize(20);
        passage.setMinHeight(dp(56));
        passage.setTextIsSelectable(true);
        passage.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(passage);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(VERTICAL);
        addView(controls);
        this.controls = controls;

        TextView depthLabel = new TextView(context);
        depthLabel.setText(R.string.reading_mode);
        depth = new Spinner(context);
        depth.setId(View.generateViewId());
        depthLabel.setLabelFor(depth.getId());
        controls.addView(depthLabel);
        ArrayAdapter<CharSequence> modes = ArrayAdapter.createFromResource(context,
                R.array.reading_modes, android.R.layout.simple_spinner_item);
        modes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        depth.setAdapter(modes);
        depth.setMinimumHeight(dp(52));
        depth.setSelection(Math.min(ReadingSession.Depth.values().length - 1,
                Math.max(0, preferences.getInt("depth", 1))));
        depth.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                    int position, long id) {
                preferences.edit().putInt("depth", position).apply();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        controls.addView(depth);

        addButton(controls, R.string.overview, this::showOverview);
        addButton(controls, R.string.next_block, () -> move(ReadingSession.Move.NEXT));
        addButton(controls, R.string.previous_block, () -> move(ReadingSession.Move.PREVIOUS));
        addButton(controls, R.string.next_section, () -> move(ReadingSession.Move.NEXT_SECTION));
        addButton(controls, R.string.previous_section, () -> move(ReadingSession.Move.PREVIOUS_SECTION));
        addButton(controls, R.string.skip_visual, () -> move(ReadingSession.Move.SKIP_VISUAL));
        addButton(controls, R.string.repeat_passage, () -> present(current()));
        addButton(controls, R.string.repeat_symbols, this::repeatSymbols);
        addButton(controls, R.string.stop_reading, stop);
        addButton(controls, R.string.previous_page, () -> movePage(-1));
        addButton(controls, R.string.next_page, () -> movePage(1));
        addButton(controls, R.string.find_heading, () -> prompt(R.string.find_heading, this::jump));
        addButton(controls, R.string.ask_page, () -> prompt(R.string.ask_page, this::question));
        addButton(controls, R.string.voice_command, microphone);
        addButton(controls, R.string.visual_check, describeVisuals);
        addButton(controls, R.string.clear_session, () -> new AlertDialog.Builder(context)
                .setTitle(R.string.clear_session).setMessage(R.string.clear_session_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    if (!canClear.getAsBoolean()) return;
                    session.clear();
                    setVisibility(GONE);
                    clearImages.run();
                    speak.accept(string(R.string.session_cleared));
                }).show());
    }

    private void addButton(LinearLayout group, int label, Runnable action) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        group.addView(button);
    }

    int remainingPages() { return ReadingSession.MAX_PAGES - session.size(); }
    boolean full() { return remainingPages() == 0; }
    int pageIndex() { return session.index(); }

    void append(DocumentPage page) { appendPages(List.of(page), ""); }

    void appendPages(List<DocumentPage> pages, String notice) {
        if (full()) {
            present(string(R.string.session_full));
            return;
        }
        int first = session.size();
        for (DocumentPage page : pages) {
            if (!session.append(page)) break;
        }
        session.movePage(first - session.index());
        setVisibility(VISIBLE);
        controls.setVisibility(VISIBLE);
        present(notice.isEmpty() ? current() : notice + " " + current());
    }

    void replace(int index, DocumentPage page) {
        session.replace(index, page);
    }

    DocumentPage currentPage() { return session.page(); }

    void showOverview() {
        session.overview();
        present(current());
    }

    void report(int resource) { present(string(resource)); }

    void command(String value) {
        String normalized = DocumentPage.searchable(value);
        switch (normalized) {
            case "next", "next block", "التالي", "المقطع التالي" -> move(ReadingSession.Move.NEXT);
            case "back", "previous", "السابق", "ارجع" -> move(ReadingSession.Move.PREVIOUS);
            case "next section", "القسم التالي" -> move(ReadingSession.Move.NEXT_SECTION);
            case "previous section", "القسم السابق" -> move(ReadingSession.Move.PREVIOUS_SECTION);
            case "next page", "الصفحة التالية" -> movePage(1);
            case "previous page", "الصفحة السابقة" -> movePage(-1);
            case "overview", "summary", "ملخص", "نظرة عامة" -> showOverview();
            case "repeat", "كرر", "اعد" -> present(current());
            case "repeat symbols", "read symbols", "كرر الرموز", "اقرا الرموز" -> repeatSymbols();
            case "skip figure", "skip figures", "تخط الرسم", "تخطي الشكل" ->
                    move(ReadingSession.Move.SKIP_VISUAL);
            case "go deeper", "full detail", "التفاصيل", "المزيد" -> {
                depth.setSelection(ReadingSession.Depth.FULL.ordinal());
                present(current());
            }
            case "exact", "read exactly", "حرفيا", "النص الحرفي" -> {
                depth.setSelection(ReadingSession.Depth.EXACT.ordinal());
                present(current());
            }
            default -> {
                if (normalized.startsWith("go to ")) jump(normalized.substring(6));
                else if (normalized.startsWith("اذهب الي ")) jump(normalized.substring(9));
                else question(value);
            }
        }
    }

    private void move(ReadingSession.Move direction) {
        present(session.move(direction) ? current() : string(R.string.no_more_blocks));
    }

    private void movePage(int delta) {
        present(session.movePage(delta) ? current() : string(R.string.no_more_pages));
    }

    private void jump(String value) {
        present(session.findSection(value) == null ? string(R.string.heading_unavailable) : current());
    }

    private void question(String value) {
        String query = DocumentPage.searchable(value);
        ReadingSession.Evidence evidence = session.findEvidence(value,
                query.contains("all pages") || query.contains("كل الصفحات"));
        if (evidence == null) {
            present(string(R.string.no_answer));
        } else {
            String source = evidence.block().visual() ? string(R.string.interpretation)
                    : string(R.string.page_says);
            var block = evidence.block();
            present(string(R.string.answer_excerpt, evidence.page(), source,
                    block.notation() ? reviewNotation(block, false) : block.literal()));
        }
    }

    private void prompt(int title, Consumer<String> submit) {
        EditText input = new EditText(getContext());
        input.setSingleLine(true);
        input.setHint(title);
        input.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(200)});
        new AlertDialog.Builder(getContext()).setTitle(title).setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        submit.accept(input.getText().toString())).show();
    }

    private String current() {
        DocumentPage page = session.page();
        if (page == null) return string(R.string.no_answer);
        DocumentPage.Block block = session.block();
        ReadingSession.Depth mode = ReadingSession.Depth.values()[depth.getSelectedItemPosition()];
        if (block == null) return overview(page, mode);

        String label = kind(block.kind());
        if (mode == ReadingSession.Depth.EXACT && block.notation() && block.confidence() >= 60) {
            return string(R.string.read_block, label, string(R.string.page_says), reviewNotation(block, false));
        }
        if (!block.readable()) return string(R.string.unreadable_block, label);
        if (block.visual()) {
            if (mode == ReadingSession.Depth.EXACT) return string(R.string.visual_skipped, label);
            DocumentPage.Block caption = page.blocks().stream()
                    .filter(candidate -> candidate.id() == block.anchor() && candidate.readable())
                    .findFirst().orElse(null);
            String body = mode == ReadingSession.Depth.FULL ? block.literal()
                    : block.literal().split("\n", 2)[0];
            String description = string(R.string.read_block, label, string(R.string.interpretation), body);
            return caption == null ? description : description + " "
                    + string(R.string.visual_caption, caption.literal());
        }
        String literal = block.literal();
        if (mode != ReadingSession.Depth.EXACT) {
            if (block.kind() == DocumentPage.Kind.TABLE) literal = describeTable(block.cells(), mode);
            if (block.notation()) {
                literal = Notation.speak(literal, arabic, block.kind() == DocumentPage.Kind.REACTION);
            }
            if (mode == ReadingSession.Depth.QUICK && block.kind() == DocumentPage.Kind.TEXT
                    && literal.length() > 150) {
                int end = literal.lastIndexOf(' ', 150);
                literal = literal.substring(0, end > 0 ? end : 150) + "…";
            }
        }
        literal = literal.replace(GridTables.UNKNOWN, "[" + string(R.string.uncertain_cell) + "]");
        return string(R.string.read_block, label, string(R.string.page_says), literal);
    }

    private void repeatSymbols() {
        var block = session.block();
        if (block == null || !block.notation()) present(string(R.string.no_notation_selected));
        else if (block.confidence() < 60) present(string(R.string.unreadable_block, kind(block.kind())));
        else present(reviewNotation(block, true));
    }

    private String reviewNotation(DocumentPage.Block block, boolean symbols) {
        String review = Notation.review(block.literal(), block.symbols(), block.confidence(), arabic, symbols);
        return block.symbols().available() ? review : string(R.string.symbol_confidence_unavailable, review);
    }

    private String overview(DocumentPage page, ReadingSession.Depth mode) {
        if (page.blocks().isEmpty() || page.blocks().stream().noneMatch(DocumentPage.Block::readable)) {
            return string(R.string.page_unreadable, session.index() + 1, session.size());
        }
        int headings = (int) page.blocks().stream().filter(DocumentPage.Block::heading).count();
        int visuals = (int) page.blocks().stream().filter(block -> block.visual()
                || block.kind() == DocumentPage.Kind.TABLE).count();
        int captions = (int) page.blocks().stream().filter(block ->
                block.kind() == DocumentPage.Kind.CAPTION).count();
        int uncertain = (int) page.blocks().stream().filter(block -> !block.readable()).count();
        String summary = string(R.string.page_overview, session.index() + 1, session.size(),
                headings, visuals, captions, uncertain);
        if (mode == ReadingSession.Depth.EXACT) return summary + " " + string(R.string.exact_caution);
        DocumentPage.Block first = page.blocks().stream()
                .filter(block -> block.readable() && block.heading()).findFirst().orElse(null);
        return first == null ? summary : summary + " " + string(R.string.page_heading, first.literal());
    }

    private String describeTable(List<List<String>> rows, ReadingSession.Depth mode) {
        if (rows.isEmpty()) return string(R.string.no_answer);
        StringBuilder output = new StringBuilder(string(R.string.table_dimensions,
                rows.size(), rows.get(0).size()));
        if (mode == ReadingSession.Depth.QUICK) return output.toString();
        if (rows.size() == 1) return output.append(' ').append(String.join(", ", rows.get(0))).toString();
        int rowCount = mode == ReadingSession.Depth.FULL ? rows.size() : Math.min(rows.size(), 4);
        for (int row = 1; row < rowCount; row++) {
            output.append(' ').append(string(R.string.table_row, row));
            for (int column = 0; column < rows.get(0).size(); column++) {
                String value = rows.get(row).get(column);
                output.append(' ').append(string(R.string.table_cell, rows.get(0).get(column),
                        value.isEmpty() ? string(R.string.empty_cell) : value.replace(GridTables.UNKNOWN,
                                "[" + string(R.string.uncertain_cell) + "]")));
            }
        }
        if (rowCount < rows.size()) output.append(' ').append(string(R.string.table_more));
        return output.toString();
    }

    private String kind(DocumentPage.Kind kind) {
        String[] labels = getResources().getStringArray(R.array.block_kinds);
        return labels[kind.ordinal()];
    }

    private void present(String text) {
        SpannableString accessible = withLanguages(text, arabic ? "ar" : "en");
        boolean unchanged = text.contentEquals(passage.getText());
        passage.setText(accessible);
        if (unchanged && touchExploration()) passage.announceForAccessibility(accessible);
        speak.accept(accessible);
    }

    private boolean touchExploration() {
        android.view.accessibility.AccessibilityManager access = getContext().getSystemService(
                android.view.accessibility.AccessibilityManager.class);
        return access != null && access.isTouchExplorationEnabled();
    }

    static SpannableString withLanguages(String text, String defaultLanguage) {
        SpannableString value = new SpannableString(text);
        for (SpeechRuns.Run run : SpeechRuns.split(text, defaultLanguage)) {
            value.setSpan(new LocaleSpan(Locale.forLanguageTag(run.language())), run.start(),
                    run.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return value;
    }

    private String string(int id, Object... args) {
        return getContext().getString(id, args);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
