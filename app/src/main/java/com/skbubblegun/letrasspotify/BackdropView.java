package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** Fundo em degradê vertical; as cores trocam com animação suave. */
final class BackdropView extends View {
    private final Paint paint = new Paint();
    private int top = Ui.blend(Ui.BASE, Ui.GREEN, 0.42f);
    private int bottom = Ui.BASE;
    private ValueAnimator anim;

    BackdropView(Context context) { super(context); }

    /** Degradê a partir de uma cor de destaque (tela de login). */
    void setTint(int tint, boolean animate) {
        setTheme(Ui.blend(Ui.BASE, tint, 0.42f), Ui.BASE, animate);
    }

    void setTheme(final int newTop, final int newBottom, boolean animate) {
        if (anim != null) anim.cancel();
        if (!animate || !isLaidOut() || (newTop == top && newBottom == bottom)) {
            top = newTop;
            bottom = newBottom;
            rebuild();
            invalidate();
            return;
        }
        final int fromTop = top, fromBottom = bottom;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(650);
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            top = Ui.blend(fromTop, newTop, f);
            bottom = Ui.blend(fromBottom, newBottom, f);
            rebuild();
            invalidate();
        });
        anim.start();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        rebuild();
    }

    private void rebuild() {
        int h = getHeight();
        if (h <= 0) return;
        paint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        if (paint.getShader() == null) rebuild();
        c.drawRect(0, 0, getWidth(), getHeight(), paint);
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }
}
