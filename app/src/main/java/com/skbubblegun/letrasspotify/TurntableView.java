package com.skbubblegun.letrasspotify;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

/**
 * Toca-discos: vinil enorme que "vaza" pela esquerda da tela e braço da agulha
 * no canto superior direito. Tudo é dimensionado a partir do tamanho da view.
 */
final class TurntableView extends ViewGroup {
    private final VinylView vinyl;
    private final TonearmView arm;
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float cx, cy, r;

    TurntableView(Context context) {
        super(context);
        vinyl = new VinylView(context);
        arm = new TonearmView(context);
        addView(vinyl);
        addView(arm);
        setClipChildren(true);
    }

    VinylView vinyl() { return vinyl; }
    TonearmView arm() { return arm; }

    private void computeGeometry(int w, int h) {
        r = Math.min(0.6f * w, 0.46f * h);
        cx = 0.467f * r;
        cy = h / 2f;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        computeGeometry(w, h);
        int d = Math.max(1, Math.round(2f * r));
        vinyl.measure(MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY));
        arm.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int rr, int b) {
        int w = rr - l, h = b - t;
        computeGeometry(w, h);
        vinyl.layout(Math.round(cx - r), Math.round(cy - r), Math.round(cx + r), Math.round(cy + r));
        arm.layout(0, 0, w, h);
        arm.setGeometry(cx, cy, r);
        shadow.setShader(new RadialGradient(cx, cy + 0.03f * r, 1.07f * r,
                new int[]{0x00000000, 0x4D000000, 0x00000000}, new float[]{0f, 0.92f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (r > 0f) canvas.drawCircle(cx, cy + 0.03f * r, 1.07f * r, shadow);
        super.dispatchDraw(canvas);
    }
}
