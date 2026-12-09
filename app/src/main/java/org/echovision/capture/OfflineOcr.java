package org.echovision.capture;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;

import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class OfflineOcr {
    private static final int TEXTLINE = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE;
    private static final int WORD = TessBaseAPI.PageIteratorLevel.RIL_WORD;
    private static final int SYMBOL = TessBaseAPI.PageIteratorLevel.RIL_SYMBOL;
    private final Context context;
    private TessBaseAPI engine;
    private boolean arabicFirst;

    OfflineOcr(Context context) {
        this.context = context.getApplicationContext();
    }

    // Call on one worker thread.
    DocumentPage read(Bitmap bitmap, boolean preferArabic) throws IOException {
        if (engine == null || arabicFirst != preferArabic) {
            close();
            open(preferArabic);
        }
        try {
            Scan preferred = scan(bitmap, TessBaseAPI.PageSegMode.PSM_AUTO);
            if (DocumentPage.mayNeedSingleBlockPass(preferred.lines(), preferred.confidence())) {
                Scan alternate = scan(bitmap, TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK);
                if (DocumentPage.preferSingleBlockPass(preferred.lines(), alternate.lines(),
                        preferred.confidence(), alternate.confidence())) preferred = alternate;
            }
            DocumentPage page = DocumentPage.fromLines(preferred.lines());
            if (!preferred.lines().isEmpty()) {
                page = withTables(page, GridTables.detect(bitmap, preferred.words(), page.rtl()));
            }
            return LocalVisuals.addChart(bitmap, page, preferArabic);
        } finally {
            engine.clear();
        }
    }

    private record Scan(List<DocumentPage.Line> lines, List<DocumentPage.Line> words, int confidence) {}

    private Scan scan(Bitmap image, int mode) {
        engine.setPageSegMode(mode);
        engine.setImage(image);
        engine.getUTF8Text();
        List<DocumentPage.Line> lines = regions(image, TEXTLINE, 300);
        List<DocumentPage.Line> words = regions(image, WORD, 2500);
        return new Scan(DocumentPage.splitJoinedColumns(lines, words), words, engine.meanConfidence());
    }

    private List<DocumentPage.Line> regions(Bitmap image, int level, int maximum) {
        List<DocumentPage.Line> entries = new ArrayList<>();
        ResultIterator iterator = engine.getResultIterator();
        if (iterator == null) return entries;
        try {
            iterator.begin();
            do {
                String text = iterator.getUTF8Text(level);
                Rect bounds = iterator.getBoundingRect(level);
                if (text != null && !text.trim().isEmpty() && bounds != null && !bounds.isEmpty()) {
                    var box = new DocumentPage.Box(fraction(bounds.left, image.getWidth()),
                            fraction(bounds.top, image.getHeight()), fraction(bounds.right, image.getWidth()),
                            fraction(bounds.bottom, image.getHeight()));
                    String literal = text.trim();
                    float confidence = iterator.confidence(level);
                    var symbols = level == TEXTLINE && DocumentPage.notationKind(literal) != null
                            ? notationEvidence(iterator, literal) : Notation.Evidence.UNAVAILABLE;
                    entries.add(new DocumentPage.Line(literal, box, confidence, symbols));
                }
            } while (entries.size() < maximum && iterator.next(level));
        } finally {
            iterator.delete();
        }
        return entries;
    }

    private Notation.Evidence notationEvidence(ResultIterator iterator, String literal) {
        List<Notation.Glyph> symbols = new ArrayList<>();
        while (true) {
            String symbol = iterator.getUTF8Text(SYMBOL);
            if (symbol == null || symbols.size() >= 256) return Notation.Evidence.UNAVAILABLE;
            symbols.add(new Notation.Glyph(symbol, iterator.confidence(SYMBOL)));
            if (iterator.isAtFinalElement(TEXTLINE, SYMBOL)) return Notation.align(literal, symbols);
            if (!iterator.next(SYMBOL)) return Notation.Evidence.UNAVAILABLE;
        }
    }

    private DocumentPage withTables(DocumentPage page, List<GridTables.Table> tables) {
        if (tables.isEmpty()) return page;
        List<DocumentPage.Block> blocks = new ArrayList<>(page.blocks());
        int nextId = blocks.size() + 1;
        for (GridTables.Table table : tables) {
            var area = table.box();
            int insertAt = blocks.size();
            for (int i = blocks.size() - 1; i >= 0; i--) {
                var block = blocks.get(i);
                var box = block.box();
                if (box.centerY() > area.top() && box.centerY() < area.bottom()
                        && box.left() >= area.left() - .01 && box.right() <= area.right() + .01) {
                    blocks.remove(i);
                    insertAt = i;
                } else if (box.centerY() > area.centerY()) {
                    insertAt = i;
                }
            }
            String literal = String.join("\n", table.rows().stream().map(row ->
                    String.join(" | ", row)).collect(java.util.stream.Collectors.toList()));
            blocks.add(Math.min(insertAt, blocks.size()), new DocumentPage.Block(nextId++,
                    DocumentPage.Kind.TABLE, literal, area, table.confidence(),
                    DocumentPage.languageOf(literal), 0, table.rows()));
        }
        return new DocumentPage(page.rtl(), List.copyOf(blocks));
    }

    private static double fraction(int value, int size) {
        return Math.min(1, Math.max(0, value / (double) size));
    }

    private void open(boolean preferArabic) throws IOException {
        File root = new File(context.getNoBackupFilesDir(), "tesseract-fast-4.1.0");
        File data = new File(root, "tessdata");
        if (!data.isDirectory() && !data.mkdirs()) throw new IOException("OCR model directory");
        for (String language : new String[]{"eng", "ara"}) {
            String filename = language + ".traineddata";
            File destination = new File(data, filename);
            if (destination.isFile() && destination.length() > 0) continue;
            File pending = File.createTempFile(language, ".tmp", data);
            try {
                try (InputStream source = context.getAssets().open("tessdata/" + filename);
                        FileOutputStream output = new FileOutputStream(pending)) {
                    byte[] buffer = new byte[32768];
                    for (int count; (count = source.read(buffer)) != -1; ) {
                        output.write(buffer, 0, count);
                    }
                }
                if (!pending.renameTo(destination)) throw new IOException("Install OCR model");
            } finally {
                if (pending.exists()) pending.delete();
            }
        }
        TessBaseAPI candidate = new TessBaseAPI();
        boolean ready = false;
        try {
            ready = candidate.init(root.getPath(), preferArabic ? "ara+eng" : "eng+ara");
            if (!ready) throw new IOException("Initialize OCR");
            candidate.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            engine = candidate;
            arabicFirst = preferArabic;
        } finally {
            if (!ready) candidate.recycle();
        }
    }

    void close() {
        if (engine != null) {
            engine.recycle();
            engine = null;
        }
    }
}
