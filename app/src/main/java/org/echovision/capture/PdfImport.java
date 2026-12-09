package org.echovision.capture;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class PdfImport {
    private static final int MAX_BYTES = 25 * 1024 * 1024;
    private static final int RENDER_EDGE = 1800;

    record Result(List<DocumentPage> pages, int omitted) {}

    private PdfImport() {}

    static Result read(Context context, Uri uri, int limit, OfflineOcr ocr, boolean arabic)
            throws IOException {
        File file = File.createTempFile("echo-import-", ".pdf", context.getCacheDir());
        try {
            copyToCache(context, uri, file);
            List<List<DocumentPage.Line>> layers = textLayers(context, file, limit);
            try (var descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                    var renderer = new PdfRenderer(descriptor)) {
                int count = Math.min(limit, renderer.getPageCount());
                List<DocumentPage> pages = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    List<DocumentPage.Line> layer = index < layers.size() ? layers.get(index) : List.of();
                    DocumentPage embedded = DocumentPage.fromLines(layer);
                    if (layer.stream().anyMatch(line -> line.text().codePoints().anyMatch(Character::isLetter))) {
                        pages.add(embedded);
                    } else {
                        DocumentPage scanned = readScan(renderer, index, ocr, arabic);
                        pages.add(scanned.blocks().isEmpty() ? embedded : scanned);
                    }
                }
                return new Result(List.copyOf(pages), renderer.getPageCount() - count);
            }
        } finally {
            java.nio.file.Files.deleteIfExists(file.toPath());
        }
    }

    private static void copyToCache(Context context, Uri uri, File file) throws IOException {
        try (var source = context.getContentResolver().openInputStream(uri);
                var target = new FileOutputStream(file)) {
            if (source == null) throw new IOException("PDF source is unavailable");
            byte[] buffer = new byte[32 * 1024];
            int total = 0;
            for (int count; (count = source.read(buffer)) != -1; ) {
                total += count;
                if (total > MAX_BYTES) throw new IOException("PDF size limit exceeded");
                target.write(buffer, 0, count);
            }
        }
    }

    private static List<List<DocumentPage.Line>> textLayers(Context context, File file, int limit)
            throws IOException {
        PDFBoxResourceLoader.init(context);
        var memory = MemoryUsageSetting.setupMixed(8 * 1024 * 1024).setTempDir(context.getCacheDir());
        try (var document = PDDocument.load(file, memory)) {
            if (document.isEncrypted()) throw new SecurityException("Encrypted PDF");
            var extractor = new PositionedText(Math.min(limit, document.getNumberOfPages()));
            extractor.writeText(document, new StringWriter());
            return extractor.pages;
        } catch (InvalidPasswordException locked) {
            throw locked;
        } catch (IOException | IllegalArgumentException unusableTextLayer) {
            return List.of();
        }
    }

    private static DocumentPage readScan(PdfRenderer renderer, int index, OfflineOcr ocr, boolean arabic) {
        try (var page = renderer.openPage(index)) {
            float scale = RENDER_EDGE / (float) Math.max(page.getWidth(), page.getHeight());
            int width = Math.max(1, Math.round(page.getWidth() * scale));
            int height = Math.max(1, Math.round(page.getHeight() * scale));
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            try {
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, new Rect(0, 0, width, height), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return ocr.read(bitmap, arabic);
            } finally {
                bitmap.recycle();
            }
        } catch (IOException | RuntimeException | LinkageError unreadable) {
            return new DocumentPage(false, List.of());
        }
    }

    private static final class PositionedText extends PDFTextStripper {
        private static final int MAX_POSITIONS = 40_000;
        private final List<List<DocumentPage.Line>> pages;
        private final List<Word> row = new ArrayList<>();
        private float width;
        private float height;
        private int positions;

        PositionedText(int count) throws IOException {
            pages = new ArrayList<>(count);
            for (int i = 0; i < count; i++) pages.add(new ArrayList<>());
            setEndPage(count);
            setSortByPosition(true);
        }

        @Override protected void startPage(PDPage page) {
            var box = page.getCropBox();
            boolean sideways = page.getRotation() % 180 != 0;
            width = sideways ? box.getHeight() : box.getWidth();
            height = sideways ? box.getWidth() : box.getHeight();
            positions = 0;
        }

        @Override protected void processTextPosition(TextPosition text) {
            if (positions++ < MAX_POSITIONS) super.processTextPosition(text);
        }

        @Override protected void writeString(String text, List<TextPosition> letters) {
            String literal = text.replace("\uFFFD", "").trim();
            if (literal.isEmpty() || width <= 0 || height <= 0 || letters.isEmpty()) return;
            double left = width;
            double right = 0;
            double top = height;
            double bottom = 0;
            for (TextPosition letter : letters) {
                left = Math.min(left, letter.getX());
                right = Math.max(right, letter.getX() + letter.getWidth());
                top = Math.min(top, letter.getY() - letter.getHeight());
                bottom = Math.max(bottom, letter.getY());
            }
            var bounds = new DocumentPage.Box(fraction(left, width), fraction(top, height),
                    fraction(right, width), fraction(bottom, height));
            if (bounds.right() > bounds.left() && bounds.bottom() > bounds.top()) {
                row.add(new Word(literal, bounds));
            }
        }

        @Override protected void writeLineSeparator() { flush(); }
        @Override protected void writeParagraphEnd() { flush(); }
        @Override protected void endPage(PDPage page) { flush(); }

        private void flush() {
            if (row.isEmpty()) return;
            var lines = pages.get(getCurrentPageNo() - 1);
            row.sort(Comparator.comparingDouble(word -> word.bounds().left()));
            int start = 0;
            double right = row.get(0).bounds().right();
            for (int index = 1; index < row.size(); index++) {
                var next = row.get(index).bounds();
                if (next.left() - right > .065) {
                    addLine(lines, row.subList(start, index));
                    start = index;
                }
                right = Math.max(right, next.right());
            }
            addLine(lines, row.subList(start, row.size()));
            row.clear();
        }

        private static void addLine(List<DocumentPage.Line> lines, List<Word> words) {
            if (lines.size() >= 300) return;
            List<String> literal = new ArrayList<>(words.size());
            List<List<Word>> runs = new ArrayList<>();
            double left = 1;
            double top = 1;
            double right = 0;
            double bottom = 0;
            boolean lastArabic = false;
            for (Word word : words) {
                if (runs.isEmpty() || word.arabic() != lastArabic) runs.add(new ArrayList<>());
                runs.get(runs.size() - 1).add(word);
                lastArabic = word.arabic();
                literal.add(word.text());
                var box = word.bounds();
                left = Math.min(left, box.left());
                top = Math.min(top, box.top());
                right = Math.max(right, box.right());
                bottom = Math.max(bottom, box.bottom());
            }
            if (DocumentPage.languageOf(String.join(" ", literal)).equals("ar")) Collections.reverse(runs);
            literal.clear();
            for (List<Word> run : runs) {
                if (run.get(0).arabic()) Collections.reverse(run);
                for (Word word : run) literal.add(word.text());
            }
            lines.add(new DocumentPage.Line(String.join(" ", literal),
                    new DocumentPage.Box(left, top, right, bottom), 100, Notation.Evidence.EMBEDDED));
        }

        private static double fraction(double value, float size) {
            return Math.min(1, Math.max(0, value / size));
        }

        private record Word(String text, DocumentPage.Box bounds) {
            boolean arabic() { return DocumentPage.languageOf(text).equals("ar"); }
        }
    }
}
