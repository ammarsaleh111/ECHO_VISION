package org.echovision.capture;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

final class LocalVisuals {
    private LocalVisuals() {}

    static DocumentPage addChart(Bitmap image, DocumentPage page, boolean arabic) {
        double scale = Math.min(1, 480.0 / Math.max(image.getWidth(), image.getHeight()));
        Bitmap sample = Bitmap.createScaledBitmap(image,
                Math.max(1, (int) (image.getWidth() * scale)),
                Math.max(1, (int) (image.getHeight() * scale)), true);
        ChartGeometry.Detection chart;
        try {
            int width = sample.getWidth();
            int height = sample.getHeight();
            int[] pixels = new int[width * height];
            sample.getPixels(pixels, 0, width, 0, 0, width, height);
            chart = ChartGeometry.detect(pixels, width, height);
        } finally {
            if (sample != image) sample.recycle();
        }
        if (chart == null) return page;
        String statement = switch (chart.trend()) {
            case RISING -> arabic ? "يبدو أن الخط يرتفع نحو اليمين."
                    : "The plotted line appears to rise toward the right.";
            case FALLING -> arabic ? "يبدو أن الخط ينخفض نحو اليمين."
                    : "The plotted line appears to fall toward the right.";
            case LEVEL -> arabic ? "يبدو أن الخط أفقي تقريبًا."
                    : "The plotted line appears approximately level.";
        };
        int id = page.blocks().stream().mapToInt(DocumentPage.Block::id).max().orElse(0) + 1;
        List<DocumentPage.Block> blocks = new ArrayList<>(page.blocks());
        int insertAt = blocks.size();
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).box().centerY() > chart.area().centerY()) {
                insertAt = i;
                break;
            }
        }
        int anchor = insertAt < blocks.size() && blocks.get(insertAt).kind() == DocumentPage.Kind.CAPTION
                ? blocks.get(insertAt).id() : 0;
        blocks.add(insertAt, new DocumentPage.Block(id, DocumentPage.Kind.GRAPH, statement,
                chart.area(), 60, arabic ? "ar" : "en", anchor, List.of()));
        return new DocumentPage(page.rtl(), List.copyOf(blocks));
    }
}
