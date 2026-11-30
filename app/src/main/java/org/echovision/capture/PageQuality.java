package org.echovision.capture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDouble;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

final class PageQuality {
    private static final int ANALYSIS_EDGE = 480;

    record Result(Guidance guidance, double[] corners) {}

    Result inspect(Mat gray) {
        Mat frame = new Mat();
        try {
            double scale = Math.min(1, ANALYSIS_EDGE / (double) Math.max(gray.rows(), gray.cols()));
            Imgproc.resize(gray, frame, new Size(), scale, scale, Imgproc.INTER_AREA);
            Point[] quad = findPage(frame);
            if (quad == null) {
                return new Result(Core.mean(frame).val[0] < 48
                        ? Guidance.LOW_LIGHT : Guidance.FIND_PAGE, null);
            }
            Guidance framing = framing(quad, frame.cols(), frame.rows());
            if (framing != Guidance.READY) {
                return new Result(framing, null);
            }

            Mat sample = warp(frame, quad, 300);
            try {
                Guidance quality = inspectInterior(sample);
                double[] corners = new double[8];
                for (int i = 0; i < quad.length; i++) {
                    corners[2 * i] = quad[i].x / frame.cols();
                    corners[2 * i + 1] = quad[i].y / frame.rows();
                }
                return new Result(quality, quality == Guidance.READY ? corners : null);
            } finally {
                sample.release();
            }
        } finally {
            frame.release();
        }
    }

    static Mat rectify(Mat image, double[] corners) {
        Point[] quad = new Point[4];
        for (int i = 0; i < quad.length; i++) {
            quad[i] = new Point(corners[2 * i] * image.cols(), corners[2 * i + 1] * image.rows());
        }
        return warp(image, quad, Math.max(image.cols(), image.rows()));
    }

    private static Point[] findPage(Mat frame) {
        Mat edges = new Mat();
        Mat hierarchy = new Mat();
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(5, 5));
        MatOfPoint2f curve = new MatOfPoint2f();
        MatOfPoint2f candidate = new MatOfPoint2f();
        MatOfPoint polygon = new MatOfPoint();
        List<MatOfPoint> contours = new ArrayList<>();
        try {
            Imgproc.GaussianBlur(frame, edges, new Size(5, 5), 0);
            Imgproc.Canny(edges, edges, 28, 85);
            Imgproc.morphologyEx(edges, edges, Imgproc.MORPH_CLOSE, kernel);
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST,
                    Imgproc.CHAIN_APPROX_SIMPLE);
            double largest = frame.total() * 0.08;
            Point[] best = null;
            for (MatOfPoint contour : contours) {
                if (Imgproc.contourArea(contour) <= largest) {
                    continue;
                }
                curve.fromArray(contour.toArray());
                Imgproc.approxPolyDP(curve, candidate, Imgproc.arcLength(curve, true) * 0.024, true);
                Point[] points = candidate.toArray();
                if (points.length == 4) {
                    polygon.fromArray(points);
                    double area = Imgproc.contourArea(polygon);
                    if (area > largest && Imgproc.isContourConvex(polygon)) {
                        largest = area;
                        best = order(points);
                    }
                }
            }
            return best;
        } finally {
            contours.forEach(Mat::release);
            polygon.release();
            candidate.release();
            curve.release();
            kernel.release();
            hierarchy.release();
            edges.release();
        }
    }

    private static Point[] order(Point[] points) {
        Point center = center(points);
        Arrays.sort(points, Comparator.comparingDouble(
                point -> Math.atan2(point.y - center.y, point.x - center.x)));
        int first = 0;
        for (int i = 1; i < points.length; i++) {
            if (points[i].x + points[i].y < points[first].x + points[first].y) {
                first = i;
            }
        }
        return new Point[]{points[first], points[(first + 1) % 4],
                points[(first + 2) % 4], points[(first + 3) % 4]};
    }

    private static Guidance framing(Point[] quad, int width, int height) {
        Point center = center(quad);
        double x = center.x / width;
        double y = center.y / height;
        if (x < 0.42) return Guidance.MOVE_LEFT;
        if (x > 0.58) return Guidance.MOVE_RIGHT;
        if (y < 0.41) return Guidance.MOVE_UP;
        if (y > 0.59) return Guidance.MOVE_DOWN;

        double twiceArea = 0;
        double[] sides = new double[4];
        for (int i = 0; i < 4; i++) {
            Point a = quad[i];
            Point b = quad[(i + 1) % 4];
            if (a.x < width * 0.025 || a.x > width * 0.975
                    || a.y < height * 0.025 || a.y > height * 0.975) {
                return Guidance.TOO_CLOSE;
            }
            twiceArea += a.x * b.y - a.y * b.x;
            sides[i] = distance(a, b);
        }
        if (Math.abs(twiceArea) / (2.0 * width * height) < 0.28) {
            return Guidance.TOO_FAR;
        }
        for (int i = 0; i < 4; i++) {
            Point corner = quad[i];
            Point previous = quad[(i + 3) % 4];
            Point next = quad[(i + 1) % 4];
            double dot = (previous.x - corner.x) * (next.x - corner.x)
                    + (previous.y - corner.y) * (next.y - corner.y);
            double cosine = dot / (sides[(i + 3) % 4] * sides[i]);
            if (Math.abs(cosine) > 0.35 || sides[i] / sides[(i + 2) % 4] > 1.5) {
                return Guidance.KEEP_LEVEL;
            }
        }
        return Guidance.READY;
    }

    private static Guidance inspectInterior(Mat page) {
        int x = page.cols() / 12;
        int y = page.rows() / 12;
        Mat interior = page.submat(y, page.rows() - y, x, page.cols() - x);
        Mat laplacian = new Mat();
        MatOfDouble mean = new MatOfDouble();
        MatOfDouble deviation = new MatOfDouble();
        try {
            double brightness = Core.mean(interior).val[0];
            if (brightness < 82) return Guidance.LOW_LIGHT;
            if (brightness < 238 && hasBrightPatch(interior, brightness)) {
                return Guidance.POSSIBLE_GLARE;
            }
            Imgproc.Laplacian(interior, laplacian, CvType.CV_32F);
            Core.meanStdDev(laplacian, mean, deviation);
            double spread = deviation.toArray()[0];
            return spread * spread < 32 ? Guidance.HOLD_STEADY : Guidance.READY;
        } finally {
            deviation.release();
            mean.release();
            laplacian.release();
            interior.release();
        }
    }

    private static boolean hasBrightPatch(Mat image, double brightness) {
        int stepX = image.cols() / 4;
        int stepY = image.rows() / 4;
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                Mat tile = image.submat(row * stepY, (row + 1) * stepY,
                        col * stepX, (col + 1) * stepX);
                double tileBrightness = Core.mean(tile).val[0];
                tile.release();
                if (tileBrightness > 250 && tileBrightness - brightness > 34) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Mat warp(Mat image, Point[] corners, int maxEdge) {
        double width = Math.max(distance(corners[0], corners[1]), distance(corners[2], corners[3]));
        double height = Math.max(distance(corners[0], corners[3]), distance(corners[1], corners[2]));
        double scale = Math.min(1, maxEdge / Math.max(width, height));
        int outputWidth = Math.max(2, (int) Math.round(width * scale));
        int outputHeight = Math.max(2, (int) Math.round(height * scale));
        MatOfPoint2f source = new MatOfPoint2f(corners);
        MatOfPoint2f target = new MatOfPoint2f(new Point(0, 0), new Point(outputWidth - 1, 0),
                new Point(outputWidth - 1, outputHeight - 1), new Point(0, outputHeight - 1));
        Mat transform = Imgproc.getPerspectiveTransform(source, target);
        Mat result = new Mat();
        try {
            Imgproc.warpPerspective(image, result, transform, new Size(outputWidth, outputHeight));
            return result;
        } catch (RuntimeException exception) {
            result.release();
            throw exception;
        } finally {
            transform.release();
            target.release();
            source.release();
        }
    }

    private static double distance(Point a, Point b) {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }

    private static Point center(Point[] points) {
        double x = 0;
        double y = 0;
        for (Point point : points) {
            x += point.x;
            y += point.y;
        }
        return new Point(x / points.length, y / points.length);
    }
}
