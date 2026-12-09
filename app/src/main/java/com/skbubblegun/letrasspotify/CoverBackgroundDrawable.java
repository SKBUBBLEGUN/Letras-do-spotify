package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Fundo arredondado da janela flutuante: a capa do álbum (recortada para preencher),
 * com uma camada escura por cima para manter a letra legível.
 * Ao trocar de música, a capa nova surge em fade sobre a anterior.
 */
final class CoverBackgroundDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private final float radius, strokeWidth;
    private Bitmap cur, prev;
    private BitmapShader curShader, prevShader;
    private float fade = 1f;
    private int tint = Ui.GREEN;
    private ValueAnimator anim;

    CoverBackgroundDrawable(float radius, float strokeWidth) {
        this.radius = radius;
        this.strokeWidth = strokeWidth;
    }

    void setAccentTint(int color) {
        tint = color;
        invalidateSelf();
    }

    void setArt(Bitmap bitmap, boolean animate) {
        if (bitmap == cur) return;
        if (anim != null) anim.cancel();
        prev = cur;
        prevShader = curShader;
        cur = bitmap;
        curShader = bitmap == null ? null : new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        if (!animate) {
            prev = null;
            prevShader = null;
            fade = 1f;
            invalidateSelf();
            return;
        }
        fade = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(550);
        anim.addUpdateListener(a -> {
            fade = (Float) a.getAnimatedValue();
            if (fade >= 1f) {
                prev = null;
                prevShader = null;
            }
            invalidateSelf();
        });
        anim.start();
    }

    private void fit(BitmapShader shader, Bitmap b) {
        float scale = Math.max(rect.width() / b.getWidth(), rect.height() / b.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate(rect.left + (rect.width() - b.getWidth() * scale) / 2f,
                rect.top + (rect.height() - b.getHeight() * scale) / 2f);
        shader.setLocalMatrix(matrix);
    }

    private void drawCover(Canvas c, BitmapShader shader, Bitmap b, float alpha) {
        if (shader == null || b == null || alpha <= 0f) return;
        fit(shader, b);
        paint.setShader(shader);
        paint.setAlpha((int) (255 * Math.min(1f, alpha)));
        c.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);
        paint.setAlpha(255);
    }

    @Override public void draw(Canvas c) {
        rect.set(getBounds());
        if (rect.isEmpty()) return;
        // base: degradê na cor de destaque (aparece quando não há capa)
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                Ui.withAlpha(Ui.blend(Ui.BASE, tint, 0.45f), 250), Ui.withAlpha(Ui.BASE, 250), Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);
        // capa (com fade entre a anterior e a nova)
        if (prev != null) drawCover(c, prevShader, prev, 1f - fade);
        drawCover(c, curShader, cur, fade);
        // camada escura para legibilidade, mais forte embaixo (onde ficam os controles)
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                new int[]{0x26000000, 0x45000000, 0x8C000000}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);
        // borda fina
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(strokeWidth);
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(rect, radius, radius, paint);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter colorFilter) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
