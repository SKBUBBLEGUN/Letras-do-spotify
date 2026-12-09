package com.skbubblegun.letrasspotify;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

/** Pequenos utilitários visuais compartilhados pelo app e pela janela flutuante. */
final class Ui {
    static final int GREEN = Color.rgb(30, 215, 96);
    static final int BASE = Color.rgb(11, 11, 14);

    private Ui() { }

    static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    static Typeface medium() { return Typeface.create("sans-serif-medium", Typeface.NORMAL); }
    static Typeface bold() { return Typeface.create("sans-serif", Typeface.BOLD); }

    static GradientDrawable rect(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    static GradientDrawable rect(int color, float radius, int strokeWidth, int strokeColor) {
        GradientDrawable d = rect(color, radius);
        d.setStroke(strokeWidth, strokeColor);
        return d;
    }

    static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Mistura opaca: t = 0 devolve "from", t = 1 devolve "to". */
    static int blend(int from, int to, float t) {
        float u = 1f - t;
        return Color.rgb((int) (Color.red(from) * u + Color.red(to) * t),
                (int) (Color.green(from) * u + Color.green(to) * t),
                (int) (Color.blue(from) * u + Color.blue(to) * t));
    }

    /** Efeito de toque: encolhe ao pressionar e volta com leve "mola" ao soltar. */
    static void press(View v) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90)
                            .setInterpolator(new DecelerateInterpolator()).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(260)
                            .setInterpolator(new OvershootInterpolator(2.5f)).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    /** Entrada em cascata: cada view surge subindo suavemente. */
    static void stagger(float dy, long start, long step, View... views) {
        long delay = start;
        for (View v : views) {
            v.setAlpha(0f);
            v.setTranslationY(dy);
            v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            delay += step;
        }
    }

    /** Troca o texto com um fade + deslize curto (ou direto, sem animação). */
    static void swapText(final TextView v, final String s, boolean animate, final float dy) {
        if (s.contentEquals(v.getText())) return;
        v.animate().cancel();
        if (!animate) {
            v.setText(s);
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.animate().alpha(0f).translationY(-dy).setDuration(110).withEndAction(() -> {
            v.setText(s);
            v.setTranslationY(dy);
            v.animate().alpha(1f).translationY(0f).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }).start();
    }
}
