package com.example.aicamerapostalgo;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.SegmentationMask;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import java.nio.ByteBuffer;

final class SegmentationProcessor {
    interface Callback {
        void onMask(Bitmap bitmap, int width, int height, long elapsedMs);
        void onError(Exception error);
    }

    private final com.google.mlkit.vision.segmentation.Segmenter segmenter;

    SegmentationProcessor(int detectorMode) {
        segmenter = Segmentation.getClient(new SelfieSegmenterOptions.Builder()
                .setDetectorMode(detectorMode)
                .enableRawSizeMask()
                .build());
    }

    void process(Bitmap input, Callback callback) {
        process(input, 0, callback);
    }

    void process(Bitmap input, int rotationDegrees, Callback callback) {
        long started = System.nanoTime();
        segmenter.process(InputImage.fromBitmap(input, rotationDegrees))
                .addOnSuccessListener(mask -> callback.onMask(
                        toBitmap(mask), mask.getWidth(), mask.getHeight(),
                        (System.nanoTime() - started) / 1_000_000L))
                .addOnFailureListener(callback::onError);
    }

    private Bitmap toBitmap(SegmentationMask mask) {
        int width = mask.getWidth();
        int height = mask.getHeight();
        int[] pixels = new int[width * height];
        ByteBuffer values = mask.getBuffer();
        for (int i = 0; i < pixels.length; i++) {
            int alpha = Math.round(Math.max(0f, Math.min(1f, values.getFloat())) * 255f);
            // 半透明红色 overlay，直接叠在预览画布上便于调试
            pixels[i] = Color.argb(alpha, 255, 60, 60);
        }

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }

    void close() {
        segmenter.close();
    }
}
