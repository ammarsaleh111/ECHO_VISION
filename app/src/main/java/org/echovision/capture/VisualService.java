package org.echovision.capture;

import android.graphics.Bitmap;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class VisualService {
    private static final int MAX_EVENT_BYTES = 32_768;
    private static final Pattern VALUES = Pattern.compile("\\p{Nd}+(?:[.٫]\\p{Nd}+)?");
    private volatile boolean cancelled;
    private volatile HttpsURLConnection connection;

    static URL endpoint(String value) throws IOException {
        URL url = new URL(value.trim());
        if (!url.getProtocol().equals("https") || url.getHost().isEmpty()
                || url.getUserInfo() != null || url.getRef() != null || url.getQuery() != null) {
            throw new IOException("HTTPS endpoint required");
        }
        return url;
    }

    DocumentPage analyze(URL url, String token, Bitmap image, String language, DocumentPage page)
            throws Exception {
        byte[] jpeg = jpeg(image);
        byte[] payload = new JSONObject().put("image", Base64.encodeToString(jpeg, Base64.NO_WRAP))
                .put("language", language).toString().getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection request = (HttpsURLConnection) url.openConnection();
        connection = request;
        try {
            if (cancelled) throw new IOException("Cancelled");
            request.setInstanceFollowRedirects(false);
            request.setConnectTimeout(5000);
            request.setReadTimeout(20_000);
            request.setRequestMethod("POST");
            request.setRequestProperty("Content-Type", "application/json");
            request.setRequestProperty("Accept", "application/x-ndjson");
            if (!token.isEmpty()) request.setRequestProperty("Authorization", "Bearer " + token);
            request.setDoOutput(true);
            request.setFixedLengthStreamingMode(payload.length);
            try (var output = request.getOutputStream()) {
                output.write(payload);
            }
            if (request.getResponseCode() != 200) throw new IOException("Analysis service unavailable");
            try (InputStream input = new BufferedInputStream(request.getInputStream())) {
                for (int count = 0; count < 8 && !cancelled; count++) {
                    String line = readEvent(input);
                    if (line == null) break;
                    JSONObject event = new JSONObject(line);
                    if (event.optInt("version") != 1) throw new IOException("Unknown protocol");
                    String type = event.optString("type");
                    if (type.equals("complete")) return attach(page, event.getJSONArray("visuals"));
                    if (type.equals("error")) throw new IOException("Analysis failed");
                }
            }
            throw new IOException("Incomplete analysis");
        } finally {
            request.disconnect();
            connection = null;
        }
    }

    void cancel() {
        cancelled = true;
        HttpsURLConnection active = connection;
        if (active != null) active.disconnect();
    }

    private static String readEvent(InputStream input) throws IOException {
        ByteArrayOutputStream event = new ByteArrayOutputStream();
        for (int value; (value = input.read()) != -1; ) {
            if (value == '\n') return event.toString(StandardCharsets.UTF_8.name());
            if (event.size() >= MAX_EVENT_BYTES) throw new IOException("Event too large");
            event.write(value);
        }
        return null;
    }

    private static byte[] jpeg(Bitmap bitmap) throws IOException {
        int longestEdge = Math.max(bitmap.getWidth(), bitmap.getHeight());
        Bitmap scaled = bitmap;
        if (longestEdge > 1800) {
            double ratio = 1800.0 / longestEdge;
            scaled = Bitmap.createScaledBitmap(bitmap, Math.max(1, (int) (bitmap.getWidth() * ratio)),
                    Math.max(1, (int) (bitmap.getHeight() * ratio)), true);
        }
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 87, output) || output.size() > 2_000_000) {
                throw new IOException("Image too large");
            }
            return output.toByteArray();
        } finally {
            if (scaled != bitmap) scaled.recycle();
        }
    }

    static DocumentPage attach(DocumentPage page, JSONArray visuals) {
        List<DocumentPage.Block> local = page.blocks().stream().filter(block -> !block.visual())
                .collect(java.util.stream.Collectors.toList());
        int nextId = local.stream().mapToInt(DocumentPage.Block::id).max().orElse(0) + 1;
        List<DocumentPage.Block> descriptions = new ArrayList<>();
        for (int i = 0; i < Math.min(visuals.length(), 8); i++) {
            JSONObject candidate = visuals.optJSONObject(i);
            if (candidate == null) continue;
            DocumentPage.Kind kind = switch (candidate.optString("kind")) {
                case "figure" -> DocumentPage.Kind.FIGURE;
                case "graph" -> DocumentPage.Kind.GRAPH;
                case "diagram" -> DocumentPage.Kind.DIAGRAM;
                default -> null;
            };
            DocumentPage.Box box = box(candidate.optJSONArray("box"));
            String summary = candidate.optString("summary", "").trim();
            if (kind == null || box == null || summary.length() < 5 || summary.length() > 350) continue;
            StringBuilder verifiedText = new StringBuilder();
            int anchor = 0;
            double distance = .09;
            for (DocumentPage.Block block : local) {
                if (!block.readable()) continue;
                DocumentPage.Box region = block.box();
                if (region.left() < box.right() + .035 && region.right() > box.left() - .035
                        && region.top() < box.bottom() + .035 && region.bottom() > box.top() - .035) {
                    verifiedText.append(' ').append(block.literal());
                }
                if (block.kind() != DocumentPage.Kind.CAPTION) continue;
                double gap = Math.min(Math.abs(region.top() - box.bottom()),
                        Math.abs(region.bottom() - box.top()));
                if (gap < distance && region.left() <= box.right() && region.right() >= box.left()) {
                    anchor = block.id();
                    distance = gap;
                }
            }
            if (!numbersAppear(summary, verifiedText.toString())) continue;
            StringBuilder description = new StringBuilder(summary);
            JSONArray details = candidate.optJSONArray("details");
            if (details != null) {
                for (int j = 0; j < Math.min(details.length(), 8); j++) {
                    String detail = details.optString(j, "").trim();
                    if (detail.length() >= 5 && detail.length() <= 240
                            && numbersAppear(detail, verifiedText.toString())) {
                        description.append('\n').append(detail);
                    }
                }
            }
            descriptions.add(new DocumentPage.Block(nextId++, kind, description.toString(), box,
                    60, DocumentPage.languageOf(summary), anchor, List.of()));
        }
        if (descriptions.isEmpty()) return page;
        descriptions.sort(Comparator.comparingDouble(block -> block.box().centerY()));
        List<DocumentPage.Block> linked = new ArrayList<>(local);
        for (DocumentPage.Block visual : descriptions) {
            int index = linked.size();
            for (int i = 0; i < linked.size(); i++) {
                DocumentPage.Block block = linked.get(i);
                if (visual.anchor() == block.id()
                        || (visual.anchor() == 0 && visual.box().centerY() < block.box().centerY())) {
                    index = i;
                    break;
                }
            }
            linked.add(index, visual);
        }
        return new DocumentPage(page.rtl(), List.copyOf(linked));
    }

    private static DocumentPage.Box box(JSONArray values) {
        if (values == null || values.length() != 4) return null;
        double left = values.optDouble(0);
        double top = values.optDouble(1);
        double right = values.optDouble(2);
        double bottom = values.optDouble(3);
        if (!(left >= 0 && top >= 0 && right <= 1 && bottom <= 1
                && right - left >= .02 && bottom - top >= .02)) return null;
        return new DocumentPage.Box(left, top, right, bottom);
    }

    private static boolean numbersAppear(String text, String evidence) {
        List<String> values = numbers(evidence);
        return values.containsAll(numbers(text));
    }

    private static List<String> numbers(String text) {
        List<String> result = new ArrayList<>();
        Matcher matches = VALUES.matcher(text);
        while (matches.find()) {
            StringBuilder value = new StringBuilder();
            for (int i = matches.start(); i < matches.end(); i++) {
                char character = text.charAt(i);
                int digit = Character.digit(character, 10);
                if (digit >= 0) value.append(digit);
                else value.append('.');
            }
            result.add(value.toString());
        }
        return result;
    }
}
