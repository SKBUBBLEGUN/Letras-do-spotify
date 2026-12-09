package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Barra de progresso fina; quando interativa, o marcador cresce ao arrastar. */
final class SeekBarView extends View {
    interface Listener {
        void onStart();
        void onChange(float fraction);
        void onStop(float fraction);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private float progress, grow;
    private boolean dragging, interactive = true;
    private Listener listener;
    private int fillColor = Ui.GREEN;
    private int trackColor = Color.argb(64, 255, 255, 255);
    private boolean alwaysThumb;
    private int thumbColor = Color.WHITE;
    private ValueAnimator growAnim;

    SeekBarView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
    }

    void setListener(Listener l) { listener = l; }

    void setTrackColor(int color) {
        trackColor = color;
        invalidate();
    }

    /** Marcador sempre visível (barra não interativa): anel branco com miolo colorido. */
    void setAlwaysThumb(boolean on, int color) {
        alwaysThumb = on;
        thumbColor = color;
        invalidate();
    }

    void setFillColor(int color) {
        fillColor = color;
        invalidate();
    }

    void setInteractive(boolean value) {
        interactive = value;
        invalidate();
    }

    void setProgress(float p) {
        if (dragging) return;
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    private float inset() { return interactive ? density * 8f : 0f; }

    private void animateGrow(float target) {
        if (growAnim != null) growAnim.cancel();
        growAnim = ValueAnimator.ofFloat(grow, target);
        growAnim.setDuration(160);
        growAnim.addUpdateListener(a -> {
            grow = (Float) a.getAnimatedValue();
            invalidate();
        });
        growAnim.start();
    }

    private void updateFrom(float x) {
        float inset = inset();
        float span = Math.max(1f, getWidth() - 2 * inset);
        progress = Math.max(0f, Math.min(1f, (x - inset) / span));
        invalidate();
        if (listener != null) listener.onChange(progress);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!interactive) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                animateGrow(1f);
                if (listener != null) listener.onStart();
                updateFrom(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) updateFrom(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) updateFrom(e.getX());
                    dragging = false;
                    animateGrow(0f);
                    if (listener != null) listener.onStop(progress);
                }
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), inset = inset(), cy = h / 2f;
        float trackH = density * (interactive ? 3f + 2f * grow : 3f);
        float left = inset, right = w - inset;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(trackColor);
        rect.set(left, cy - trackH / 2f, right, cy + trackH / 2f);
        c.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);
        float fillRight = left + (right - left) * progress;
        paint.setColor(fillColor);
        rect.set(left, cy - trackH / 2f, Math.max(left + trackH, fillRight), cy + trackH / 2f);
        c.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);
        if (interactive) {
            paint.setColor(fillColor);
            c.drawCircle(fillRight, cy, density * (3.5f + 3.5f * grow), paint);
        } else if (alwaysThumb) {
            float x = Math.max(left + density * 5f, Math.min(right - density * 5f, fillRight));
            paint.setColor(Color.WHITE);
            c.drawCircle(x, cy, density * 5.5f, paint);
            paint.setColor(thumbColor);
            c.drawCircle(x, cy, density * 3.6f, paint);
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (growAnim != null) growAnim.cancel();
        super.onDetachedFromWindow();
    }
}
