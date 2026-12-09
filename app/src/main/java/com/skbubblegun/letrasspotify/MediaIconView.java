package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * Botão de ícone desenhado em vetor (sem emojis/glifos de fonte).
 * Resposta imediata ao toque: encolhe, realça, vibra e dispara o clique ao soltar.
 * O ícone play/pause faz uma transição contínua (morph) entre as duas formas.
 */
final class MediaIconView extends View {
    static final int PREV = 0, NEXT = 1, PLAY_PAUSE = 2, CLOSE = 3, MINIMIZE = 4, THEME = 5, MENU = 6, SHUFFLE = 7;

    private final int type;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int iconColor = Color.WHITE;
    private int fillColor = Color.TRANSPARENT;
    private float morph;      // 0 = play, 1 = pause
    private float nudge;      // deslocamento do ícone anterior/próximo ao clicar
    private float highlight;  // brilho de pressionado
    private boolean playingState;
    private boolean touching;
    private ValueAnimator morphAnim, nudgeAnim, highlightAnim;

    MediaIconView(Context context, int type) {
        super(context);
        this.type = type;
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setClickable(true);
        setHapticFeedbackEnabled(true);
    }

    void setColors(int icon, int fill) {
        iconColor = icon;
        fillColor = fill;
        invalidate();
    }

    void setPlaying(boolean playing, boolean animate) {
        if (type != PLAY_PAUSE || playing == playingState) return;
        playingState = playing;
        float target = playing ? 1f : 0f;
        if (morphAnim != null) morphAnim.cancel();
        if (!animate || !isLaidOut()) {
            morph = target;
            invalidate();
            return;
        }
        morphAnim = ValueAnimator.ofFloat(morph, target);
        morphAnim.setDuration(260);
        morphAnim.setInterpolator(new DecelerateInterpolator());
        morphAnim.addUpdateListener(a -> {
            morph = (Float) a.getAnimatedValue();
            invalidate();
        });
        morphAnim.start();
    }

    @Override public boolean performClick() {
        if (type == PREV) kick(-1f);
        else if (type == NEXT) kick(1f);
        return super.performClick();
    }

    /** Pequeno "empurrão" do ícone (usado quando o clique vem de um botão pai). */
    void bump(float dir) { kick(dir); }

    private void kick(final float dir) {
        if (nudgeAnim != null) nudgeAnim.cancel();
        nudgeAnim = ValueAnimator.ofFloat(0f, 1f);
        nudgeAnim.setDuration(380);
        nudgeAnim.addUpdateListener(a -> {
            nudge = dir * (float) Math.sin(Math.PI * a.getAnimatedFraction());
            invalidate();
        });
        nudgeAnim.start();
    }

    private void animateHighlight(float target) {
        if (highlightAnim != null) highlightAnim.cancel();
        highlightAnim = ValueAnimator.ofFloat(highlight, target);
        highlightAnim.setDuration(150);
        highlightAnim.addUpdateListener(a -> {
            highlight = (Float) a.getAnimatedValue();
            invalidate();
        });
        highlightAnim.start();
    }

    private boolean inside(MotionEvent e) {
        return e.getX() >= 0 && e.getX() <= getWidth() && e.getY() >= 0 && e.getY() <= getHeight();
    }

    private void release() {
        animate().scaleX(1f).scaleY(1f).setDuration(300)
                .setInterpolator(new OvershootInterpolator(3f)).start();
        animateHighlight(0f);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                animate().scaleX(0.86f).scaleY(0.86f).setDuration(90)
                        .setInterpolator(new DecelerateInterpolator()).start();
                animateHighlight(1f);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (touching && !inside(e)) {
                    touching = false;
                    release();
                }
                return true;
            case MotionEvent.ACTION_UP:
                boolean fire = touching && inside(e);
                touching = false;
                release();
                if (fire) performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                release();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private void quad(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4) {
        path.reset();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.lineTo(x4, y4);
        path.close();
        c.drawPath(path, paint);
    }

    private void tri(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
        path.reset();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        c.drawPath(path, paint);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), d = Math.min(w, h), cx = w / 2f, cy = h / 2f;
        if (fillColor != Color.TRANSPARENT) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fillColor);
            canvas.drawCircle(cx, cy, d / 2f, paint);
        }
        if (highlight > 0f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb((int) (46 * highlight), 255, 255, 255));
            canvas.drawCircle(cx, cy, d / 2f, paint);
        }
        float scale;
        if (type == PLAY_PAUSE) scale = fillColor != Color.TRANSPARENT ? 0.44f : 0.62f;
        else if (type == PREV || type == NEXT) scale = 0.58f;
        else scale = 0.5f;
        float side = d * scale;
        canvas.save();
        canvas.translate(cx - side / 2f + nudge * d * 0.14f, cy - side / 2f);
        canvas.scale(side / 24f, side / 24f);
        paint.setColor(iconColor);
        switch (type) {
            case PREV:
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(1.6f);
                quad(canvas, 5.4f, 5.6f, 7.2f, 5.6f, 7.2f, 18.4f, 5.4f, 18.4f);
                tri(canvas, 18.6f, 5.8f, 18.6f, 18.2f, 9.4f, 12f);
                break;
            case NEXT:
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(1.6f);
                quad(canvas, 16.8f, 5.6f, 18.6f, 5.6f, 18.6f, 18.4f, 16.8f, 18.4f);
                tri(canvas, 5.4f, 5.8f, 5.4f, 18.2f, 14.6f, 12f);
                break;
            case PLAY_PAUSE: {
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(1.6f);
                float m = morph;
                // metade esquerda: quadrilátero do play -> barra esquerda do pause
                quad(canvas,
                        lerp(7.4f, 6.4f, m), lerp(5.6f, 5.6f, m),
                        lerp(13f, 9.6f, m), lerp(8.8f, 5.6f, m),
                        lerp(13f, 9.6f, m), lerp(15.2f, 18.4f, m),
                        lerp(7.4f, 6.4f, m), lerp(18.4f, 18.4f, m));
                // metade direita: ponta do play -> barra direita do pause
                quad(canvas,
                        lerp(13f, 14.4f, m), lerp(8.8f, 5.6f, m),
                        lerp(18.6f, 17.6f, m), lerp(12f, 5.6f, m),
                        lerp(18.6f, 17.6f, m), lerp(12f, 18.4f, m),
                        lerp(13f, 14.4f, m), lerp(15.2f, 18.4f, m));
                break;
            }
            case CLOSE:
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f);
                canvas.drawLine(6.5f, 6.5f, 17.5f, 17.5f, paint);
                canvas.drawLine(17.5f, 6.5f, 6.5f, 17.5f, paint);
                break;
            case MINIMIZE:
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f);
                canvas.drawLine(6.5f, 16f, 17.5f, 16f, paint);
                break;
            case THEME:
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(4f, 4f, 10.6f, 10.6f, 1.8f, 1.8f, paint);
                canvas.drawRoundRect(13.4f, 4f, 20f, 10.6f, 1.8f, 1.8f, paint);
                canvas.drawRoundRect(4f, 13.4f, 10.6f, 20f, 1.8f, 1.8f, paint);
                canvas.drawRoundRect(13.4f, 13.4f, 20f, 20f, 1.8f, 1.8f, paint);
                break;
            case MENU:
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.2f);
                canvas.drawCircle(12f, 12f, 8f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12f, 12f, 2.6f, paint);
                break;
            case SHUFFLE:
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2f);
                path.reset();
                path.moveTo(3.5f, 7f);
                path.lineTo(8f, 7f);
                path.lineTo(15f, 17f);
                path.lineTo(17.6f, 17f);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(3.5f, 17f);
                path.lineTo(8f, 17f);
                path.lineTo(10.2f, 13.9f);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(12.8f, 10.1f);
                path.lineTo(15f, 7f);
                path.lineTo(17.6f, 7f);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                tri(canvas, 21f, 7f, 17.4f, 4.4f, 17.4f, 9.6f);
                tri(canvas, 21f, 17f, 17.4f, 14.4f, 17.4f, 19.6f);
                break;
            default:
                break;
        }
        canvas.restore();
    }

    @Override protected void onDetachedFromWindow() {
        if (morphAnim != null) morphAnim.cancel();
        if (nudgeAnim != null) nudgeAnim.cancel();
        if (highlightAnim != null) highlightAnim.cancel();
        super.onDetachedFromWindow();
    }
}
