package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Vinil com capa do álbum no selo central e vários estilos (clássico, mármore,
 * respingos e colorido translúcido), que usam a cor de destaque da capa.
 * A rotação tem inércia (acelera ao tocar, desacelera até parar ao pausar) e usa
 * setRotation (GPU): o desenho só é refeito quando algo muda.
 */
final class VinylView extends View {
    static final int STYLE_CLASSIC = 0, STYLE_MARBLE = 1, STYLE_SPLATTER = 2, STYLE_CLEAR = 3;
    private static final float FULL_SPEED = 200f; // graus/s (33 1/3 rpm)

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF dst = new RectF();
    private final float density;
    private Bitmap art;
    private BitmapShader artShader;
    private SweepGradient sheen;
    private int accent = Ui.GREEN;
    private int style = STYLE_CLASSIC;
    private Bitmap bodyCur, bodyPrev;
    private float bodyFade = 1f;
    private long bodyKey = -1;
    private int bodyToken;
    private ValueAnimator bodyAnim;
    private boolean spinning, running;
    private float angle, velocity;
    private long lastFrame;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            float dt = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
            lastFrame = now;
            float goal = spinning ? FULL_SPEED : 0f;
            float tau = spinning ? 0.35f : 0.8f;
            velocity += (goal - velocity) * (1f - (float) Math.exp(-dt / tau));
            angle = (angle + velocity * dt) % 360f;
            setRotation(angle);
            if (spinning || velocity > 1.5f) {
                postOnAnimation(this);
            } else {
                velocity = 0f;
                running = false;
                lastFrame = 0;
            }
        }
    };

    VinylView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    void setSpinning(boolean on) {
        spinning = on;
        startLoopIfNeeded();
    }

    private void startLoopIfNeeded() {
        if ((spinning || velocity > 0.5f) && !running) {
            running = true;
            lastFrame = 0;
            postOnAnimation(frame);
        }
    }

    void setStyle(int newStyle) {
        if (newStyle == style) return;
        style = newStyle;
        requestBody();
    }

    void setArt(Bitmap bitmap, int accentColor) {
        art = bitmap;
        boolean accentChanged = accentColor != accent;
        accent = accentColor;
        rebuildArtShader();
        if (accentChanged) requestBody();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startLoopIfNeeded();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        running = false;
        lastFrame = 0;
        if (bodyAnim != null) bodyAnim.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        float cx = w / 2f, cy = h / 2f;
        int clear = 0x00FFFFFF, light = 0x38FFFFFF;
        sheen = new SweepGradient(cx, cy,
                new int[]{clear, light, clear, clear, light, clear, clear},
                new float[]{0f, 0.10f, 0.22f, 0.50f, 0.60f, 0.72f, 1f});
        rebuildArtShader();
    }

    // ----------------------------------------------------- corpo colorido

    private void requestBody() {
        if (style == STYLE_CLASSIC) {
            setBody(null, -1);
            return;
        }
        final long key = ((long) style << 32) | (accent & 0xFFFFFFFFL);
        if (key == bodyKey) return;
        final int st = style, acc = accent;
        final int token = ++bodyToken;
        new Thread(() -> {
            final Bitmap b = renderBody(st, acc);
            post(() -> {
                if (token == bodyToken) setBody(b, key);
            });
        }).start();
    }

    private void setBody(Bitmap b, long key) {
        bodyToken++;
        bodyKey = key;
        if (bodyAnim != null) bodyAnim.cancel();
        bodyPrev = bodyCur;
        bodyCur = b;
        if (!isLaidOut() || (bodyPrev == null && b == null)) {
            bodyPrev = null;
            bodyFade = 1f;
            invalidate();
            return;
        }
        bodyFade = 0f;
        bodyAnim = ValueAnimator.ofFloat(0f, 1f);
        bodyAnim.setDuration(450);
        bodyAnim.addUpdateListener(a -> {
            bodyFade = (Float) a.getAnimatedValue();
            if (bodyFade >= 1f) bodyPrev = null;
            invalidate();
        });
        bodyAnim.start();
    }

    /** Camada de cor do disco (sem sulcos): mármore, respingos ou translúcido. */
    private static Bitmap renderBody(int style, int accent) {
        int size = 480;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float mid = size / 2f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int light = Ui.blend(accent, Color.WHITE, style == STYLE_SPLATTER ? 0.55f : 0.2f);
        int dark = Ui.blend(accent, Color.BLACK, style == STYLE_CLEAR ? 0.1f : 0.3f);
        p.setShader(new RadialGradient(mid * 0.9f, mid * 0.85f, mid * 1.25f, light, dark, Shader.TileMode.CLAMP));
        c.drawCircle(mid, mid, mid, p);
        p.setShader(null);
        Path clip = new Path();
        clip.addCircle(mid, mid, mid, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        Random rnd = new Random(7);
        if (style == STYLE_MARBLE) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setMaskFilter(new BlurMaskFilter(size * 0.012f, BlurMaskFilter.Blur.NORMAL));
            int vein = Ui.blend(accent, Color.BLACK, 0.7f);
            for (int i = 0; i < 30; i++) {
                p.setColor(Ui.withAlpha(vein, 50 + rnd.nextInt(80)));
                p.setStrokeWidth(size * (0.004f + rnd.nextFloat() * 0.03f));
                Path path = new Path();
                float x = rnd.nextFloat() * size, y = rnd.nextFloat() * size;
                path.moveTo(x, y);
                for (int k = 0; k < 4; k++) {
                    float cx = x + (rnd.nextFloat() - 0.5f) * size * 0.5f;
                    float cy = y + (rnd.nextFloat() - 0.5f) * size * 0.5f;
                    x += (rnd.nextFloat() - 0.5f) * size * 0.4f;
                    y += (rnd.nextFloat() - 0.5f) * size * 0.4f;
                    path.quadTo(cx, cy, x, y);
                }
                c.drawPath(path, p);
            }
            p.setMaskFilter(null);
        } else if (style == STYLE_SPLATTER) {
            int ink = Ui.withAlpha(Ui.blend(accent, Color.BLACK, 0.85f), 235);
            for (int i = 0; i < 70; i++) {
                float ang = rnd.nextFloat() * 6.2832f;
                float dist = mid * (0.15f + rnd.nextFloat() * 0.9f);
                float cosA = (float) Math.cos(ang), sinA = (float) Math.sin(ang);
                float x = mid + cosA * dist, y = mid + sinA * dist;
                float rad = size * (0.004f + rnd.nextFloat() * rnd.nextFloat() * 0.035f);
                p.setColor(ink);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(x, y, rad, p);
                if (rnd.nextInt(3) == 0) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    p.setStrokeWidth(rad * 0.7f);
                    c.drawLine(x, y, x + cosA * rad * 5f, y + sinA * rad * 5f, p);
                }
            }
        }
        c.restore();
        return bmp;
    }

    // --------------------------------------------------------------- desenho

    private float radius() { return Math.min(getWidth(), getHeight()) / 2f - 1f; }

    private void rebuildArtShader() {
        if (art == null || getWidth() <= 0) {
            artShader = null;
            return;
        }
        float lr = radius() * 0.47f;
        artShader = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        matrix.setScale(2f * lr / art.getWidth(), 2f * lr / art.getHeight());
        matrix.postTranslate(getWidth() / 2f - lr, getHeight() / 2f - lr);
        artShader.setLocalMatrix(matrix);
    }

    private void drawBody(Canvas c, Bitmap b, int alpha) {
        paint.setAlpha(alpha);
        c.drawBitmap(b, null, dst, paint);
        paint.setAlpha(255);
    }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = radius(), lr = r * 0.47f;
        dst.set(cx - r, cy - r, cx + r, cy + r);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(10, 10, 12));
        c.drawCircle(cx, cy, r, paint);
        if (bodyPrev != null) drawBody(c, bodyPrev, 255);
        if (bodyCur != null) drawBody(c, bodyCur, (int) (255 * bodyFade));
        boolean colored = bodyCur != null || bodyPrev != null;
        // sulcos
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density * 0.6f));
        paint.setColor(colored ? Color.argb(34, 0, 0, 0) : Color.argb(60, 255, 255, 255));
        float step = Math.max(density * 2.6f, 2f);
        for (float rr = r * 0.56f; rr < r * 0.975f; rr += step) c.drawCircle(cx, cy, rr, paint);
        // brilho giratório
        if (sheen != null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(sheen);
            c.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
        }
        // borda
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(Color.argb(60, 255, 255, 255));
        c.drawCircle(cx, cy, r, paint);
        // selo central
        paint.setStyle(Paint.Style.FILL);
        if (artShader != null) {
            paint.setShader(artShader);
            c.drawCircle(cx, cy, lr, paint);
            paint.setShader(null);
        } else {
            paint.setColor(accent);
            c.drawCircle(cx, cy, lr, paint);
            paint.setColor(Color.argb(200, 0, 0, 0));
            c.drawCircle(cx + lr * 0.55f, cy, lr * 0.13f, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density * 1.2f));
        paint.setColor(Color.argb(colored ? 70 : 130, 0, 0, 0));
        c.drawCircle(cx, cy, lr, paint);
        paint.setColor(Color.argb(46, 255, 255, 255));
        c.drawCircle(cx, cy, lr + Math.max(2f, density * 2.5f), paint);
        // marca no disco: deixa o giro visível
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(150, 255, 255, 255));
        c.drawCircle(cx + r * 0.84f, cy, Math.max(1.2f, r * 0.03f), paint);
        // furo central
        paint.setColor(Color.rgb(10, 10, 12));
        c.drawCircle(cx, cy, r * 0.06f, paint);
    }
}
