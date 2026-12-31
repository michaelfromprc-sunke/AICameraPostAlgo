package com.example.aicamerapostalgo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;
import java.util.List;

/** Draws boxes already normalized to the visible preview. */
public final class DetectionOverlayView extends View {
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<RectF> boxes = Collections.emptyList();

    public DetectionOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        outline.setColor(Color.rgb(79, 230, 181));
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2 * getResources().getDisplayMetrics().density);
    }

    void setOutlineColor(int color) {
        outline.setColor(color);
        invalidate();
    }

    void clear() {
        setBoxes(Collections.emptyList());
    }

    void setBoxes(List<RectF> boxes) {
        this.boxes = boxes;
        int visibility = boxes.isEmpty() ? GONE : VISIBLE;
        if (visibility != getVisibility()) {
            setVisibility(visibility);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (RectF box : boxes) {
            canvas.drawRect(box.left * getWidth(), box.top * getHeight(),
                    box.right * getWidth(), box.bottom * getHeight(), outline);
        }
    }
}
