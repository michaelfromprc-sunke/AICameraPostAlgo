package com.example.aicamerapostalgo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Draws a 2D skeleton from normalized coordinates in the camera preview. */
public final class PoseOverlayView extends View {
    private static final float[] NO_COORDINATES = new float[0];
    private final Paint bones = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint landmarks = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] points = NO_COORDINATES;
    private float[] lines = NO_COORDINATES;
    private float[] screenPoints = NO_COORDINATES;
    private float[] screenLines = NO_COORDINATES;
    private int pointFloats;
    private int lineFloats;

    public PoseOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        int color = Color.rgb(255, 64, 181);
        float density = getResources().getDisplayMetrics().density;
        bones.setColor(color);
        bones.setStrokeWidth(2f * density);
        landmarks.setColor(color);
        landmarks.setStrokeCap(Paint.Cap.ROUND);
        landmarks.setStrokeWidth(5f * density);
    }

    void clear() {
        if (pointFloats > 0) {
            setSkeleton(NO_COORDINATES, 0, NO_COORDINATES, 0);
        }
    }

    void setSkeleton(float[] points, int pointFloats, float[] lines, int lineFloats) {
        // The detector updates these buffers and draws the overlay on the same UI thread.
        this.points = points;
        this.pointFloats = pointFloats;
        this.lines = lines;
        this.lineFloats = lineFloats;
        if (screenPoints.length < points.length) {
            screenPoints = new float[points.length];
        }
        if (screenLines.length < lines.length) {
            screenLines = new float[lines.length];
        }
        int visibility = pointFloats == 0 ? INVISIBLE : VISIBLE;
        if (getVisibility() != visibility) {
            setVisibility(visibility);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (lineFloats > 0) {
            scaleToView(lines, screenLines, lineFloats);
            canvas.drawLines(screenLines, 0, lineFloats, bones);
        }
        if (pointFloats > 0) {
            scaleToView(points, screenPoints, pointFloats);
            canvas.drawPoints(screenPoints, 0, pointFloats, landmarks);
        }
    }

    private void scaleToView(float[] normalized, float[] screen, int count) {
        int width = getWidth();
        int height = getHeight();
        for (int i = 0; i < count; i += 2) {
            screen[i] = normalized[i] * width;
            screen[i + 1] = normalized[i + 1] * height;
        }
    }
}
