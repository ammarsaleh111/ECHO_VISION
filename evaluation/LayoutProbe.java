package org.echovision.capture;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import javax.imageio.ImageIO;

public final class LayoutProbe {
    private static final class Row {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right;
        int bottom;
        float summed;
        final List<String> words = new ArrayList<>();
        final List<DocumentPage.Line> geometry = new ArrayList<>();
    }

    public static void main(String[] args) throws Exception {
        int width = Integer.parseInt(args[0]);
        int height = Integer.parseInt(args[1]);
        var rows = new LinkedHashMap<String, Row>();
        var fallbackRows = new LinkedHashMap<String, Row>();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            var current = rows;
            for (String line; (line = input.readLine()) != null; ) {
                if ("---ECHO-SINGLE-BLOCK---".equals(line)) {
                    current = fallbackRows;
                    continue;
                }
                String[] fields = line.split("\t", 12);
                if (fields.length != 12 || !"5".equals(fields[0]) || fields[11].isBlank()) continue;
                String id = String.join(".", fields[1], fields[2], fields[3], fields[4]);
                Row row = current.computeIfAbsent(id, ignored -> new Row());
                int x = Integer.parseInt(fields[6]);
                int y = Integer.parseInt(fields[7]);
                row.left = Math.min(row.left, x);
                row.top = Math.min(row.top, y);
                row.right = Math.max(row.right, x + Integer.parseInt(fields[8]));
                row.bottom = Math.max(row.bottom, y + Integer.parseInt(fields[9]));
                float confidence = Float.parseFloat(fields[10]);
                row.summed += confidence;
                row.words.add(fields[11]);
                var bounds = new DocumentPage.Box(x / (double) width, y / (double) height,
                        (x + Integer.parseInt(fields[8])) / (double) width,
                        (y + Integer.parseInt(fields[9])) / (double) height);
                row.geometry.add(new DocumentPage.Line(fields[11], bounds, confidence));
            }
        }
        List<DocumentPage.Line> lines = lines(rows, width, height);
        List<DocumentPage.Line> alternate = lines(fallbackRows, width, height);
        double confidence = confidence(rows);
        boolean fallback = DocumentPage.mayNeedSingleBlockPass(lines, confidence);
        if (fallback && DocumentPage.preferSingleBlockPass(lines, alternate, confidence,
                confidence(fallbackRows))) lines = alternate;
        System.out.println(fallback ? "SECOND_PASS" : "FIRST_PASS");

        BufferedImage source = ImageIO.read(new File(args[2]));
        double scale = 480.0 / Math.max(width, height);
        int w = (int) (width * scale);
        int h = (int) (height * scale);
        BufferedImage sample = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sample.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, w, h, null);
        } finally {
            graphics.dispose();
        }
        ChartGeometry.Detection chart = ChartGeometry.detect(
                sample.getRGB(0, 0, w, h, null, 0, w), w, h);
        System.out.println("CHART\t" + (chart == null ? "NONE" : chart.trend()));

        for (var block : DocumentPage.fromLines(lines).blocks()) {
            String literal = Base64.getEncoder().encodeToString(block.literal().getBytes(StandardCharsets.UTF_8));
            System.out.println(block.kind() + "\t" + block.readable() + "\t" + literal);
        }
    }
    private static double confidence(LinkedHashMap<String, Row> rows) {
        double score = 0;
        int count = 0;
        for (Row row : rows.values()) {
            score += row.summed;
            count += row.words.size();
        }
        return count == 0 ? 0 : score / count;
    }

    private static List<DocumentPage.Line> lines(LinkedHashMap<String, Row> rows, int width, int height) {
        List<DocumentPage.Line> lines = new ArrayList<>();
        for (Row row : rows.values()) {
            var box = new DocumentPage.Box(row.left / (double) width, row.top / (double) height,
                    row.right / (double) width, row.bottom / (double) height);
            lines.add(new DocumentPage.Line(String.join(" ", row.words), box,
                    row.summed / row.words.size()));
        }
        List<DocumentPage.Line> words = rows.values().stream().flatMap(row -> row.geometry.stream()).toList();
        return DocumentPage.splitJoinedColumns(lines, words);
    }
}
