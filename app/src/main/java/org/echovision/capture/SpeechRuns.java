package org.echovision.capture;

import java.util.ArrayList;
import java.util.List;

final class SpeechRuns {
    record Run(int start, int end, String language) {}

    private SpeechRuns() {}

    static List<Run> split(String text, String defaultLanguage) {
        if (text.isEmpty()) return List.of();
        List<Run> runs = new ArrayList<>();
        String current = null;
        int start = 0;
        for (int index = 0; index < text.length(); ) {
            int codePoint = text.codePointAt(index);
            String language = languageOf(codePoint);
            if (language != null && !language.equals(current)) {
                if (current != null) {
                    runs.add(new Run(start, index, current));
                    start = index;
                }
                current = language;
            }
            index += Character.charCount(codePoint);
        }
        runs.add(new Run(start, text.length(), current == null ? defaultLanguage : current));
        return runs;
    }

    private static String languageOf(int codePoint) {
        if (!Character.isLetter(codePoint)) return null;
        return switch (Character.UnicodeScript.of(codePoint)) {
            case ARABIC -> "ar";
            case LATIN -> "en";
            default -> null;
        };
    }
}
