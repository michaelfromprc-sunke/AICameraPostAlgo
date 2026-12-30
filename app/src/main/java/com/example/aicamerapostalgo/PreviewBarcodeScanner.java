package com.example.aicamerapostalgo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.TextureView;
import android.view.View;
import android.widget.TextView;

import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Owns preview barcode work and results. All state is accessed on the main thread. */
final class PreviewBarcodeScanner {
    private static final String TAG = "PreviewBarcodeScanner";
    private static final long SCAN_INTERVAL_MS = 250;
    private static final int MAX_FRAME_LONG_EDGE = 1280;
    private static final int MAX_VALUE_CHARS = 120;

    private final TextView resultView;
    private final BarcodeOverlayView overlay;
    private BarcodeScanner scanner;
    private boolean enabled;
    private boolean scanInFlight;
    private int generation;
    private long nextScanAtMs;
    private long framesSubmitted;
    private int lastDetectionCount;

    PreviewBarcodeScanner(TextView resultView, BarcodeOverlayView overlay) {
        this.resultView = resultView;
        this.overlay = overlay;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        resetPreview();
        Log.i(TAG, "Barcode scan " + (enabled ? "on" : "off")
                + ", submitted frames=" + framesSubmitted);
    }

    void resetPreview() {
        // Keep the single in-flight task slot until its callback releases the bitmap.
        generation++;
        nextScanAtMs = 0;
        lastDetectionCount = 0;
        overlay.setBoxes(Collections.emptyList());
        resultView.setText(R.string.barcode_scan_waiting);
        resultView.setVisibility(enabled ? View.VISIBLE : View.GONE);
    }

    void onPreviewFrame(TextureView preview, int rotationDegrees, boolean frontFacing) {
        long now = SystemClock.elapsedRealtime();
        if (!enabled || scanInFlight || now < nextScanAtMs) {
            return;
        }
        int width = preview.getWidth();
        int height = preview.getHeight();
        if (width == 0 || height == 0) {
            return;
        }
        nextScanAtMs = now + SCAN_INTERVAL_MS;
        // Scan near preview resolution; the 320px segmentation frame is too small for dense codes.
        float scale = Math.min(1f, MAX_FRAME_LONG_EDGE / (float) Math.max(width, height));
        Bitmap frame = preview.getBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)));
        if (frame == null) {
            return;
        }
        if (frontFacing) {
            // TextureView mirrors the front preview. Scan unmirrored pixels for 1D codes too.
            Bitmap unmirrored = unmirror(frame);
            frame.recycle();
            frame = unmirrored;
        }

        int requestGeneration = generation;
        boolean swapsAxes = rotationDegrees % 180 != 0;
        int resultWidth = swapsAxes ? frame.getHeight() : frame.getWidth();
        int resultHeight = swapsAxes ? frame.getWidth() : frame.getHeight();
        Bitmap submittedFrame = frame;
        scanInFlight = true;
        try {
            if (scanner == null) {
                scanner = BarcodeScanning.getClient();
            }
            scanner.process(InputImage.fromBitmap(submittedFrame, rotationDegrees))
                    .addOnCompleteListener(task -> {
                        submittedFrame.recycle();
                        scanInFlight = false;
                        if (!enabled || requestGeneration != generation) {
                            return;
                        }
                        if (task.isSuccessful()) {
                            showResults(task.getResult(), resultWidth, resultHeight,
                                    rotationDegrees, frontFacing);
                        } else {
                            showFailure(task.getException());
                        }
                    });
            framesSubmitted++;
        } catch (RuntimeException error) {
            submittedFrame.recycle();
            scanInFlight = false;
            showFailure(error);
        }
    }

    private static Bitmap unmirror(Bitmap frame) {
        Bitmap result = Bitmap.createBitmap(frame.getWidth(), frame.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.scale(-1, 1, frame.getWidth() / 2f, 0);
        canvas.drawBitmap(frame, 0f, 0f, null);
        return result;
    }

    private void showResults(List<Barcode> barcodes, int width, int height,
            int rotationDegrees, boolean frontFacing) {
        List<RectF> boxes = new ArrayList<>(barcodes.size());
        List<String> values = new ArrayList<>(barcodes.size());
        for (Barcode barcode : barcodes) {
            Rect bounds = barcode.getBoundingBox();
            if (bounds != null) {
                RectF box = new RectF(bounds.left / (float) width, bounds.top / (float) height,
                        bounds.right / (float) width, bounds.bottom / (float) height);
                // Undo the pre-inference flip in the rotated image's coordinate system.
                if (frontFacing) {
                    if (rotationDegrees % 180 == 0) {
                        box.set(1 - box.right, box.top, 1 - box.left, box.bottom);
                    } else {
                        box.set(box.left, 1 - box.bottom, box.right, 1 - box.top);
                    }
                }
                boxes.add(box);
            }
            String value = barcode.getDisplayValue();
            if (TextUtils.isEmpty(value)) {
                value = barcode.getRawValue();
            }
            if (TextUtils.isEmpty(value)) {
                value = resultView.getResources().getString(R.string.barcode_scan_binary_value);
            }
            // Treat decoded values as text only. Do not open links or log their contents.
            int end = Math.min(value.length(), MAX_VALUE_CHARS);
            if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) {
                end--;
            }
            String line = value.substring(0, end).replace('\n', ' ').replace('\r', ' ');
            if (end < value.length()) {
                line += "…";
            }
            if (!values.contains(line)) {
                values.add(line);
            }
        }

        overlay.setBoxes(boxes);
        String text = barcodes.isEmpty()
                ? resultView.getResources().getString(R.string.barcode_scan_waiting)
                : resultView.getResources().getString(R.string.barcode_scan_result,
                        barcodes.size(), TextUtils.join("\n", values));
        setResultText(text);
        if (barcodes.size() != lastDetectionCount) {
            lastDetectionCount = barcodes.size();
            Log.i(TAG, "Barcodes detected=" + lastDetectionCount);
        }
    }

    private void showFailure(Exception error) {
        overlay.setBoxes(Collections.emptyList());
        lastDetectionCount = 0;
        String message = resultView.getResources().getString(R.string.barcode_scan_failed);
        if (setResultText(message)) {
            Log.w(TAG, "Barcode inference failed", error);
        }
    }

    private boolean setResultText(String text) {
        if (TextUtils.equals(resultView.getText(), text)) {
            return false;
        }
        resultView.setText(text);
        return true;
    }

    void close() {
        enabled = false;
        resetPreview();
        if (scanner != null) {
            scanner.close();
            scanner = null;
        }
    }
}
