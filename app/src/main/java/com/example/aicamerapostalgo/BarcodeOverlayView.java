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

public final class BarcodeOverlayView extends View {
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<RectF> boxes = Collections.emptyList();

    public BarcodeOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        outline.setColor(Color.rgb(79, 230, 181));
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2 * getResources().getDisplayMetrics().density);
    }

    // 坐标已按实际显示方向转换到 [0, 1]，不依赖预览的像素尺寸。
    void setBoxes(List<RectF> boxes) {
        this.boxes = boxes;
        setVisibility(boxes.isEmpty() ? GONE : VISIBLE);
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
