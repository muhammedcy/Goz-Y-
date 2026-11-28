package com.muhammedcy.readguard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** A smooth circular progress ring with rounded ends. */
public class RingView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint prog = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float progress = 0f;

    public RingView(Context c) {
        this(c, null);
    }

    public RingView(Context c, AttributeSet a) {
        super(c, a);
        float d = getResources().getDisplayMetrics().density;
        for (Paint p : new Paint[]{track, prog}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(10 * d);
        }
        track.setColor(0x22000000);
        prog.setColor(0xFF2C7A69);
    }

    public void setStrokeDp(float dp) {
        float px = dp * getResources().getDisplayMetrics().density;
        track.setStrokeWidth(px);
        prog.setStrokeWidth(px);
        invalidate();
    }

    public void setColors(int trackColor, int progressColor) {
        track.setColor(trackColor);
        prog.setColor(progressColor);
        invalidate();
    }

    public void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float half = prog.getStrokeWidth() / 2f + 1;
        rect.set(half, half, getWidth() - half, getHeight() - half);
        canvas.drawArc(rect, 0, 360, false, track);
        if (progress > 0f) {
            canvas.drawArc(rect, -90, Math.max(1f, 360f * progress), false, prog);
        }
    }
}
