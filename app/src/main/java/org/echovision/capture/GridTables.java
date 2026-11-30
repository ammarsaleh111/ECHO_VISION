package org.echovision.capture;

import android.graphics.Bitmap;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

final class GridTables {
    record Table(DocumentPage.Box box, List<List<String>> rows, float confidence) {}
    static final String UNKNOWN = "\uFFFD";

    static List<Table> detect(Bitmap bitmap, List<DocumentPage.Line> words, boolean rtl) {
        Mat color = new Mat();
        Mat gray = new Mat();
        Mat horizontal = new Mat();
        Mat vertical = new Mat();
        Mat grid = new Mat();
        Mat hierarchy = new Mat();
        List<MatOfPoint> contours = new ArrayList<>();
        List<Table> tables = new ArrayList<>();
        try {
            Utils.bitmapToMat(bitmap, color);
            if (color.cols() > 1200) {
                Imgproc.resize(color, color, new Size(1200,
                        Math.round(1200.0 * color.rows() / color.cols())));
            }
            Imgproc.cvtColor(color, gray, Imgproc.COLOR_RGBA2GRAY);
            color.release();
            Imgproc.adaptiveThreshold(gray, gray, 255, Imgproc.ADAPTIVE_THRESH_MEAN_C,
                    Imgproc.THRESH_BINARY_INV, 31, 12);
            mask(gray, horizontal, Math.max(10, gray.cols() / 24), 1);
            mask(gray, vertical, 1, Math.max(10, gray.rows() / 52));
            Core.bitwise_or(horizontal, vertical, grid);
            Imgproc.findContours(grid, contours, hierarchy, Imgproc.RETR_EXTERNAL,
                    Imgproc.CHAIN_APPROX_SIMPLE);
            for (MatOfPoint contour : contours) {
                if (tables.size() >= 5) break;
                Rect rect = Imgproc.boundingRect(contour);
                if (rect.width <= gray.cols() * .20 || rect.height <= gray.rows() * .04) continue;
                List<Integer> rows = lines(horizontal, rect, true);
                List<Integer> columns = lines(vertical, rect, false);
                if (rows.size() < 3 || columns.size() < 3 || rows.size() > 16 || columns.size() > 9) {
                    continue;
                }
                if (rows.get(0) > 5 || rows.get(rows.size() - 1) < rect.height - 6
                        || columns.get(0) > 5 || columns.get(columns.size() - 1) < rect.width - 6) {
                    continue;
                }
                Table table = assign(rect, gray.cols(), gray.rows(), rows, columns, words, rtl);
                if (table != null) tables.add(table);
            }
            return tables;
        } finally {
            contours.forEach(Mat::release);
            hierarchy.release();
            grid.release();
            vertical.release();
            horizontal.release();
            gray.release();
            color.release();
        }
    }

    private static void mask(Mat image, Mat output, int width, int height) {
        Mat element = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(width, height));
        try {
            Imgproc.morphologyEx(image, output, Imgproc.MORPH_OPEN, element);
        } finally {
            element.release();
        }
    }

    private static List<Integer> lines(Mat mask, Rect region, boolean horizontal) {
        int count = horizontal ? region.height : region.width;
        int span = horizontal ? region.width : region.height;
        List<Integer> found = new ArrayList<>();
        int begin = -1;
        for (int i = 0; i <= count; i++) {
            boolean hasLine = false;
            if (i < count) {
                Mat line = horizontal
                        ? mask.submat(region.y + i, region.y + i + 1, region.x, region.x + span)
                        : mask.submat(region.y, region.y + span, region.x + i, region.x + i + 1);
                hasLine = Core.countNonZero(line) > span * .72;
                line.release();
            }
            if (hasLine && begin < 0) begin = i;
            if (!hasLine && begin >= 0) {
                found.add((begin + i - 1) / 2);
                begin = -1;
            }
        }
        return found;
    }

    private static Table assign(Rect region, int width, int height, List<Integer> rows,
            List<Integer> columns, List<DocumentPage.Line> words, boolean rtl) {
        List<List<String>> result = new ArrayList<>();
        int populated = 0;
        for (int row = 0; row + 1 < rows.size(); row++) {
            List<String> values = new ArrayList<>();
            for (int slot = 0; slot + 1 < columns.size(); slot++) {
                int col = rtl ? columns.size() - 2 - slot : slot;
                double left = (region.x + columns.get(col)) / (double) width;
                double right = (region.x + columns.get(col + 1)) / (double) width;
                double top = (region.y + rows.get(row)) / (double) height;
                double bottom = (region.y + rows.get(row + 1)) / (double) height;
                List<DocumentPage.Line> matching = new ArrayList<>();
                for (DocumentPage.Line word : words) {
                    var box = word.box();
                    double x = (box.left() + box.right()) / 2;
                    if (x > left && x < right && box.centerY() > top && box.centerY() < bottom) {
                        matching.add(word);
                    }
                }
                // Preserve the OCR engine's logical word order within a cell.
                if (!matching.isEmpty()) populated++;
                values.add(String.join(" ", matching.stream().map(word ->
                        word.confidence() >= 70 ? word.text() : UNKNOWN)
                        .collect(java.util.stream.Collectors.toList())));
            }
            result.add(List.copyOf(values));
        }
        if (populated < 3 || result.get(0).stream().noneMatch(value -> !value.isEmpty())) return null;
        var bounds = new DocumentPage.Box(region.x / (double) width, region.y / (double) height,
                (region.x + region.width) / (double) width,
                (region.y + region.height) / (double) height);
        return new Table(bounds, List.copyOf(result), 70);
    }
}
