package org.echovision.capture;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;

import androidx.exifinterface.media.ExifInterface;

import java.io.IOException;
import java.io.InputStream;

final class PhotoImport {
    private static final int MAX_EDGE = 2400;

    private PhotoImport() {}

    static Bitmap read(ContentResolver resolver, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri),
                    (decoder, info, source) -> {
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                        int width = info.getSize().getWidth();
                        int height = info.getSize().getHeight();
                        double scale = Math.min(1, MAX_EDGE / (double) Math.max(width, height));
                        decoder.setTargetSize(Math.max(1, (int) (width * scale)),
                                Math.max(1, (int) (height * scale)));
                    });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = stream(resolver, uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        options.inJustDecodeBounds = false;
        int edge = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        if (edge < 1) throw new IOException("Invalid image size");
        while (edge / options.inSampleSize > MAX_EDGE) options.inSampleSize *= 2;
        int rotation;
        boolean mirrored;
        try (InputStream input = stream(resolver, uri)) {
            ExifInterface orientation = new ExifInterface(input);
            rotation = orientation.getRotationDegrees();
            mirrored = orientation.isFlipped();
        }
        try (InputStream input = stream(resolver, uri)) {
            Bitmap source = BitmapFactory.decodeStream(input, null, options);
            if (source == null) throw new IOException("Could not decode image");
            try {
                Matrix transform = new Matrix();
                if (mirrored) transform.postScale(-1, 1);
                transform.postRotate(rotation);
                Bitmap upright = Bitmap.createBitmap(source, 0, 0,
                        source.getWidth(), source.getHeight(), transform, true);
                if (upright != source) source.recycle();
                return upright;
            } catch (RuntimeException failure) {
                source.recycle();
                throw failure;
            }
        }
    }

    private static InputStream stream(ContentResolver resolver, Uri uri) throws IOException {
        InputStream stream = resolver.openInputStream(uri);
        if (stream == null) throw new IOException("Could not open image");
        return stream;
    }
}
