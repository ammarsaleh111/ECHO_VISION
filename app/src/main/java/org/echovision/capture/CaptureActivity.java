package org.echovision.capture;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.text.InputType;
import android.text.Spanned;
import android.text.style.LocaleSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.TorchState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;

import java.net.URL;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.opencv.android.OpenCVLoader;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;

public class CaptureActivity extends ComponentActivity {
    private static final long FRAME_INTERVAL_MS = 170;
    private static final long GUIDANCE_PAUSE_MS = 2000;
    private static final String PREFS = "capture";
    private static final String AUTO_CAPTURE = "auto_capture";
    private static final String PERMISSION_REQUESTED = "permission_requested";

    private final ActivityResultLauncher<String> cameraPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    openCamera();
                } else {
                    showMessage(permissionNeedsSettings() ? R.string.permission_settings
                            : R.string.permission_needed);
                    updateAction();
                }
            });

    private final ActivityResultLauncher<String> pickPhoto = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::importPhoto);
    private final ActivityResultLauncher<String[]> pickPdf = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importPdf);
    private final ActivityResultLauncher<String> microphonePermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), allowed -> {
                if (allowed) startVoice();
                else CaptureActivity.this.reader.report(R.string.mic_permission);
            });

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final CaptureStability stability = new CaptureStability();
    private final PageQuality quality = new PageQuality();

    private final ExecutorService visualWorker = Executors.newSingleThreadExecutor();
    private VisualService pendingVisuals;
    private URL visualEndpoint;
    private String visualToken = "";
    private Bitmap currentImage;
    private int imagePage = -1;
    private DocumentPage imageDocument;

    private final VoiceInput voiceInput = new VoiceInput();
    private final Map<String, Voice> localVoices = new HashMap<>();
    private final Set<String> warnedMissingVoices = new HashSet<>();
    private OfflineOcr ocr;
    private ReaderPanel reader;
    private PreviewView preview;
    private ImageView review;
    private TextView status;
    private Button action;
    private Button importButton;
    private Button pdfButton;
    private Button retryAutoCapture;
    private Button torch;
    private Switch autoCapture;
    private ProcessCameraProvider provider;
    private ImageCapture shutter;
    private TextToSpeech speech;
    private ToneGenerator tone;
    private boolean voiceReady;
    private boolean voiceInitialized;
    private boolean automaticCapturePaused;
    private boolean starting;
    private boolean busy;
    private boolean hasPhoto;
    private boolean openCvReady;
    private boolean terminalFailure;
    private boolean canSpeak;
    private volatile boolean analyzing;
    private volatile int frameGeneration;
    private int lastSpoken;
    private long lastSpeechTime;
    private long lastFrameTime;
    private Guidance previousGuidance;
    private int matchingFrames;
    private boolean readyHapticSent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ocr = new OfflineOcr(this);
        buildScreen();
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
        } catch (RuntimeException unavailable) {
            tone = null;
        }
        speech = new TextToSpeech(this, result -> status.post(() -> configureVoice(result)));
        try {
            openCvReady = OpenCVLoader.initLocal();
        } catch (LinkageError unavailable) {
            openCvReady = false;
        }
        if (!openCvReady) {
            terminalFailure = true;
            showMessage(R.string.vision_unavailable);
        }
        updateAction();
    }

    @Override
    protected void onResume() {
        super.onResume();
        canSpeak = true;
        if (voiceInitialized) refreshVoices();
        stability.reset();
        if (openCvReady && !hasPhoto && !busy) {
            if (hasCameraPermission()) {
                if (shutter == null) openCamera();
                else if (!analyzing) startGuidance();
            } else if (permissionNeedsSettings()) {
                status.setText(R.string.permission_settings);
            }
        }
        updateAction();
        if (voiceReady && !starting && status.length() > 0) {
            speak(status.getText().toString(), false);
        }
    }

    @Override
    protected void onPause() {
        canSpeak = false;
        voiceInput.close();
        stability.reset();
        frameGeneration++;
        if (speech != null) {
            speech.stop();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        analyzing = false;
        if (provider != null) {
            provider.unbindAll();
        }
        cancelVisuals();
        visualWorker.shutdown();
        worker.execute(ocr::close);
        worker.shutdown();
        if (speech != null) {
            speech.shutdown();
        }
        if (tone != null) {
            tone.release();
        }
        super.onDestroy();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.TOP);
        scroll.addView(column);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            int horizontal = dp(16);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                var bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                column.setPadding(bars.left + horizontal, bars.top + dp(12),
                        bars.right + horizontal, bars.bottom + dp(16));
            } else {
                column.setPadding(horizontal, dp(12), horizontal, dp(16));
            }
            return insets;
        });

        status = new TextView(this);
        status.setTextSize(21);
        status.setMinHeight(dp(56));
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText(R.string.permission_needed);
        column.addView(status);

        action = new Button(this);
        action.setMinHeight(dp(56));
        action.setOnClickListener(view -> {
            if (hasPhoto) {
                retake();
            } else if (!hasCameraPermission()) {
                requestCameraPermission();
            } else if (shutter == null) {
                openCamera();
            } else {
                capture();
            }
        });
        column.addView(action);

        retryAutoCapture = new Button(this);
        retryAutoCapture.setText(R.string.retry_automatic_capture);
        retryAutoCapture.setMinHeight(dp(56));
        retryAutoCapture.setVisibility(View.GONE);
        retryAutoCapture.setOnClickListener(view -> {
            autoCapture.setChecked(true);
            showMessage(R.string.automatic_capture_resumed);
        });
        column.addView(retryAutoCapture);

        importButton = new Button(this);
        importButton.setText(R.string.choose_photo);
        importButton.setMinHeight(dp(48));
        importButton.setOnClickListener(view -> {
            if (reader.full()) showMessage(R.string.session_full);
            else {
                stopSpeech();
                pickPhoto.launch("image/*");
            }
        });
        column.addView(importButton);

        pdfButton = new Button(this);
        pdfButton.setText(R.string.choose_pdf);
        pdfButton.setMinHeight(dp(48));
        pdfButton.setOnClickListener(view -> {
            if (reader.full()) showMessage(R.string.session_full);
            else {
                stopSpeech();
                pickPdf.launch(new String[]{"application/pdf"});
            }
        });
        column.addView(pdfButton);

        autoCapture = new Switch(this);
        autoCapture.setText(R.string.auto_capture);
        autoCapture.setMinHeight(dp(56));
        autoCapture.setChecked(getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(AUTO_CAPTURE, false));
        autoCapture.setOnCheckedChangeListener((button, enabled) -> {
            stability.reset();
            if (enabled) automaticCapturePaused = false;
            updateAction();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(AUTO_CAPTURE, enabled).apply();
        });
        column.addView(autoCapture);

        torch = new Button(this);
        torch.setText(R.string.torch_on);
        torch.setMinHeight(dp(56));
        torch.setVisibility(View.GONE);
        column.addView(torch);

        Button repeat = new Button(this);
        repeat.setText(R.string.repeat_guidance);
        repeat.setMinHeight(dp(56));
        repeat.setOnClickListener(view -> speak(status.getText().toString(), true));
        column.addView(repeat);

        Button settings = new Button(this);
        settings.setText(R.string.reader_settings);
        settings.setMinHeight(dp(48));
        settings.setOnClickListener(view -> readerSettings());
        column.addView(settings);

        reader = new ReaderPanel(this, this::speakPassage, this::requestVoice,
                this::stopSpeech, this::requestVisuals, this::retake, () -> !busy);
        column.addView(reader);

        FrameLayout imageArea = new FrameLayout(this);
        imageArea.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        preview = new PreviewView(this);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        review = new ImageView(this);
        review.setScaleType(ImageView.ScaleType.FIT_CENTER);
        review.setVisibility(View.GONE);
        imageArea.addView(preview);
        imageArea.addView(review);
        column.addView(imageArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(260)));
        setContentView(scroll);
        if (hasCameraPermission()) {
            status.setText(R.string.opening_camera);
        }
    }

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean permissionNeedsSettings() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PERMISSION_REQUESTED, false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA);
    }

    private void requestCameraPermission() {
        if (permissionNeedsSettings()) {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
            startActivity(intent);
        } else {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(PERMISSION_REQUESTED, true).apply();
            cameraPermission.launch(Manifest.permission.CAMERA);
        }
    }

    private void openCamera() {
        if (starting || !openCvReady || !hasCameraPermission() || isDestroyed()) {
            return;
        }
        if (shutter != null) {
            return;
        }
        starting = true;
        terminalFailure = false;
        if (hasCameraPermission() && !hasPhoto && !busy) {
            showMessage(R.string.opening_camera);
        }
        updateAction();
        var future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (isDestroyed()) {
                return;
            }
            starting = false;
            try {
                provider = future.get();
                if (!hasPhoto && !busy) bindCamera();
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                cameraFailed();
            } catch (Exception failure) {
                cameraFailed();
            }
            updateAction();
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCamera() {
        int rotation = preview.getDisplay() == null ? Surface.ROTATION_0
                : preview.getDisplay().getRotation();
        Preview live = new Preview.Builder().setTargetRotation(rotation).build();
        live.setSurfaceProvider(preview.getSurfaceProvider());
        ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setTargetRotation(rotation)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
        analysis.setAnalyzer(worker, this::analyze);
        shutter = new ImageCapture.Builder()
                .setTargetRotation(rotation)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build();
        provider.unbindAll();
        var camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                live, analysis, shutter);
        torch.setVisibility(camera.getCameraInfo().hasFlashUnit() ? View.VISIBLE : View.GONE);
        camera.getCameraInfo().getTorchState().observe(this, value ->
                torch.setText(value != null && value == TorchState.ON ? R.string.torch_off : R.string.torch_on));
        torch.setOnClickListener(view -> {
            Integer value = camera.getCameraInfo().getTorchState().getValue();
            var changed = camera.getCameraControl().enableTorch(value == null || value != TorchState.ON);
            changed.addListener(() -> {
                try {
                    changed.get();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    speak(getString(R.string.torch_unavailable), true);
                }
            }, ContextCompat.getMainExecutor(this));
        });
        startGuidance();
        showMessage(R.string.find_page);
    }

    private void cameraFailed() {
        analyzing = false;
        shutter = null;
        torch.setVisibility(View.GONE);
        if (provider != null) {
            provider.unbindAll();
        }
        showMessage(R.string.camera_failed);
    }

    private void startGuidance() {
        stability.reset();
        previousGuidance = null;
        matchingFrames = 0;
        readyHapticSent = false;
        frameGeneration++;
        analyzing = true;
    }

    private void analyze(ImageProxy frame) {
        long now = SystemClock.elapsedRealtime();
        int generation = frameGeneration;
        try (frame) {
            if (!analyzing || now - lastFrameTime < FRAME_INTERVAL_MS) {
                return;
            }
            lastFrameTime = now;
            Mat gray = uprightLuma(frame);
            try {
                PageQuality.Result result = quality.inspect(gray);
                runOnUiThread(() -> applyGuidance(result, generation, now));
            } finally {
                gray.release();
            }
        } catch (RuntimeException failure) {
            runOnUiThread(() -> {
                if (!isDestroyed() && generation == frameGeneration) {
                    stability.reset();
                    showGuidance(R.string.quality_unavailable, now);
                }
            });
        }
    }

    private static Mat uprightLuma(ImageProxy frame) {
        int width = frame.getWidth();
        int height = frame.getHeight();
        ImageProxy.PlaneProxy plane = frame.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer().duplicate();
        byte[] pixels = new byte[width * height];
        int start = buffer.position();
        for (int row = 0; row < height; row++) {
            buffer.position(start + row * plane.getRowStride());
            buffer.get(pixels, row * width, width);
        }
        Mat luminance = new Mat(height, width, CvType.CV_8UC1);
        luminance.put(0, 0, pixels);
        int rotation = frame.getImageInfo().getRotationDegrees();
        if (rotation == 0) {
            return luminance;
        }
        Mat upright = new Mat();
        try {
            Core.rotate(luminance, upright, switch (rotation) {
                case 90 -> Core.ROTATE_90_CLOCKWISE;
                case 180 -> Core.ROTATE_180;
                default -> Core.ROTATE_90_COUNTERCLOCKWISE;
            });
            return upright;
        } catch (RuntimeException failure) {
            upright.release();
            throw failure;
        } finally {
            luminance.release();
        }
    }

    private void applyGuidance(PageQuality.Result result, int generation, long now) {
        if (!analyzing || generation != frameGeneration || !canSpeak || isDestroyed()) {
            return;
        }
        Guidance guidance = result.guidance();
        boolean stable = stability.update(now, result.corners());
        if (!stable) readyHapticSent = false;
        if (guidance != previousGuidance) {
            previousGuidance = guidance;
            matchingFrames = 0;
        }
        matchingFrames++;
        if (stable && autoCapture.isChecked() && !reader.full()) {
            capture();
        } else if (matchingFrames >= 2) {
            int message = guidance == Guidance.READY && !stable
                    ? R.string.hold_position : guidance.message;
            if (stable && !readyHapticSent) {
                readyHapticSent = true;
                action.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            showGuidance(message, now);
        }
    }

    private void capture() {
        if (reader.full()) {
            showMessage(R.string.session_full);
            return;
        }
        if (busy || shutter == null || !canSpeak || !getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.RESUMED)) {
            return;
        }
        busy = true;
        analyzing = false;
        frameGeneration++;
        showMessage(R.string.capturing);
        updateAction();
        shutter.takePicture(ContextCompat.getMainExecutor(this),
                new ImageCapture.OnImageCapturedCallback() {
                    @Override
                    public void onCaptureSuccess(@NonNull ImageProxy frame) {
                        if (isDestroyed()) {
                            frame.close();
                            return;
                        }
                        worker.execute(() -> processStill(frame));
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException exception) {
                        if (!isDestroyed()) {
                            rejected(getString(R.string.capture_failed));
                        }
                    }
                });
    }

    private void processStill(ImageProxy frame) {
        CapturedPhoto result;
        try (frame) {
            ByteBuffer source = frame.getPlanes()[0].getBuffer();
            byte[] jpeg = new byte[source.remaining()];
            source.get(jpeg);
            result = CapturedPhoto.inspect(jpeg, frame.getImageInfo().getRotationDegrees(), quality);
        } catch (Exception failure) {
            runOnUiThread(() -> {
                if (!isDestroyed()) rejected(getString(R.string.capture_failed));
            });
            return;
        }
        runOnUiThread(() -> acceptOrReject(result));
    }

    private void importPhoto(Uri uri) {
        if (uri == null || busy || !openCvReady || reader.full()) return;
        busy = true;
        analyzing = false;
        frameGeneration++;
        updateAction();
        showMessage(R.string.importing_photo);
        worker.execute(() -> {
            Bitmap decoded;
            try {
                decoded = PhotoImport.read(getContentResolver(), uri);
            } catch (Exception unreadable) {
                decoded = null;
            }
            Bitmap photo = decoded;
            runOnUiThread(() -> {
                if (isDestroyed()) {
                    if (photo != null) photo.recycle();
                } else if (photo == null) {
                    busy = false;
                    showMessage(R.string.import_failed);
                    updateAction();
                    if (shutter != null && !hasPhoto) startGuidance();
                } else {
                    acceptOrReject(new CapturedPhoto(Guidance.READY, photo));
                }
            });
        });
    }

    private void importPdf(Uri uri) {
        if (uri == null || busy || reader.full()) return;
        busy = true;
        analyzing = false;
        frameGeneration++;
        updateAction();
        showMessage(R.string.importing_pdf);
        int limit = reader.remainingPages();
        boolean arabic = deviceLanguage().getLanguage().equals("ar");
        worker.execute(() -> {
            PdfImport.Result result;
            try {
                result = PdfImport.read(this, uri, limit, ocr, arabic);
            } catch (Exception | LinkageError unreadable) {
                result = null;
            }
            PdfImport.Result imported = result;
            runOnUiThread(() -> finishPdfImport(imported));
        });
    }

    private void finishPdfImport(PdfImport.Result result) {
        if (isDestroyed()) return;
        busy = false;
        if (result == null || result.pages().stream().allMatch(page -> page.blocks().isEmpty())) {
            showMessage(R.string.pdf_import_failed);
            updateAction();
            if (shutter != null && !hasPhoto) startGuidance();
            return;
        }
        showReview(null);
        status.setText(R.string.pdf_ready);
        String notice = result.omitted() > 0 ? getString(R.string.pdf_session_limit) : "";
        reader.appendPages(result.pages(), notice);
        updateAction();
    }

    private void acceptOrReject(CapturedPhoto result) {
        Bitmap image = result.image();
        if (isDestroyed()) {
            if (image != null) image.recycle();
            return;
        }
        if (image == null) {
            rejected(getString(R.string.retake_reason, getString(result.guidance().message)));
            return;
        }
        showReview(image);
        updateAction();
        action.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        showMessage(R.string.page_processing);
        boolean preferArabic = deviceLanguage().getLanguage().equals("ar");
        worker.execute(() -> {
            DocumentPage page;
            try {
                page = ocr.read(image, preferArabic);
            } catch (Exception | LinkageError failure) {
                page = null;
            }
            DocumentPage resultPage = page;
            runOnUiThread(() -> finishReading(resultPage));
        });
    }

    private void showReview(Bitmap image) {
        cancelVisuals();
        automaticCapturePaused = false;
        hasPhoto = true;
        if (provider != null) provider.unbindAll();
        shutter = null;
        torch.setVisibility(View.GONE);
        preview.setVisibility(View.GONE);
        currentImage = image;
        review.setImageBitmap(image);
        review.setVisibility(image == null ? View.GONE : View.VISIBLE);
        imagePage = -1;
        imageDocument = null;
    }

    private void finishReading(DocumentPage page) {
        if (isDestroyed()) return;
        busy = false;
        updateAction();
        if (page == null) showMessage(R.string.ocr_failed);
        else {
            status.setText(R.string.page_ready);
            reader.append(page);
            imagePage = reader.pageIndex();
            imageDocument = page;
        }
    }

    private void rejected(String message) {
        busy = false;
        if (autoCapture.isChecked()) {
            automaticCapturePaused = true;
            autoCapture.setChecked(false);
            message = getString(R.string.automatic_capture_stopped, message);
        }
        showMessage(0, message);
        updateAction();
        int generation = frameGeneration;
        // Keep the retake reason available before live guidance can replace it.
        status.postDelayed(() -> {
            if (!isDestroyed() && generation == frameGeneration && !busy && !hasPhoto) {
                startGuidance();
            }
        }, 1800);
    }

    private void retake() {
        cancelVisuals();
        currentImage = null;
        imagePage = -1;
        imageDocument = null;
        hasPhoto = false;
        review.setImageDrawable(null);
        review.setVisibility(View.GONE);
        preview.setVisibility(View.VISIBLE);
        openCamera();
    }

    private void updateAction() {
        int label = R.string.capture;
        if (hasPhoto) label = R.string.take_another;
        else if (!hasCameraPermission()) {
            label = permissionNeedsSettings() ? R.string.open_settings : R.string.allow_camera;
        }
        else if (shutter == null) label = R.string.start_camera;
        action.setText(label);
        action.setEnabled(!starting && !busy && !terminalFailure);
        importButton.setEnabled(!starting && !busy && openCvReady);
        pdfButton.setEnabled(!starting && !busy);
        autoCapture.setEnabled(!busy && !hasPhoto && !terminalFailure);
        retryAutoCapture.setVisibility(automaticCapturePaused && !hasPhoto && shutter != null
                ? View.VISIBLE : View.GONE);
        retryAutoCapture.setEnabled(!starting && !busy && !terminalFailure && !reader.full());
        torch.setEnabled(!busy);
    }

    private void showGuidance(int message, long now) {
        if (message != lastSpoken && now - lastSpeechTime >= GUIDANCE_PAUSE_MS
                && (speech == null || !speech.isSpeaking())) {
            showMessage(message);
        }
    }

    private void showMessage(int message) {
        showMessage(message, getString(message));
    }

    private void showMessage(int message, String text) {
        lastSpoken = message;
        lastSpeechTime = SystemClock.elapsedRealtime();
        status.setText(text);
        speak(text, false);
    }

    private Locale deviceLanguage() {
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        return locale.getLanguage().equals("ar") ? locale : Locale.ENGLISH;
    }

    private void configureVoice(int result) {
        if (isDestroyed() || result != TextToSpeech.SUCCESS || speech == null) return;
        voiceInitialized = true;
        refreshVoices();
        if (voiceReady) speak(status.getText().toString(), false);
    }

    private void refreshVoices() {
        localVoices.clear();
        Set<Voice> voices = speech.getVoices();
        if (voices != null) {
            addVoice(voices, Locale.forLanguageTag("ar-EG"));
            addVoice(voices, Locale.ENGLISH);
        }
        warnedMissingVoices.removeAll(localVoices.keySet());
        Voice preferred = localVoices.get(deviceLanguage().getLanguage());
        voiceReady = preferred != null && speech.setVoice(preferred) == TextToSpeech.SUCCESS;
        setSpeechRate();
    }

    private void addVoice(Set<Voice> voices, Locale locale) {
        String preferred = getSharedPreferences("reading", MODE_PRIVATE)
                .getString("voice:" + locale.getLanguage(), "");
        voices.stream()
                .filter(voice -> !voice.isNetworkConnectionRequired())
                .filter(voice -> !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                .filter(voice -> voice.getLocale().getLanguage().equals(locale.getLanguage()))
                .sorted(Comparator.<Voice>comparingInt(voice -> voice.getName().equals(preferred) ? 1 : 0)
                        .reversed().thenComparing(Comparator.<Voice>comparingInt(voice ->
                                voice.getLocale().equals(locale) ? 1 : 0).reversed())
                        .thenComparing(Comparator.comparingInt(Voice::getQuality).reversed()))
                .findFirst().ifPresent(voice -> localVoices.put(locale.getLanguage(), voice));
    }

    private void stopSpeech() {
        if (speech != null) speech.stop();
        voiceInput.close();
    }

    private void speakPassage(CharSequence value) {
        if (!canSpeak || !voiceInitialized || usesScreenReader()) return;
        String language = deviceLanguage().getLanguage();
        Voice fallback = localVoices.getOrDefault(language,
                localVoices.get(language.equals("ar") ? "en" : "ar"));
        if (fallback == null) {
            status.setText(R.string.no_local_reading_voice);
            return;
        }
        speech.stop();
        Spanned spanned = value instanceof Spanned annotated ? annotated
                : ReaderPanel.withLanguages(value.toString(), language);
        LocaleSpan[] spans = spanned.getSpans(0, value.length(), LocaleSpan.class);
        Arrays.sort(spans, Comparator.comparingInt(spanned::getSpanStart));
        boolean needsNotice = false;
        for (LocaleSpan span : spans) {
            String requested = span.getLocale().getLanguage();
            if (!localVoices.containsKey(requested) && warnedMissingVoices.add(requested)) {
                needsNotice = true;
            }
        }
        if (needsNotice && speech.setVoice(fallback) == TextToSpeech.SUCCESS) {
            enqueuePassage(getString(R.string.reading_voice_fallback));
        }
        for (LocaleSpan span : spans) {
            Voice voice = localVoices.getOrDefault(span.getLocale().getLanguage(), fallback);
            if (speech.setVoice(voice) == TextToSpeech.SUCCESS
                    || speech.setVoice(fallback) == TextToSpeech.SUCCESS) {
                enqueuePassage(value.subSequence(spanned.getSpanStart(span),
                        spanned.getSpanEnd(span)).toString());
            }
        }
    }

    private boolean usesScreenReader() {
        AccessibilityManager access = getSystemService(AccessibilityManager.class);
        return access != null && access.isTouchExplorationEnabled();
    }

    private void enqueuePassage(String text) {
        int limit = TextToSpeech.getMaxSpeechInputLength();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + limit);
            if (end < text.length()) {
                int space = text.lastIndexOf(' ', end);
                if (space > start) end = space;
            }
            speech.speak(text.substring(start, end), TextToSpeech.QUEUE_ADD, null, "page-reader");
            start = end;
        }
    }

    private void requestVoice() {
        if (!VoiceInput.available(this)) {
            reader.report(R.string.voice_unavailable);
        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            stopSpeech();
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO);
        } else {
            startVoice();
        }
    }

    private void startVoice() {
        if (isDestroyed() || reader.currentPage() == null) return;
        stopSpeech();
        String language = switch (getSharedPreferences("reading", MODE_PRIVATE).getInt("commandLanguage", 0)) {
            case 1 -> "ar-EG";
            case 2 -> "en-US";
            default -> deviceLanguage().getLanguage().equals("ar") ? "ar-EG" : "en-US";
        };
        // The recognizer and accessibility service provide their own listening cues.
        if (tone != null) tone.startTone(ToneGenerator.TONE_PROP_BEEP, 100);
        voiceInput.start(this, language, reader::command,
                () -> reader.report(R.string.voice_not_recognized));
    }

    private void setSpeechRate() {
        if (speech == null) return;
        int rate = getSharedPreferences("reading", MODE_PRIVATE).getInt("rate", 1);
        speech.setSpeechRate(rate == 0 ? .8f : rate == 2 ? 1.25f : 1f);
    }

    private void editVisualServer() {
        LinearLayout inputs = new LinearLayout(this);
        inputs.setOrientation(LinearLayout.VERTICAL);
        inputs.setPadding(dp(18), 0, dp(18), 0);
        EditText url = new EditText(this);
        url.setSingleLine();
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint(R.string.visual_server);
        if (visualEndpoint != null) url.setText(visualEndpoint.toString());
        inputs.addView(url);
        EditText token = new EditText(this);
        token.setSingleLine();
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint(R.string.visual_token);
        inputs.addView(token);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.visual_server)
                .setView(inputs).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    try {
                        URL selected = VisualService.endpoint(url.getText().toString());
                        String entered = token.getText().toString().trim();
                        if (visualEndpoint == null || !visualEndpoint.toString().equals(selected.toString())
                                || !entered.isEmpty()) visualToken = entered;
                        visualEndpoint = selected;
                        dialog.dismiss();
                    } catch (java.io.IOException invalid) {
                        url.setError(getString(R.string.visual_url_invalid));
                    }
                }));
        dialog.show();
    }

    private void requestVisuals() {
        if (pendingVisuals != null) {
            cancelVisuals();
            status.setText(R.string.visual_cancelled);
            return;
        }
        if (currentImage == null || imageDocument == null || reader.pageIndex() != imagePage) {
            reader.report(R.string.visual_failed);
            return;
        }
        if (visualEndpoint == null) {
            editVisualServer();
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.visual_check).setMessage(R.string.visual_consent)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> startVisuals()).show();
    }

    private void startVisuals() {
        VisualService service = new VisualService();
        pendingVisuals = service;
        Bitmap image = currentImage;
        URL endpoint = visualEndpoint;
        String token = visualToken;
        String language = deviceLanguage().getLanguage();
        DocumentPage page = imageDocument;
        int index = imagePage;
        status.setText(R.string.visual_pending);
        visualWorker.execute(() -> {
            DocumentPage update;
            try {
                update = service.analyze(endpoint, token, image, language, page);
            } catch (Exception unavailable) {
                update = null;
            }
            DocumentPage resultPage = update;
            runOnUiThread(() -> {
                if (isDestroyed() || pendingVisuals != service || imagePage != index) return;
                pendingVisuals = null;
                if (resultPage == null) {
                    status.setText(R.string.visual_failed);
                } else if (resultPage == page) {
                    status.setText(R.string.visual_none);
                } else {
                    imageDocument = resultPage;
                    reader.replace(index, resultPage);
                    status.setText(R.string.visual_complete);
                }
            });
        });
    }

    private void cancelVisuals() {
        if (pendingVisuals != null) {
            VisualService previous = pendingVisuals;
            pendingVisuals = null;
            // Disconnect can interact with a network operation. Keep it off the UI thread.
            new Thread(previous::cancel, "echo-cancel-analysis").start();
        }
    }

    private void readerSettings() {
        String[] labels = {getString(R.string.check_reading_voices), getString(R.string.speech_rate),
                getString(R.string.speech_language), getString(R.string.playback_voice),
                getString(R.string.speech_voices), getString(R.string.visual_server)};
        new AlertDialog.Builder(this).setTitle(R.string.reader_settings)
                .setItems(labels, (dialog, which) -> {
                    switch (which) {
                        case 0 -> checkReadingVoices();
                        case 1 -> chooseReadingSetting("rate", R.string.speech_rate, R.array.speech_rates, 1);
                        case 2 -> chooseReadingSetting("commandLanguage", R.string.speech_language,
                                R.array.speech_languages, 0);
                        case 3 -> choosePlaybackVoice();
                        case 4 -> openVoiceSettings();
                        default -> editVisualServer();
                    }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void openVoiceSettings() {
        try {
            startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
        } catch (android.content.ActivityNotFoundException unavailable) {
            showMessage(R.string.settings_unavailable);
        }
    }

    @SuppressWarnings("deprecation") // User-requested preview with TalkBack.
    private void checkReadingVoices() {
        if (voiceInitialized) refreshVoices();
        String message = getString(R.string.reading_voice_check_status, voiceStatus("ar"), voiceStatus("en"));
        new AlertDialog.Builder(this).setTitle(R.string.check_reading_voices)
                .setMessage(message)
                .setNeutralButton(R.string.speech_voices, (dialog, which) -> openVoiceSettings())
                .setPositiveButton(R.string.play_voice_sample, (dialog, which) -> {
                    CharSequence sample = ReaderPanel.withLanguages(getString(R.string.bilingual_voice_sample),
                            deviceLanguage().getLanguage());
                    if (usesScreenReader()) status.announceForAccessibility(sample);
                    else speakPassage(sample);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private String voiceStatus(String language) {
        return getString(localVoices.containsKey(language) ? R.string.voice_available : R.string.voice_needs_download);
    }

    private void choosePlaybackVoice() {
        Set<Voice> installed = speech == null ? null : speech.getVoices();
        if (installed == null) {
            reader.report(R.string.settings_unavailable);
            return;
        }
        var options = installed.stream().filter(voice -> !voice.isNetworkConnectionRequired())
                .filter(voice -> !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                .filter(voice -> voice.getLocale().getLanguage().equals("ar")
                        || voice.getLocale().getLanguage().equals("en"))
                .sorted(Comparator.comparing(Voice::getName))
                .collect(java.util.stream.Collectors.toList());
        if (options.isEmpty()) {
            reader.report(R.string.settings_unavailable);
            return;
        }
        String[] names = options.stream().map(voice -> voice.getLocale()
                .getDisplayName(deviceLanguage()) + " · " + voice.getName()).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(R.string.playback_voice)
                .setItems(names, (dialog, which) -> {
                    Voice selected = options.get(which);
                    String language = selected.getLocale().getLanguage();
                    getSharedPreferences("reading", MODE_PRIVATE).edit()
                            .putString("voice:" + language, selected.getName()).apply();
                    localVoices.put(language, selected);
                    if (language.equals(deviceLanguage().getLanguage())) voiceReady = true;
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void chooseReadingSetting(String key, int title, int choices, int fallback) {
        var preferences = getSharedPreferences("reading", MODE_PRIVATE);
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(choices, preferences.getInt(key, fallback), (dialog, which) -> {
                    preferences.edit().putInt(key, which).apply();
                    setSpeechRate();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    @SuppressWarnings("deprecation") // Explicit repeat for screen readers on supported Android versions.
    private void speak(String message, boolean repeat) {
        if (!canSpeak) return;
        if (usesScreenReader()) {
            if (repeat) status.announceForAccessibility(message);
            return;
        }
        if (voiceReady) {
            speech.setVoice(localVoices.get(deviceLanguage().getLanguage()));
            speech.speak(message, TextToSpeech.QUEUE_FLUSH, null, "capture-guidance");
        } else if (tone != null && (repeat || lastSpoken == R.string.ready
                || lastSpoken == R.string.photo_accepted || lastSpoken == R.string.capturing)) {
            int cue = lastSpoken == R.string.photo_accepted ? ToneGenerator.TONE_PROP_ACK
                    : ToneGenerator.TONE_PROP_BEEP;
            tone.startTone(cue, 140);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
