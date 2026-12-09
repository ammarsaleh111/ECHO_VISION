package org.echovision.capture;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class Notation {
    record Glyph(String text, float confidence) {}
    record Evidence(List<Float> confidence, boolean embedded) {
        static final Evidence UNAVAILABLE = new Evidence(List.of(), false);
        static final Evidence EMBEDDED = new Evidence(List.of(), true);

        boolean available() { return embedded || !confidence.isEmpty(); }
    }

    private static final float REVIEW_THRESHOLD = 85;
    private static final String SUBSCRIPTS = "₀₁₂₃₄₅₆₇₈₉₊₋";
    private static final String SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻";

    private Notation() {}

    private static final Map<Integer, String> EN = Map.ofEntries(
            Map.entry((int) '=', "equals"), Map.entry((int) '+', "plus"),
            Map.entry((int) '-', "minus"), Map.entry((int) '−', "minus"),
            Map.entry((int) '/', "divided by"), Map.entry((int) '÷', "divided by"),
            Map.entry((int) '*', "times"), Map.entry((int) '×', "times"),
            Map.entry((int) '(', "open parenthesis"), Map.entry((int) ')', "close parenthesis"),
            Map.entry((int) '→', "yields"), Map.entry((int) '⇌', "in equilibrium with"),
            Map.entry((int) '^', "to the power of"), Map.entry((int) '√', "square root of"),
            Map.entry((int) '≈', "approximately equals"), Map.entry((int) '≠', "does not equal"),
            Map.entry((int) '<', "less than"), Map.entry((int) '>', "greater than"),
            Map.entry((int) '≤', "less than or equal to"), Map.entry((int) '≥', "greater than or equal to"),
            Map.entry((int) '±', "plus or minus"), Map.entry((int) '⟶', "right arrow"),
            Map.entry((int) '⇄', "opposing arrows"), Map.entry((int) '·', "centered dot"),
            Map.entry((int) '%', "percent"), Map.entry((int) '[', "open bracket"),
            Map.entry((int) ']', "close bracket"));

    private static final Map<Integer, String> AR = Map.ofEntries(
            Map.entry((int) '=', "يساوي"), Map.entry((int) '+', "زائد"),
            Map.entry((int) '-', "ناقص"), Map.entry((int) '−', "ناقص"),
            Map.entry((int) '/', "مقسوم على"), Map.entry((int) '÷', "مقسوم على"),
            Map.entry((int) '*', "في"), Map.entry((int) '×', "في"),
            Map.entry((int) '(', "فتح قوس"), Map.entry((int) ')', "إغلاق قوس"),
            Map.entry((int) '→', "ينتج"), Map.entry((int) '⇌', "في اتزان مع"),
            Map.entry((int) '^', "أس"), Map.entry((int) '√', "الجذر التربيعي لـ"),
            Map.entry((int) '≈', "يساوي تقريبًا"), Map.entry((int) '≠', "لا يساوي"),
            Map.entry((int) '<', "أقل من"), Map.entry((int) '>', "أكبر من"),
            Map.entry((int) '≤', "أقل من أو يساوي"), Map.entry((int) '≥', "أكبر من أو يساوي"),
            Map.entry((int) '±', "زائد أو ناقص"), Map.entry((int) '⟶', "سهم إلى اليمين"),
            Map.entry((int) '⇄', "سهمان متعاكسان"), Map.entry((int) '·', "نقطة وسطية"),
            Map.entry((int) '%', "بالمئة"), Map.entry((int) '[', "فتح قوس مربع"),
            Map.entry((int) ']', "إغلاق قوس مربع"));

    static Evidence align(String literal, List<Glyph> symbols) {
        var recognized = new StringBuilder();
        List<Float> scores = new ArrayList<>();
        for (Glyph symbol : symbols) {
            symbol.text().codePoints().filter(Notation::spokenGlyph).forEach(codePoint -> {
                recognized.appendCodePoint(codePoint);
                scores.add(symbol.confidence());
            });
        }
        StringBuilder expected = new StringBuilder();
        literal.codePoints().filter(Notation::spokenGlyph).forEach(expected::appendCodePoint);
        return expected.length() == 0 || !expected.toString().contentEquals(recognized)
                ? Evidence.UNAVAILABLE : new Evidence(List.copyOf(scores), false);
    }

    static String review(String literal, Evidence evidence, float lineConfidence, boolean arabic,
            boolean nameEverySymbol) {
        StringBuilder result = new StringBuilder();
        int glyph = 0;
        for (int index = 0; index < literal.length(); ) {
            int symbol = literal.codePointAt(index);
            int next = index + Character.charCount(symbol);
            if (!spokenGlyph(symbol)) {
                if (!nameEverySymbol) result.appendCodePoint(symbol);
                index = next;
                continue;
            }
            float confidence = glyph < evidence.confidence().size()
                    ? evidence.confidence().get(glyph) : lineConfidence;
            boolean ambiguousTimes = (symbol == 'x' || symbol == 'X') && index > 0 && next < literal.length()
                    && Character.isWhitespace(literal.codePointBefore(index))
                    && Character.isWhitespace(literal.codePointAt(next))
                    && betweenOperands(literal, index, next);
            boolean uncertain = !evidence.embedded()
                    && (!(confidence >= REVIEW_THRESHOLD) || ambiguousTimes);
            if (uncertain || nameEverySymbol) {
                if (nameEverySymbol && result.length() > 0) result.append(". ");
                if (uncertain) {
                    if (!nameEverySymbol) {
                        if (result.length() > 0 && !Character.isWhitespace(result.charAt(result.length() - 1))) {
                            result.append(' ');
                        }
                        result.append('[');
                    }
                    result.append(arabic ? "غير مؤكد: " : "Uncertain: ");
                }
                result.append(symbolName(symbol, arabic));
                if (uncertain && !nameEverySymbol) result.append("] ");
            } else {
                result.appendCodePoint(symbol);
            }
            glyph++;
            index = next;
        }
        return result.toString().trim();
    }

    private static boolean betweenOperands(String literal, int start, int end) {
        String before = literal.substring(0, start).trim();
        String after = literal.substring(end).trim();
        if (before.isEmpty() || after.isEmpty()) return false;
        int left = before.codePointBefore(before.length());
        int right = after.codePointAt(0);
        return (Character.isLetterOrDigit(left) || left == ')')
                && (Character.isLetterOrDigit(right) || right == '(');
    }

    private static boolean spokenGlyph(int codePoint) {
        return !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)
                && Character.getType(codePoint) != Character.FORMAT;
    }

    private static String symbolName(int symbol, boolean arabic) {
        String mapped = (arabic ? AR : EN).get(symbol);
        if (mapped != null) return mapped;
        if (symbol == '.' || symbol == '٫') return arabic ? "فاصلة عشرية" : "decimal point";
        if (symbol == ',' || symbol == '،') return arabic ? "فاصلة" : "comma";
        String literal = new String(Character.toChars(symbol));
        int subscript = SUBSCRIPTS.indexOf(symbol);
        int superscript = SUPERSCRIPTS.indexOf(symbol);
        if (subscript >= 0 || superscript >= 0) {
            int index = Math.max(subscript, superscript);
            String name = index < 10 ? Integer.toString(index)
                    : (arabic ? AR : EN).get(index == 10 ? (int) '+' : (int) '-');
            return (subscript >= 0 ? (arabic ? "رمز سفلي " : "subscript ")
                    : (arabic ? "رمز علوي " : "superscript ")) + name;
        }
        if (symbol >= 'A' && symbol <= 'Z') return (arabic ? "حرف كبير " : "capital ") + literal;
        if (symbol >= 'a' && symbol <= 'z') return (arabic ? "حرف صغير " : "lowercase ") + literal;
        return literal;
    }

    static String speak(String source, boolean arabic, boolean reaction) {
        Map<Integer, String> words = arabic ? AR : EN;
        String notation = source.replace("->", "→").replace("⟶", "→").replace("⇄", "⇌");
        StringBuilder spoken = new StringBuilder();
        for (int i = 0; i < notation.length(); ) {
            int symbol = notation.codePointAt(i);
            i += Character.charCount(symbol);
            String word = words.get(symbol);
            if (word != null) {
                spoken.append(' ').append(word).append(' ');
            } else if (symbol >= '₀' && symbol <= '₉') {
                spoken.append(arabic ? " رقم سفلي " : " subscript ").append(symbol - '₀').append(' ');
            } else if ("⁰¹²³⁴⁵⁶⁷⁸⁹".indexOf(symbol) >= 0) {
                spoken.append(arabic ? " أس " : " superscript ")
                        .append("⁰¹²³⁴⁵⁶⁷⁸⁹".indexOf(symbol)).append(' ');
            } else if (reaction && symbol >= 'A' && symbol <= 'Z') {
                spoken.append(arabic ? " حرف كبير " : " capital ").appendCodePoint(symbol).append(' ');
            } else if (reaction && symbol >= 'a' && symbol <= 'z') {
                spoken.append(arabic ? " حرف صغير " : " lowercase ").appendCodePoint(symbol).append(' ');
            } else {
                spoken.appendCodePoint(symbol);
            }
        }
        return spoken.toString().replaceAll("\\s+", " ").trim();
    }
}
