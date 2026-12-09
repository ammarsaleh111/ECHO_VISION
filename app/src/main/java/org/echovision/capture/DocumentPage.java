package org.echovision.capture;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

record DocumentPage(boolean rtl, List<Block> blocks) {
    enum Kind { TITLE, HEADING, TEXT, LIST, TABLE, EQUATION, REACTION, FIGURE, GRAPH, DIAGRAM,
        CAPTION, SIDEBAR, FOOTNOTE, PAGE_NUMBER }

    record Box(double left, double top, double right, double bottom) {
        double height() { return bottom - top; }
        double centerY() { return (top + bottom) / 2; }
    }

    record Line(String text, Box box, float confidence, Notation.Evidence symbols) {
        Line(String text, Box box, float confidence) {
            this(text, box, confidence, Notation.Evidence.UNAVAILABLE);
        }
    }

    record Block(int id, Kind kind, String literal, Box box, float confidence, String language,
                 int anchor, List<List<String>> cells, Notation.Evidence symbols) {
        Block(int id, Kind kind, String literal, Box box, float confidence, String language,
                int anchor, List<List<String>> cells) {
            this(id, kind, literal, box, confidence, language, anchor, cells, Notation.Evidence.UNAVAILABLE);
        }

        boolean notation() { return kind == Kind.EQUATION || kind == Kind.REACTION; }
        boolean readable() {
            float threshold = notation() ? 85 : 60;
            return confidence >= threshold && !literal.trim().isEmpty();
        }
        boolean visual() { return kind == Kind.FIGURE || kind == Kind.GRAPH || kind == Kind.DIAGRAM; }
        boolean heading() { return kind == Kind.TITLE || kind == Kind.HEADING; }
    }

    private static final Pattern LIST = Pattern.compile("^(?:[•●▪-]|\\p{Nd}{1,2}[.)-])\\s+.+");
    private static final Pattern CAPTION = Pattern.compile(
            "^(figure|fig\\.?|graph|chart|diagram|table|الشكل|شكل|الرسم|رسم|الجدول|جدول)(?:\\s|[:.]).*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REACTION = Pattern.compile(
            ".*[A-Z].*(?:→|⇌|⟶|->|⇄).*?[A-Z].*");
    private static final Pattern EQUATION = Pattern.compile(
            "[\\p{L}\\p{Nd}₀-₉⁰-⁹₊₋⁺⁻=≈≠≤≥<>+−±×÷√*/^().,٫،·²³%\\s-]{3,100}");

    static DocumentPage fromLines(List<Line> source) {
        List<Line> lines = new ArrayList<>();
        for (Line line : source) {
            if (!line.text().trim().isEmpty() && lines.size() < 300) lines.add(line);
        }
        if (lines.isEmpty()) return new DocumentPage(false, List.of());

        String combined = String.join(" ", lines.stream().map(Line::text).collect(java.util.stream.Collectors.toList()));
        boolean rtl = languageOf(combined).equals("ar");
        double[] heights = lines.stream().mapToDouble(line -> line.box().height()).sorted().toArray();
        double median = heights[heights.length / 2];
        List<Line> ordered = order(lines, rtl);
        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            Line line = ordered.get(i);
            Kind kind = classify(line, i == 0, median);
            if (kind == Kind.TEXT && i + 1 < ordered.size()) {
                List<List<String>> row = tableCells(line.text());
                List<List<String>> nextRow = tableCells(ordered.get(i + 1).text());
                if (!row.isEmpty() && !nextRow.isEmpty() && row.get(0).size() == nextRow.get(0).size()) {
                    kind = Kind.TABLE;
                }
            }
            List<List<String>> cells = kind == Kind.TABLE ? tableCells(line.text()) : List.of();
            if (kind == Kind.TABLE && i + 1 < ordered.size()) {
                List<List<String>> grouped = new ArrayList<>(cells);
                Box bounds = line.box();
                float confidence = line.confidence();
                StringBuilder literal = new StringBuilder(line.text());
                while (i + 1 < ordered.size()) {
                    Line next = ordered.get(i + 1);
                    List<List<String>> nextCells = tableCells(next.text());
                    if (nextCells.isEmpty() || nextCells.get(0).size() != cells.get(0).size()
                            || next.box().top() - bounds.bottom() > median * 2.5) break;
                    i++;
                    grouped.add(nextCells.get(0));
                    literal.append('\n').append(next.text());
                    confidence = Math.min(confidence, next.confidence());
                    bounds = new Box(Math.min(bounds.left(), next.box().left()), bounds.top(),
                            Math.max(bounds.right(), next.box().right()), next.box().bottom());
                }
                line = new Line(literal.toString(), bounds, confidence);
                cells = List.copyOf(grouped);
            }
            int anchor = (kind == Kind.FOOTNOTE || kind == Kind.SIDEBAR) && !blocks.isEmpty()
                    ? blocks.get(blocks.size() - 1).id() : 0;
            blocks.add(new Block(blocks.size() + 1, kind, line.text(), line.box(), line.confidence(),
                    languageOf(line.text()), anchor, cells, line.symbols()));
        }
        return new DocumentPage(rtl, List.copyOf(blocks));
    }

    static String languageOf(String value) {
        long arabic = value.codePoints().filter(c -> Character.UnicodeScript.of(c)
                == Character.UnicodeScript.ARABIC && Character.isLetter(c)).count();
        long latin = value.codePoints().filter(c -> Character.UnicodeScript.of(c)
                == Character.UnicodeScript.LATIN && Character.isLetter(c)).count();
        return arabic > 0 && arabic >= latin ? "ar" : "en";
    }

    static String searchable(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFKC)
                .replaceAll("\\p{M}|ـ", "").replaceAll("[أإآٱ]", "ا")
                .replace('ى', 'ي').replaceAll("[^\\p{L}\\p{Nd}]+", " ").trim();
    }

    private static Kind classify(Line line, boolean first, double median) {
        String text = line.text();
        Box box = line.box();
        if (CAPTION.matcher(text).matches()) return Kind.CAPTION;
        if (text.startsWith("|") && text.endsWith("|") && !tableCells(text).isEmpty()) return Kind.TABLE;
        Kind notation = notationKind(text);
        if (notation != null) return notation;
        if (box.top() > .84 && text.matches("\\p{Nd}{1,4}")) return Kind.PAGE_NUMBER;
        if (box.top() > .76 && box.height() < median * .83
                && text.matches("^[*†‡\\p{Nd}].*")) return Kind.FOOTNOTE;
        if (text.matches("(?i)^(note|tip|ملاحظة|تنبيه)\\s*[:：].*")) return Kind.SIDEBAR;
        if (LIST.matcher(text).matches()) return Kind.LIST;
        if (text.length() <= 100 && box.height() > median * (first && box.top() < .19 ? 1.10 : 1.22)) {
            return first ? Kind.TITLE : Kind.HEADING;
        }
        return Kind.TEXT;
    }

    static Kind notationKind(String text) {
        if (text.length() > 120) return null;
        if (REACTION.matcher(text).matches()) return Kind.REACTION;
        return text.contains("=") && EQUATION.matcher(text).matches() ? Kind.EQUATION : null;
    }

    private static List<List<String>> tableCells(String text) {
        if (!text.contains(" | ") || text.contains("[") || text.contains("]")) return List.of();
        String[] parts = text.trim().replaceAll("^\\||\\|$", "").split("\\|", -1);
        if (parts.length < 2 || parts.length > 10) return List.of();
        List<String> cells = new ArrayList<>();
        for (String part : parts) cells.add(part.trim());
        if (cells.stream().filter(cell -> !cell.isEmpty()).count() < 2) return List.of();
        return List.of(List.copyOf(cells));
    }

    static List<Line> splitJoinedColumns(List<Line> lines, List<Line> words) {
        List<List<Line>> splits = new ArrayList<>(lines.size());
        int splitCount = 0;
        for (Line line : lines) {
            Box region = line.box();
            if (region.left() >= .44 || region.right() <= .56) {
                splits.add(List.of(line));
                continue;
            }
            List<Line> left = new ArrayList<>();
            List<Line> right = new ArrayList<>();
            boolean inGutter = false;
            for (Line word : words) {
                Box box = word.box();
                if (box.centerY() < region.top() || box.centerY() > region.bottom()
                        || box.right() < region.left() - .01 || box.left() > region.right() + .01) continue;
                if (box.right() < .49) left.add(word);
                else if (box.left() > .51) right.add(word);
                else inGutter = true;
            }
            if (inGutter || left.size() < 2 || right.size() < 2) {
                splits.add(List.of(line));
                continue;
            }
            Line leftLine = joinWords(left);
            Line rightLine = joinWords(right);
            if (rightLine.box().left() - leftLine.box().right() < .070) {
                splits.add(List.of(line));
                continue;
            }
            splits.add(List.of(leftLine, rightLine));
            splitCount++;
        }
        if (splitCount < 3) return lines;
        List<Line> result = new ArrayList<>();
        for (List<Line> pair : splits) result.addAll(pair);
        return result;
    }

    private static Line joinWords(List<Line> words) {
        Box box = words.get(0).box();
        double confidence = 0;
        List<String> literal = new ArrayList<>();
        for (Line word : words) {
            Box next = word.box();
            box = new Box(Math.min(box.left(), next.left()), Math.min(box.top(), next.top()),
                    Math.max(box.right(), next.right()), Math.max(box.bottom(), next.bottom()));
            literal.add(word.text());
            confidence += word.confidence();
        }
        return new Line(String.join(" ", literal), box, (float) (confidence / words.size()));
    }

    static boolean mayNeedSingleBlockPass(List<Line> lines, double confidence) {
        return confidence < 84 && !hasTwoColumns(lines);
    }

    static boolean preferSingleBlockPass(List<Line> original, List<Line> alternate,
            double originalConfidence, double alternateConfidence) {
        int length = original.stream().mapToInt(line -> line.text().length()).sum();
        int otherLength = alternate.stream().mapToInt(line -> line.text().length()).sum();
        return otherLength > 0 && (length == 0 || (otherLength >= length * .65
                && alternateConfidence >= originalConfidence + 5));
    }

    private static boolean hasTwoColumns(List<Line> lines) {
        List<Line> left = lines.stream().filter(line -> line.box().right() <= .50)
                .collect(java.util.stream.Collectors.toList());
        List<Line> right = lines.stream().filter(line -> line.box().left() >= .50)
                .collect(java.util.stream.Collectors.toList());
        if (left.size() < 3 || right.size() < 3) return false;
        double topLeft = left.stream().mapToDouble(line -> line.box().top()).min().orElse(1);
        double endLeft = left.stream().mapToDouble(line -> line.box().bottom()).max().orElse(0);
        double topRight = right.stream().mapToDouble(line -> line.box().top()).min().orElse(1);
        double endRight = right.stream().mapToDouble(line -> line.box().bottom()).max().orElse(0);
        return endLeft > topRight && endRight > topLeft;
    }

    private static List<Line> order(List<Line> input, boolean rtl) {
        Comparator<Line> byTop = Comparator.comparingDouble(line -> line.box().centerY());
        Comparator<Line> bySide = Comparator.comparingDouble(line -> line.box().left());
        if (rtl) bySide = bySide.reversed();
        List<Line> sorted = new ArrayList<>(input);
        sorted.sort(byTop.thenComparing(bySide));
        if (!hasTwoColumns(sorted)) return sorted;

        List<Line> result = new ArrayList<>();
        List<Line> band = new ArrayList<>();
        for (Line line : sorted) {
            if (line.box().left() < .50 && line.box().right() > .50) {
                addBand(band, result, rtl);
                result.add(line);
            } else {
                band.add(line);
            }
        }
        addBand(band, result, rtl);
        return result;
    }

    private static void addBand(List<Line> band, List<Line> result, boolean rtl) {
        for (boolean left : new boolean[]{!rtl, rtl}) {
            for (Line line : band) {
                if ((line.box().right() <= .50) == left) result.add(line);
            }
        }
        band.clear();
    }
}
