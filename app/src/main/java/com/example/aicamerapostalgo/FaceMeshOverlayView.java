package com.example.aicamerapostalgo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Draws segments in normalized preview coordinates. */
public final class FaceMeshOverlayView extends View {
    private static final float[] NO_SEGMENTS = new float[0];
    private final Paint wire = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] segments = NO_SEGMENTS;
    private float[] screenSegments = NO_SEGMENTS;
    private int coordinateCount;

    public FaceMeshOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        wire.setColor(Color.argb(175, 68, 192, 255));
        wire.setStrokeWidth(getResources().getDisplayMetrics().density);
    }

    void clear() {
        setSegments(NO_SEGMENTS, 0);
    }

    void setSegments(float[] normalizedSegments, int count) {
        segments = normalizedSegments;
        coordinateCount = count;
        setVisibility(count == 0 ? GONE : VISIBLE);
        updateScreenSegments();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        updateScreenSegments();
    }

    private void updateScreenSegments() {
        if (screenSegments.length < coordinateCount) {
            screenSegments = new float[coordinateCount];
        }
        int width = getWidth();
        int height = getHeight();
        for (int i = 0; i < coordinateCount; i += 2) {
            screenSegments[i] = segments[i] * width;
            screenSegments[i + 1] = segments[i + 1] * height;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (coordinateCount > 0) {
            canvas.drawLines(screenSegments, 0, coordinateCount, wire);
        }
    }
}
