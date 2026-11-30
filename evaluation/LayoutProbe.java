package org.echovision.capture;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;

public final class LayoutProbe {
    private static final class Row {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right;
        int bottom;
        float summed;
        final List<String> words = new ArrayList<>();
    }

    public static void main(String[] args) throws Exception {
        int width = Integer.parseInt(args[0]);
        int height = Integer.parseInt(args[1]);
        var rows = new LinkedHashMap<String, Row>();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null; ) {
                String[] fields = line.split("\t", 12);
                if (fields.length != 12 || !"5".equals(fields[0]) || fields[11].isBlank()) continue;
                String id = String.join(".", fields[1], fields[2], fields[3], fields[4]);
                Row row = rows.computeIfAbsent(id, ignored -> new Row());
                int x = Integer.parseInt(fields[6]);
                int y = Integer.parseInt(fields[7]);
                row.left = Math.min(row.left, x);
                row.top = Math.min(row.top, y);
                row.right = Math.max(row.right, x + Integer.parseInt(fields[8]));
                row.bottom = Math.max(row.bottom, y + Integer.parseInt(fields[9]));
                row.summed += Float.parseFloat(fields[10]);
                row.words.add(fields[11]);
            }
        }
        List<DocumentPage.Line> lines = new ArrayList<>();
        for (Row row : rows.values()) {
            var box = new DocumentPage.Box(row.left / (double) width, row.top / (double) height,
                    row.right / (double) width, row.bottom / (double) height);
            lines.add(new DocumentPage.Line(String.join(" ", row.words), box,
                    row.summed / row.words.size()));
        }
        for (var block : DocumentPage.fromLines(lines).blocks()) {
            String literal = Base64.getEncoder().encodeToString(block.literal().getBytes(StandardCharsets.UTF_8));
            System.out.println(block.kind() + "\t" + block.readable() + "\t" + literal);
        }
    }
}
