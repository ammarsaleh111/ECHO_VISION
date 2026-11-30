package org.echovision.capture;

import android.Manifest;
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
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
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

import java.nio.ByteBuffer;
import java.util.Comparator;
import java.util.Locale;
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

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final CaptureStability stability = new CaptureStability();
    private final PageQuality quality = new PageQuality();

    private PreviewView preview;
    private ImageView review;
    private TextView status;
    private Button action;
    private Button torch;
    private Switch autoCapture;
    private ProcessCameraProvider provider;
    private ImageCapture shutter;
    private TextToSpeech speech;
    private ToneGenerator tone;
    private boolean voiceReady;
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
        stability.reset();
        if (openCvReady && !hasPhoto && !busy) {
            if (hasCameraPermission()) {
                openCamera();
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

        autoCapture = new Switch(this);
        autoCapture.setText(R.string.auto_capture);
        autoCapture.setMinHeight(dp(56));
        autoCapture.setChecked(getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(AUTO_CAPTURE, false));
        autoCapture.setOnCheckedChangeListener((button, enabled) -> {
            stability.reset();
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
                bindCamera();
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
        if (stable && autoCapture.isChecked()) {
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
        busy = false;
        hasPhoto = true;
        provider.unbindAll();
        shutter = null;
        torch.setVisibility(View.GONE);
        preview.setVisibility(View.GONE);
        review.setImageBitmap(image);
        review.setVisibility(View.VISIBLE);
        updateAction();
        action.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        showMessage(R.string.photo_accepted);
    }

    private void rejected(String message) {
        busy = false;
        if (autoCapture.isChecked()) {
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
        autoCapture.setEnabled(!busy && !hasPhoto && !terminalFailure);
        torch.setEnabled(!busy);
    }

    private void showGuidance(int message, long now) {
        if (message != lastSpoken && now - lastSpeechTime >= GUIDANCE_PAUSE_MS) {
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

    private void configureVoice(int result) {
        if (isDestroyed() || result != TextToSpeech.SUCCESS || speech == null) {
            return;
        }
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        Set<Voice> voices = speech.getVoices();
        if (voices != null) {
            voiceReady = voices.stream()
                    .filter(voice -> !voice.isNetworkConnectionRequired())
                    .filter(voice -> !voice.getFeatures().contains(
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                    .filter(voice -> voice.getLocale().getLanguage().equals(locale.getLanguage()))
                    .sorted(Comparator.<Voice>comparingInt(voice ->
                            voice.getLocale().equals(locale) ? 1 : 0).reversed()
                            .thenComparing(Comparator.comparingInt(Voice::getQuality).reversed()))
                    .anyMatch(voice -> speech.setVoice(voice) == TextToSpeech.SUCCESS);
        }
        if (voiceReady) {
            speak(status.getText().toString(), false);
        }
    }

    @SuppressWarnings("deprecation") // Explicit repeat for screen readers on supported Android versions.
    private void speak(String message, boolean repeat) {
        if (!canSpeak) return;
        AccessibilityManager accessibility = getSystemService(AccessibilityManager.class);
        if (accessibility != null && accessibility.isTouchExplorationEnabled()) {
            if (repeat) status.announceForAccessibility(message);
            return;
        }
        if (voiceReady) {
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
