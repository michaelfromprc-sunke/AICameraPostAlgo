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

import java.util.List;

/** Runs one independent preview detector. State and task callbacks stay on the main thread. */
abstract class PreviewDetector<T> {
    private final String tag = getClass().getSimpleName();
    private final TextView resultView;
    private final Runnable clearOverlay;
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

    PreviewDetector(TextView resultView, Runnable clearOverlay, String name,
            int waitingText, int failureText, int maxFrameLongEdge, long intervalMs) {
        this.resultView = resultView;
        this.clearOverlay = clearOverlay;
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
        clearOverlay.run();
        setResultText(text(waitingText));
        resultView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (!inFlight) {
            onPreviewReset();
        }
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
        long startedAt = SystemClock.elapsedRealtime();
        try {
            task = detect(InputImage.fromBitmap(input, rotationDegrees), requestGeneration);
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
            if (!isCurrentPreview(requestGeneration)) {
                onPreviewReset();
                return;
            }
            if (!completed.isSuccessful()) {
                showFailure(completed.getException());
                return;
            }
            List<T> detections = completed.getResult();
            showResults(detections, geometry, SystemClock.elapsedRealtime() - startedAt);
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
        clearOverlay.run();
        lastDetectionCount = -1;
        if (setResultText(text(failureText))) {
            Log.w(tag, name + " inference failed", error);
        }
    }

    final boolean setResultText(String result) {
        if (TextUtils.equals(resultView.getText(), result)) {
            return false;
        }
        resultView.setText(result);
        return true;
    }

    final String text(int resourceId, Object... args) {
        return resultView.getResources().getString(resourceId, args);
    }

    final void close() {
        enabled = false;
        resetPreview();
        closeDetector();
    }

    // Called after invalidating the stream, once no task still owns an input bitmap.
    void onPreviewReset() {}

    final boolean isCurrentPreview(int requestGeneration) {
        return enabled && requestGeneration == generation;
    }

    abstract Task<List<T>> detect(InputImage image, int requestGeneration);
    abstract void showResults(List<T> detections, FrameGeometry geometry, long elapsedMs);
    abstract void closeDetector();

    static final class FrameGeometry {
        private final int width;
        private final int height;
        private final boolean frontFacing;
        private final boolean flipX;
        private final boolean flipY;

        FrameGeometry(int inputWidth, int inputHeight, int rotationDegrees, boolean frontFacing) {
            boolean swapsAxes = rotationDegrees % 180 != 0;
            width = swapsAxes ? inputHeight : inputWidth;
            height = swapsAxes ? inputWidth : inputHeight;
            this.frontFacing = frontFacing;
            flipX = frontFacing && !swapsAxes;
            flipY = frontFacing && swapsAxes;
        }

        boolean isFrontFacing() {
            return frontFacing;
        }

        // The SDK returns coordinates in the rotated input. Restore the TextureView mirror.
        float previewX(float x) {
            return flipX ? 1f - x / width : x / width;
        }

        float previewY(float y) {
            return flipY ? 1f - y / height : y / height;
        }

        RectF previewBox(Rect bounds) {
            return new RectF(previewX(flipX ? bounds.right : bounds.left),
                    previewY(flipY ? bounds.bottom : bounds.top),
                    previewX(flipX ? bounds.left : bounds.right),
                    previewY(flipY ? bounds.top : bounds.bottom));
        }
    }
}
