package org.echovision.capture;

import java.util.Map;

final class Notation {
    private Notation() {}

    private static final Map<Integer, String> EN = Map.ofEntries(
            Map.entry((int) '=', "equals"), Map.entry((int) '+', "plus"),
            Map.entry((int) '-', "minus"), Map.entry((int) '−', "minus"),
            Map.entry((int) '/', "divided by"), Map.entry((int) '÷', "divided by"),
            Map.entry((int) '*', "times"), Map.entry((int) '×', "times"),
            Map.entry((int) '(', "open parenthesis"), Map.entry((int) ')', "close parenthesis"),
            Map.entry((int) '→', "yields"), Map.entry((int) '⇌', "in equilibrium with"),
            Map.entry((int) '^', "to the power of"), Map.entry((int) '√', "square root of"),
            Map.entry((int) '≈', "approximately equals"), Map.entry((int) '≠', "does not equal"));

    private static final Map<Integer, String> AR = Map.ofEntries(
            Map.entry((int) '=', "يساوي"), Map.entry((int) '+', "زائد"),
            Map.entry((int) '-', "ناقص"), Map.entry((int) '−', "ناقص"),
            Map.entry((int) '/', "مقسوم على"), Map.entry((int) '÷', "مقسوم على"),
            Map.entry((int) '*', "في"), Map.entry((int) '×', "في"),
            Map.entry((int) '(', "فتح قوس"), Map.entry((int) ')', "إغلاق قوس"),
            Map.entry((int) '→', "ينتج"), Map.entry((int) '⇌', "في اتزان مع"),
            Map.entry((int) '^', "أس"), Map.entry((int) '√', "الجذر التربيعي لـ"),
            Map.entry((int) '≈', "يساوي تقريبًا"), Map.entry((int) '≠', "لا يساوي"));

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
