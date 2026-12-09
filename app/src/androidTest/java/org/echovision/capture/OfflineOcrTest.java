package org.echovision.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;

import java.util.List;

@RunWith(AndroidJUnit4.class)
public class OfflineOcrTest {
    @Test
    public void readsBundledEnglishAndArabicModelsOnAndroid() throws Exception {
        assertTrue(OpenCVLoader.initLocal());
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineOcr reader = new OfflineOcr(context);
        Bitmap english = page("Waves and motion", "Wave speed measures distance.",
                "The wave travels along the spring.");
        Bitmap arabic = page("انتقال الحرارة", "تنتقل الحرارة من الجسم الساخن.",
                "المعادن موصلات جيدة للحرارة.");
        try {
            DocumentPage first = reader.read(english, false);
            assertTrue(first.blocks().stream().anyMatch(block ->
                    block.readable() && block.literal().toLowerCase(java.util.Locale.ROOT).contains("wave")));
            DocumentPage second = reader.read(arabic, true);
            assertTrue(second.rtl());
            assertTrue(second.blocks().stream().anyMatch(block ->
                    DocumentPage.searchable(block.literal()).contains("الحرارة")));
        } finally {
            reader.close();
            english.recycle();
            arabic.recycle();
        }
    }

    @Test
    public void keepsSymbolEvidenceWithAnEquationFromNativeOcr() throws Exception {
        assertTrue(OpenCVLoader.initLocal());
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineOcr reader = new OfflineOcr(context);
        Bitmap image = page("Practice problems", "Read the value shown below.", "p = 12.5 + n");
        try {
            var blocks = reader.read(image, false).blocks();
            var equation = blocks.stream().filter(DocumentPage.Block::notation).findFirst().orElseThrow();
            assertEquals("p=12.5+n", equation.literal().replace(" ", ""));
            assertTrue(equation.symbols().available());
            assertEquals(8, equation.symbols().confidence().size());
        } finally {
            reader.close();
            image.recycle();
        }
    }

    @Test
    public void assignsNativeGridCellsToTheirHeaders() {
        assertTrue(OpenCVLoader.initLocal());
        Bitmap bitmap = Bitmap.createBitmap(900, 740, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE);
        Canvas canvas = new Canvas(bitmap);
        Paint line = new Paint();
        line.setColor(Color.BLACK);
        line.setStrokeWidth(6);
        for (int y : new int[]{240, 340, 440}) canvas.drawLine(100, y, 790, y, line);
        for (int x : new int[]{100, 430, 790}) canvas.drawLine(x, 240, x, 440, line);
        try {
            List<GridTables.Table> tables = GridTables.detect(bitmap, List.of(
                    word("Time", .15, .36), word("Distance", .53, .36),
                    word("2", .15, .50), word("4", .53, .50)), false);
            assertEquals(1, tables.size());
            assertEquals(List.of(List.of("Time", "Distance"), List.of("2", "4")),
                    tables.get(0).rows());
        } finally {
            bitmap.recycle();
        }
    }

    private static DocumentPage.Line word(String name, double x, double y) {
        return new DocumentPage.Line(name, new DocumentPage.Box(x, y, x + .07, y + .03), 98);
    }

    private static Bitmap page(String first, String second, String third) {
        Bitmap image = Bitmap.createBitmap(1300, 1000, Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.WHITE);
        Canvas canvas = new Canvas(image);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.BLACK);
        text.setTextSize(69);
        canvas.drawText(first, 80, 180, text);
        text.setTextSize(56);
        canvas.drawText(second, 80, 340, text);
        canvas.drawText(third, 80, 500, text);
        return image;
    }
}
