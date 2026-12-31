package com.example.aicamerapostalgo;

import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextUtils;
import android.widget.TextView;

import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.ArrayList;
import java.util.List;

final class PreviewBarcodeScanner extends PreviewDetector<Barcode> {
    private static final long SCAN_INTERVAL_MS = 250;
    private static final int MAX_FRAME_LONG_EDGE = 1280;
    private static final int MAX_VALUE_CHARS = 120;

    private final DetectionOverlayView overlay;
    private BarcodeScanner scanner;

    PreviewBarcodeScanner(TextView resultView, DetectionOverlayView overlay) {
        // Preserve near-preview resolution: the small segmentation frame is too small for dense codes.
        super(resultView, overlay::clear, "Barcode scan", R.string.barcode_scan_waiting,
                R.string.barcode_scan_failed, MAX_FRAME_LONG_EDGE, SCAN_INTERVAL_MS);
        this.overlay = overlay;
    }

    @Override
    Task<List<Barcode>> detect(InputImage image, int requestGeneration) {
        if (scanner == null) {
            scanner = BarcodeScanning.getClient();
        }
        return scanner.process(image);
    }

    @Override
    void showResults(List<Barcode> barcodes, FrameGeometry geometry, long elapsedMs) {
        List<RectF> boxes = new ArrayList<>(barcodes.size());
        List<String> values = new ArrayList<>(barcodes.size());
        for (Barcode barcode : barcodes) {
            Rect bounds = barcode.getBoundingBox();
            if (bounds != null) {
                boxes.add(geometry.previewBox(bounds));
            }
            String value = barcode.getDisplayValue();
            if (TextUtils.isEmpty(value)) {
                value = barcode.getRawValue();
            }
            if (TextUtils.isEmpty(value)) {
                value = text(R.string.barcode_scan_binary_value);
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

        String result = barcodes.isEmpty() ? text(R.string.barcode_scan_waiting)
                : text(R.string.barcode_scan_result, barcodes.size(), TextUtils.join("\n", values));
        overlay.setBoxes(boxes);
        setResultText(result);
    }

    @Override
    void closeDetector() {
        if (scanner != null) {
            scanner.close();
            scanner = null;
        }
    }
}
