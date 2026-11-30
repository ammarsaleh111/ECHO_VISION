package org.echovision.capture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ReadingSession {
    enum Move { NEXT, PREVIOUS, NEXT_SECTION, PREVIOUS_SECTION, SKIP_VISUAL }
    enum Depth { QUICK, STANDARD, FULL, EXACT }

    static final int MAX_PAGES = 20;
    private final List<DocumentPage> pages = new ArrayList<>();
    private int pageIndex;
    private int blockIndex;

    boolean append(DocumentPage page) {
        if (pages.size() >= MAX_PAGES) return false;
        pages.add(page);
        select(pages.size() - 1);
        return true;
    }

    void replace(int index, DocumentPage updated) {
        DocumentPage.Block current = pageIndex == index ? block() : null;
        pages.set(index, updated);
        if (current != null) {
            for (int i = 0; i < updated.blocks().size(); i++) {
                if (updated.blocks().get(i).id() == current.id()) {
                    blockIndex = i;
                    return;
                }
            }
            blockIndex = -1;
        }
    }

    void clear() {
        pages.clear();
        select(0);
    }

    int size() { return pages.size(); }
    int index() { return pageIndex; }
    DocumentPage page() { return pages.isEmpty() ? null : pages.get(pageIndex); }
    DocumentPage.Block block() { return blockIndex < 0 ? null : page().blocks().get(blockIndex); }

    private void select(int index) {
        pageIndex = index;
        blockIndex = -1;
    }

    boolean movePage(int delta) {
        int next = pageIndex + delta;
        if (next < 0 || next >= pages.size()) return false;
        select(next);
        return true;
    }

    void overview() { blockIndex = -1; }

    boolean move(Move move) {
        if (page() == null) return false;
        List<DocumentPage.Block> blocks = page().blocks();
        boolean reverse = move == Move.PREVIOUS || move == Move.PREVIOUS_SECTION;
        int step = reverse ? -1 : 1;
        for (int index = blockIndex + step; index >= 0 && index < blocks.size(); index += step) {
            DocumentPage.Block block = blocks.get(index);
            boolean matches = switch (move) {
                case NEXT_SECTION, PREVIOUS_SECTION -> block.heading();
                case SKIP_VISUAL -> !block.visual() && block.kind() != DocumentPage.Kind.CAPTION;
                default -> true;
            };
            if (matches) {
                blockIndex = index;
                return true;
            }
        }
        if (reverse && blockIndex >= 0) {
            overview();
            return true;
        }
        return false;
    }

    DocumentPage.Block findSection(String input) {
        if (page() == null) return null;
        String needle = DocumentPage.searchable(input);
        if (needle.isEmpty()) return null;
        List<DocumentPage.Block> blocks = page().blocks();
        int match = -1;
        for (int i = 0; i < blocks.size(); i++) {
            DocumentPage.Block block = blocks.get(i);
            if (block.heading() && block.readable()
                    && DocumentPage.searchable(block.literal()).contains(needle)) {
                if (match != -1) return null;
                match = i;
            }
        }
        if (match < 0) return null;
        blockIndex = match;
        return block();
    }

    record Evidence(int page, DocumentPage.Block block) {}

    Evidence findEvidence(String question, boolean allPages) {
        String query = DocumentPage.searchable(question);
        Set<String> words = tokens(query);
        DocumentPage.Kind kind = requestedKind(query);
        Evidence best = null;
        int score = 0;
        boolean tied = false;
        for (int i = 0; i < pages.size(); i++) {
            if (!allPages && i != pageIndex) continue;
            for (DocumentPage.Block block : pages.get(i).blocks()) {
                if (!block.readable() || (kind != null && block.kind() != kind)) continue;
                Set<String> text = tokens(DocumentPage.searchable(block.literal()));
                text.retainAll(words);
                int match = text.size() + (kind == null ? 0 : 1);
                if (match > score) {
                    best = new Evidence(i + 1, block);
                    score = match;
                    tied = false;
                } else if (match == score && score > 0) {
                    tied = true;
                }
            }
        }
        return tied ? null : best;
    }

    private static Set<String> tokens(String value) {
        Set<String> result = new HashSet<>();
        for (String word : value.split(" ")) {
            if (word.length() > 1 && !STOP_WORDS.contains(word)) result.add(word);
        }
        return result;
    }

    private static final Set<String> STOP_WORDS = Set.of("the", "what", "where", "is", "about",
            "does", "page", "pages", "say", "show", "all", "find", "was", "are", "can", "how",
            "في", "عن", "هذه", "كل", "ما", "ماذا", "اين", "الصفحة", "الصفحات", "هو", "هي", "تقول");

    private static DocumentPage.Kind requestedKind(String value) {
        if (value.matches(".*(?:formula|equation|معادلة|المعادلة).*")) return DocumentPage.Kind.EQUATION;
        if (value.matches(".*(?:reaction|التفاعل|تفاعل).*")) return DocumentPage.Kind.REACTION;
        if (value.matches(".*(?:table|الجدول).*")) return DocumentPage.Kind.TABLE;
        if (value.matches(".*(?:graph|chart|الرسم البياني).*")) return DocumentPage.Kind.GRAPH;
        return null;
    }
}
