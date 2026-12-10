package org.echovision.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

@RunWith(AndroidJUnit4.class)
public class PdfImportTest {
    @Test public void readsEmbeddedAndScannedPagesInFileOrderWithinTheSessionLimit() throws Exception {
        assertTrue(OpenCVLoader.initLocal());
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var source = File.createTempFile("test-study-pages-", ".pdf", context.getCacheDir());
        var ocr = new OfflineOcr(context);
        try {
            writeFixture(source);
            Uri uri = Uri.fromFile(source);
            var limited = PdfImport.read(context, uri, 1, ocr, false);
            assertEquals(1, limited.omitted());
            assertEquals(1, limited.pages().size());
            var digital = limited.pages().get(0).blocks();
            assertEquals("Digital worksheet", digital.get(0).literal());
            assertTrue(digital.stream().anyMatch(block -> block.symbols().embedded()
                    && DocumentPage.searchable(block.literal()).contains("انتقال الحرارة")));

            var imported = PdfImport.read(context, uri, 2, ocr, false);
            assertEquals(0, imported.omitted());
            assertEquals(2, imported.pages().size());
            assertTrue(imported.pages().get(0).blocks().stream().anyMatch(block ->
                    block.literal().contains("Digital worksheet")));
            var scanned = imported.pages().get(1).blocks().stream().filter(block ->
                    DocumentPage.searchable(block.literal()).contains("scanned worksheet"))
                    .findFirst().orElseThrow();
            assertFalse(scanned.symbols().embedded());
        } finally {
            ocr.close();
            Files.deleteIfExists(source.toPath());
        }
    }

    private static void writeFixture(File target) throws Exception {
        Bitmap scan = Bitmap.createBitmap(1000, 1250, Bitmap.Config.ARGB_8888);
        scan.eraseColor(Color.WHITE);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(Color.BLACK);
        PdfDocument document = new PdfDocument();
        try (var output = new FileOutputStream(target)) {
            PdfDocument.Page text = document.startPage(new PdfDocument.PageInfo.Builder(640, 800, 1).create());
            ink.setTextSize(32);
            text.getCanvas().drawText("Digital worksheet", 55, 110, ink);
            text.getCanvas().drawText("Distance is measured in meters.", 55, 180, ink);
            text.getCanvas().drawText("انتقال الحرارة", 400, 250, ink);
            document.finishPage(text);

            PdfDocument.Page raster = document.startPage(new PdfDocument.PageInfo.Builder(640, 800, 2).create());
            Canvas image = new Canvas(scan);
            ink.setTextSize(58);
            image.drawText("Scanned worksheet", 80, 180, ink);
            image.drawText("Water flows through a pipe.", 80, 330, ink);
            raster.getCanvas().drawBitmap(scan, null, new Rect(0, 0, 640, 800), null);
            document.finishPage(raster);
            document.writeTo(output);
        } finally {
            document.close();
            scan.recycle();
        }
    }
}
