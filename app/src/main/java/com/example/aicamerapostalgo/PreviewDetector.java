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

import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.common.InputImage;

import java.util.Collections;
import java.util.List;

/** Runs one independent preview detector. State and task callbacks stay on the main thread. */
abstract class PreviewDetector<T> {
    private final String tag = getClass().getSimpleName();
    private final TextView resultView;
    private final DetectionOverlayView overlay;
    private final String name;
    private final int waitingText;
    private final int failureText;
    private final int maxFrameLongEdge;
    private final long intervalMs;

    private boolean enabled;
    private boolean inFlight;
    private int generation;
    private int lastDetectionCount;
    private long nextFrameAtMs;
    private long framesSubmitted;

    PreviewDetector(TextView resultView, DetectionOverlayView overlay, String name,
            int waitingText, int failureText, int maxFrameLongEdge, long intervalMs) {
        this.resultView = resultView;
        this.overlay = overlay;
        this.name = name;
        this.waitingText = waitingText;
        this.failureText = failureText;
        this.maxFrameLongEdge = maxFrameLongEdge;
        this.intervalMs = intervalMs;
    }

    final void setEnabled(boolean enabled) {
        this.enabled = enabled;
        resetPreview();
        Log.i(tag, name + (enabled ? " on" : " off") + ", submitted frames=" + framesSubmitted);
    }

    final void resetPreview() {
        // Invalidate the result, but wait for the in-flight task to release its input bitmap.
        generation++;
        nextFrameAtMs = 0;
        lastDetectionCount = -1;
        overlay.setBoxes(Collections.emptyList());
        setResultText(text(waitingText));
        resultView.setVisibility(enabled ? View.VISIBLE : View.GONE);
    }

    final void onPreviewFrame(TextureView preview, int rotationDegrees, boolean frontFacing) {
        if (!enabled || inFlight) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        int width = preview.getWidth();
        int height = preview.getHeight();
        if (now < nextFrameAtMs || width <= 0 || height <= 0) {
            return;
        }
        nextFrameAtMs = now + intervalMs;
        float scale = Math.min(1f, maxFrameLongEdge / (float) Math.max(width, height));
        Bitmap frame = preview.getBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)));
        if (frame == null) {
            return;
        }

        // The front TextureView is mirrored. Run the models on unmirrored pixels, then map back.
        Bitmap input = frontFacing ? unmirror(frame) : frame;
        if (input != frame) {
            frame.recycle();
        }
        FrameGeometry geometry = new FrameGeometry(input.getWidth(), input.getHeight(),
                rotationDegrees, frontFacing);
        int requestGeneration = generation;
        Task<List<T>> task;
        try {
            task = detect(InputImage.fromBitmap(input, rotationDegrees));
        } catch (RuntimeException error) {
            input.recycle();
            showFailure(error);
            return;
        }
        inFlight = true;
        framesSubmitted++;
        task.addOnCompleteListener(completed -> {
            input.recycle();
            inFlight = false;
            if (!enabled || requestGeneration != generation) {
                return;
            }
            if (!completed.isSuccessful()) {
                showFailure(completed.getException());
                return;
            }
            List<T> detections = completed.getResult();
            showResults(detections, geometry);
            if (detections.size() != lastDetectionCount) {
                lastDetectionCount = detections.size();
                Log.i(tag, name + " count=" + lastDetectionCount);
            }
        });
    }

    private static Bitmap unmirror(Bitmap frame) {
        Bitmap result = Bitmap.createBitmap(frame.getWidth(), frame.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.scale(-1, 1, frame.getWidth() / 2f, 0);
        canvas.drawBitmap(frame, 0f, 0f, null);
        return result;
    }

    private void showFailure(Exception error) {
        overlay.setBoxes(Collections.emptyList());
        lastDetectionCount = -1;
        if (setResultText(text(failureText))) {
            Log.w(tag, name + " inference failed", error);
        }
    }

    private boolean setResultText(String result) {
        if (TextUtils.equals(resultView.getText(), result)) {
            return false;
        }
        resultView.setText(result);
        return true;
    }

    final String text(int resourceId, Object... args) {
        return resultView.getResources().getString(resourceId, args);
    }

    final void render(List<RectF> boxes, String result) {
        overlay.setBoxes(boxes);
        setResultText(result);
    }

    final void close() {
        enabled = false;
        resetPreview();
        closeDetector();
    }

    abstract Task<List<T>> detect(InputImage image);
    abstract void showResults(List<T> detections, FrameGeometry geometry);
    abstract void closeDetector();

    static final class FrameGeometry {
        private final int width;
        private final int height;
        private final boolean flipX;
        private final boolean flipY;

        FrameGeometry(int inputWidth, int inputHeight, int rotationDegrees, boolean mirrored) {
            boolean swapsAxes = rotationDegrees % 180 != 0;
            width = swapsAxes ? inputHeight : inputWidth;
            height = swapsAxes ? inputWidth : inputHeight;
            flipX = mirrored && !swapsAxes;
            flipY = mirrored && swapsAxes;
        }

        RectF previewBox(Rect bounds) {
            float left = bounds.left / (float) width;
            float right = bounds.right / (float) width;
            float top = bounds.top / (float) height;
            float bottom = bounds.bottom / (float) height;
            // Undo the input flip in the rotated ML Kit coordinates.
            return new RectF(flipX ? 1 - right : left, flipY ? 1 - bottom : top,
                    flipX ? 1 - left : right, flipY ? 1 - top : bottom);
        }
    }
}
