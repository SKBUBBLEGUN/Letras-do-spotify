package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/**
 * Braço da agulha do toca-discos. Ao tocar, a agulha desce no disco e vai se
 * aproximando do centro conforme a música avança; ao pausar, o braço volta ao repouso.
 */
final class TonearmView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private float cx, cy, r, progress, engage;
    private Shader tubeShader;
    private ValueAnimator anim;

    TonearmView(Context context) { super(context); }

    void setGeometry(float centerX, float centerY, float radius) {
        cx = centerX;
        cy = centerY;
        r = radius;
        tubeShader = new LinearGradient(0, -0.018f * r, 0, 0.018f * r,
                new int[]{0xFFE6E6E6, 0xFF8A8A8A, 0xFFCDCDCD}, null, Shader.TileMode.CLAMP);
        invalidate();
    }

    void setProgress(float p) {
        float np = Math.max(0f, Math.min(1f, p));
        if (Math.abs(np - progress) < 0.0005f) return;
        progress = np;
        if (engage > 0f) invalidate();
    }

    void setPlaying(boolean on, boolean animate) {
        float target = on ? 1f : 0f;
        if (anim != null) anim.cancel();
        if (!animate || !isLaidOut()) {
            engage = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(engage, target);
        anim.setDuration(on ? 1100 : 800);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        anim.addUpdateListener(a -> {
            engage = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    /** Direção do braço (radianos) para a agulha tocar o disco a "needleR" do centro. */
    private float angleFor(float needleR, float px, float py, float len) {
        float dx = cx - px, dy = cy - py;
        float d = (float) Math.hypot(dx, dy);
        double cosA = (len * len + d * d - needleR * needleR) / (2.0 * len * d);
        cosA = Math.max(-1.0, Math.min(1.0, cosA));
        return (float) (Math.atan2(dy, dx) - Math.acos(cosA));
    }

    @Override protected void onDraw(Canvas c) {
        if (r <= 0f) return;
        float px = cx + 0.985f * r, py = cy - 0.76f * r, len = 1.6f * r;
        // base (plinto)
        rf.set(px - 0.246f * r, py - 0.23f * r, px + 0.208f * r, py + 0.43f * r);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x26000000);
        c.drawRoundRect(rf, 0.2f * r, 0.2f * r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, r * 0.004f));
        paint.setColor(0x1AFFFFFF);
        c.drawRoundRect(rf, 0.2f * r, 0.2f * r, paint);
        paint.setStyle(Paint.Style.FILL);

        float rest = angleFor(1.16f * r, px, py, len);
        float play = angleFor((0.92f - 0.40f * progress) * r, px, py, len);
        float ang = rest + (play - rest) * engage;

        c.save();
        c.translate(px, py);
        c.rotate((float) Math.toDegrees(ang));
        // sombra
        paint.setColor(0x33000000);
        rf.set(0.14f * r, 0.017f * r, len - 0.08f * r, 0.053f * r);
        c.drawRoundRect(rf, 0.01f * r, 0.01f * r, paint);
        // contrapeso
        paint.setColor(0xFF1B1B1E);
        rf.set(-0.36f * r, -0.075f * r, -0.05f * r, 0.075f * r);
        c.drawRoundRect(rf, 0.03f * r, 0.03f * r, paint);
        // articulação
        rf.set(-0.07f * r, -0.1f * r, 0.16f * r, 0.1f * r);
        c.drawRoundRect(rf, 0.04f * r, 0.04f * r, paint);
        // tubo prateado
        rf.set(0.12f * r, -0.018f * r, len - 0.1f * r, 0.018f * r);
        paint.setShader(tubeShader);
        c.drawRoundRect(rf, 0.01f * r, 0.01f * r, paint);
        paint.setShader(null);
        // cápsula e agulha
        c.save();
        c.rotate(-20f, len - 0.08f * r, 0f);
        paint.setColor(0xFF1A1A1C);
        rf.set(len - 0.2f * r, -0.06f * r, len + 0.02f * r, 0.06f * r);
        c.drawRoundRect(rf, 0.025f * r, 0.025f * r, paint);
        paint.setColor(0xFF343438);
        rf.set(len - 0.02f * r, 0.03f * r, len + 0.03f * r, 0.1f * r);
        c.drawRoundRect(rf, 0.01f * r, 0.01f * r, paint);
        c.restore();
        // eixo
        paint.setColor(0xFF2A2A2E);
        c.drawCircle(0f, 0f, 0.075f * r, paint);
        paint.setColor(0x33FFFFFF);
        c.drawCircle(-0.015f * r, -0.015f * r, 0.03f * r, paint);
        c.restore();
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }
}
