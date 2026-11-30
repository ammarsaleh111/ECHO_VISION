package org.echovision.capture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ChartGeometry {
    enum Trend { RISING, FALLING, LEVEL }
    record Detection(DocumentPage.Box area, Trend trend) {}

    private ChartGeometry() {}

    // A deliberately narrow detector for a single coloured trace with visible Cartesian axes.
    static Detection detect(int[] pixels, int width, int height) {
        if (width < 80 || height < 80) return null;
        Detection best = null;
        int bestArea = 0;
        for (int y = height / 5; y < height * .95; y++) {
            int x = width / 30;
            while (x < width * .96) {
                if (!dark(pixels[y * width + x])) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < width && dark(pixels[y * width + x])) x++;
                int span = x - start;
                if (span < width * .24) continue;
                int top = findVertical(pixels, width, start, y);
                int vertical = y - top;
                if (vertical < height * .13 || span * vertical <= bestArea) continue;
                Trend trend = traceTrend(pixels, width, start, x, top, y);
                if (trend == null) continue;
                var area = new DocumentPage.Box(start / (double) width, top / (double) height,
                        x / (double) width, (y + 1) / (double) height);
                best = new Detection(area, trend);
                bestArea = span * vertical;
            }
        }
        return best;
    }

    private static int findVertical(int[] pixels, int width, int x, int bottom) {
        int best = bottom;
        for (int column = Math.max(0, x - 4); column <= Math.min(width - 1, x + 4); column++) {
            int top = bottom;
            while (top > 0 && dark(pixels[(top - 1) * width + column])) top--;
            best = Math.min(best, top);
        }
        return best;
    }

    private static Trend traceTrend(int[] pixels, int width, int left, int right, int top, int bottom) {
        int span = right - left;
        int inside = bottom - top;
        int[] hueCounts = new int[12];
        List<int[]> samples = new ArrayList<>();
        for (int x = left + span / 14; x < right - span / 24; x++) {
            int count = 0;
            int sum = 0;
            int hue = -1;
            for (int y = top + inside / 20; y < bottom - inside / 20; y++) {
                int color = colorBucket(pixels[y * width + x]);
                if (color >= 0) {
                    hueCounts[color]++;
                    count++;
                    sum += y;
                    if (hue == -1) hue = color;
                }
            }
            if (count > 0 && count < Math.max(6, inside * .12)) {
                samples.add(new int[]{x, sum / count, hue});
            }
        }
        int predominant = 0;
        for (int i = 1; i < hueCounts.length; i++) {
            if (hueCounts[i] > hueCounts[predominant]) predominant = i;
        }
        final int dominant = predominant;
        samples.removeIf(sample -> sample[2] != dominant);
        int total = Arrays.stream(hueCounts).sum();
        if (samples.size() < span * .28 || total == 0
                || hueCounts[dominant] < total * .80) return null;
        int first = samples.get(0)[0];
        int last = samples.get(samples.size() - 1)[0];
        if (last - first < span * .36 || samples.size() < (last - first) * .68) return null;

        int band = Math.max(1, samples.size() / 6);
        int start = medianY(samples.subList(0, band));
        int end = medianY(samples.subList(samples.size() - band, samples.size()));
        int difference = end - start;
        int exceptions = 0;
        for (int[] point : samples) {
            double predicted = start + difference * ((point[0] - first) / (double) (last - first));
            if (Math.abs(point[1] - predicted) > inside * .15) exceptions++;
        }
        if (exceptions > samples.size() * .18) return null;
        if (difference < -inside * .10) return Trend.RISING;
        if (difference > inside * .10) return Trend.FALLING;
        return Math.abs(difference) < inside * .035 ? Trend.LEVEL : null;
    }

    private static int medianY(List<int[]> samples) {
        int[] heights = samples.stream().mapToInt(sample -> sample[1]).sorted().toArray();
        return heights[heights.length / 2];
    }

    private static boolean dark(int pixel) {
        return ((pixel >>> 16) & 255) < 100 && ((pixel >>> 8) & 255) < 100 && (pixel & 255) < 100;
    }

    private static int colorBucket(int pixel) {
        int red = (pixel >>> 16) & 255;
        int green = (pixel >>> 8) & 255;
        int blue = pixel & 255;
        int max = Math.max(red, Math.max(green, blue));
        int min = Math.min(red, Math.min(green, blue));
        if (max < 70 || min > 200 || max - min < 55) return -1;
        double range = max - min;
        double hue;
        if (max == red) hue = (green - blue) / range;
        else if (max == green) hue = 2 + (blue - red) / range;
        else hue = 4 + (red - green) / range;
        if (hue < 0) hue += 6;
        return (int) (hue * 2) % 12;
    }
}
