package org.echovision.capture;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;

import java.io.IOException;

import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;

record CapturedPhoto(Guidance guidance, Bitmap image) {
    private static final int MAX_DECODE_EDGE = 3200;

    static CapturedPhoto inspect(byte[] jpeg, int rotation, PageQuality quality) throws IOException {
        Bitmap bitmap = decodeUpright(jpeg, rotation);
        Mat color = new Mat();
        Mat gray = new Mat();
        try {
            Utils.bitmapToMat(bitmap, color);
            Imgproc.cvtColor(color, gray, Imgproc.COLOR_RGBA2GRAY);
            PageQuality.Result result = quality.inspect(gray);
            if (result.guidance() != Guidance.READY) {
                return new CapturedPhoto(result.guidance(), null);
            }
            gray.release();
            Mat corrected = PageQuality.rectify(color, result.corners());
            try {
                Bitmap page = Bitmap.createBitmap(corrected.cols(), corrected.rows(),
                        Bitmap.Config.ARGB_8888);
                Utils.matToBitmap(corrected, page);
                return new CapturedPhoto(Guidance.READY, page);
            } finally {
                corrected.release();
            }
        } finally {
            gray.release();
            color.release();
            bitmap.recycle();
        }
    }

    private static Bitmap decodeUpright(byte[] jpeg, int rotation) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
        int largestEdge = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (largestEdge / options.inSampleSize > MAX_DECODE_EDGE) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
        if (decoded == null) {
            throw new IOException("Camera image could not be decoded");
        }
        Matrix transform = new Matrix();
        transform.postRotate(rotation);
        try {
            Bitmap upright = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(),
                    decoded.getHeight(), transform, true);
            if (upright != decoded) {
                decoded.recycle();
            }
            return upright;
        } catch (RuntimeException exception) {
            decoded.recycle();
            throw exception;
        }
    }
}
