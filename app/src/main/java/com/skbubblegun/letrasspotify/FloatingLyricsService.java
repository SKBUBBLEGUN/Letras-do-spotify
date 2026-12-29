package com.skbubblegun.letrasspotify;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextSwitcher;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Janela flutuante no estilo da notificação de mídia: a capa preenche o fundo,
 * com título • artista, letra (linha anterior, atual e próxima), progresso e controles.
 */
public class FloatingLyricsService extends Service {
    private static final String ACTION_STOP = "com.skbubblegun.letrasspotify.STOP_OVERLAY";
    private static final String CHANNEL = "floating_lyrics";
    private static final int NOTIFICATION_ID = 7413;
    private static final int SHADOW = 0xB0000000;

    private PlayerEngine engine;
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private OverlayRoot root;
    private LinearLayout panel;
    private FrameLayout bubble;
    private VinylView vinylPanel, vinylBubble;
    private TextView titleLine, prevLine, nextLine, elapsed, duration;
    private TextSwitcher lyricSwitcher;
    private SeekBarView progress;
    private MediaIconView playPause;
    private CoverBackgroundDrawable coverBg;
    private GradientDrawable bubbleBg;
    private ValueAnimator tintAnim, posAnim;
    private int tint = Ui.GREEN;
    private int sw, sh, panelHeight, basePanelWidth, basePanelHeight;
    private float panelScale = 1f;
    private boolean attached, collapsed, closing, transitioning, frameScheduled, listenerAdded;
    private String shownLine, shownPrev = "", shownNext = "", shownTitleKey = "";
    private long lastElapsedSec = -1, lastDuration = -1;
    private int lastIdx = -3, lastStatus = -1;
    private Object lastLyrics;

    private int dp(float v) { return Ui.dp(this, v); }
    private SharedPreferences prefs() { return getSharedPreferences(PlayerEngine.PREF, MODE_PRIVATE); }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        startForegroundNotification();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        engine = PlayerEngine.get(this);
        createOverlay();
        engine.addListener(listener);
        listenerAdded = true;
        engine.refreshNow();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) closeAnimated();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        prefs().edit().putBoolean("overlay_enabled", false).apply();
        if (listenerAdded && engine != null) engine.removeListener(listener);
        if (tintAnim != null) tintAnim.cancel();
        if (posAnim != null) posAnim.cancel();
        if (attached && wm != null) {
            try {
                wm.removeView(root);
            } catch (Exception ignored) {
                // já removida
            }
            attached = false;
        }
        stopForeground(true);
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!attached) return;
        measureScreen();
        // mede de novo o tamanho natural do painel (a largura depende da tela)
        basePanelWidth = 0;
        basePanelHeight = 0;
        ViewGroup.LayoutParams pl = panel.getLayoutParams();
        pl.width = panelWidth();
        pl.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        panel.setLayoutParams(pl);
        lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        wm.updateViewLayout(root, lp);
        moveTo(lp.x, lp.y);
        savePosition();
    }

    // ------------------------------------------------------------ notificação

    private void startForegroundNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Janela flutuante", NotificationManager.IMPORTANCE_LOW));
        }
        int immutable = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        Intent stop = new Intent(this, FloatingLyricsService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Letras do Spotify")
                .setContentText("Janela flutuante ativa")
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Fechar", stopPi);
        startForeground(NOTIFICATION_ID, b.build());
    }

    // ----------------------------------------------------------------- janela

    @SuppressWarnings("deprecation")
    private void measureScreen() {
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        sw = m.widthPixels;
        sh = m.heightPixels;
    }

    private int panelWidth() { return Math.min(dp(336), sw - dp(16)); }

    private int bubbleSize() { return dp(58); }

    /** Tamanho atual da janela na tela (já com a escala da pinça). */
    private int curW() {
        if (collapsed) return bubbleSize();
        return basePanelWidth > 0 ? Math.round(basePanelWidth * panelScale) : panelWidth();
    }

    private int curH() {
        if (collapsed) return bubbleSize();
        return basePanelHeight > 0 ? Math.round(basePanelHeight * panelScale) : dp(300);
    }

    private float maxPanelScale() {
        if (basePanelWidth <= 0 || basePanelHeight <= 0) return 1.65f;
        float m = Math.min((sw - dp(16)) / (float) basePanelWidth, (sh - dp(24)) / (float) basePanelHeight);
        return Math.max(0.5f, Math.min(2.5f, m));
    }

    /** Define o tamanho da janela conforme o modo (bolha ou painel) e a escala; não redesenha. */
    private void syncWindowSize() {
        if (collapsed || basePanelWidth <= 0 || basePanelHeight <= 0) {
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        } else {
            lp.width = Math.round(basePanelWidth * panelScale);
            lp.height = Math.round(basePanelHeight * panelScale);
        }
    }

    /** O painel é escalado a partir do canto superior esquerdo; o tamanho natural fica fixo. */
    private void applyScaleToPanel() {
        panel.setPivotX(0f);
        panel.setPivotY(0f);
        if (!transitioning) {
            panel.setScaleX(panelScale);
            panel.setScaleY(panelScale);
        }
    }

    /** Chamado quando o tamanho natural do painel foi medido: trava o tamanho e aplica a escala salva. */
    private void onBaseMeasured() {
        if (!attached || basePanelWidth <= 0 || basePanelHeight <= 0) return;
        ViewGroup.LayoutParams pl = panel.getLayoutParams();
        pl.width = basePanelWidth;
        pl.height = basePanelHeight;
        panel.setLayoutParams(pl);
        panelScale = Math.max(0.45f, Math.min(maxPanelScale(), panelScale));
        applyScaleToPanel();
        syncWindowSize();
        lp.x = Math.max(0, Math.min(lp.x, sw - curW()));
        lp.y = Math.max(0, Math.min(lp.y, sh - curH()));
        wm.updateViewLayout(root, lp);
    }

    /** Zoom ancorado no ponto médio dos dedos: o ponto sob os dedos fica no mesmo lugar. */
    private void applyPanelScale(float target, float startScale, int startX, int startY,
                                 float startFocusX, float startFocusY) {
        if (!attached || collapsed || basePanelWidth <= 0 || basePanelHeight <= 0) return;
        panelScale = Math.max(0.45f, Math.min(maxPanelScale(), target));
        float ratio = panelScale / Math.max(0.01f, startScale);
        applyScaleToPanel();
        syncWindowSize();
        lp.x = Math.round(startFocusX - (startFocusX - startX) * ratio);
        lp.y = Math.round(startFocusY - (startFocusY - startY) * ratio);
        lp.x = Math.max(0, Math.min(lp.x, sw - curW()));
        lp.y = Math.max(0, Math.min(lp.y, sh - curH()));
        wm.updateViewLayout(root, lp);
    }

    /** Fim da pinça: gruda em 100% se estiver perto, salva e encaixa na tela. */
    private void finishPinch() {
        if (Math.abs(panelScale - 1f) < 0.04f && panelScale != 1f) {
            applyPanelScale(1f, panelScale, lp.x, lp.y, lp.x + curW() / 2f, lp.y + curH() / 2f);
        }
        prefs().edit().putFloat("overlay_scale", panelScale).apply();
        settle();
    }

    private void createOverlay() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        measureScreen();
        collapsed = prefs().getBoolean("overlay_collapsed", false);
        root = new OverlayRoot(this);
        buildPanel();
        buildBubble();
        panelScale = Math.max(0.45f, Math.min(2.5f, prefs().getFloat("overlay_scale", 1f)));
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.addView(panel, new FrameLayout.LayoutParams(panelWidth(), FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(bubble, new FrameLayout.LayoutParams(bubbleSize(), bubbleSize()));
        panel.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        bubble.setVisibility(collapsed ? View.VISIBLE : View.GONE);

        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        SharedPreferences p = prefs();
        lp.x = p.getInt("overlay_x", (sw - curW()) / 2);
        lp.y = p.getInt("overlay_y", dp(90));
        lp.x = Math.max(0, Math.min(lp.x, sw - curW()));
        lp.y = Math.max(0, Math.min(lp.y, sh - curH()));
        wm.addView(root, lp);
        attached = true;
        root.setAlpha(0f);
        root.setScaleX(0.86f);
        root.setScaleY(0.86f);
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(340)
                .setInterpolator(new OvershootInterpolator(1.4f)).start();
        tint = engine.accent();
        applyTint();
        vinylPanel.setArt(engine.art(), engine.accent());
        vinylBubble.setArt(engine.art(), engine.accent());
        coverBg.setArt(engine.art(), false);
        render(false);
    }

    private TextView label(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Ui.bold() : Ui.medium());
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setShadowLayer(dp(3), 0, dp(1), SHADOW);
        return t;
    }

    private Animation slide(float fromY, float toY, float fromA, float toA, long dur, boolean decel) {
        AnimationSet set = new AnimationSet(true);
        set.addAnimation(new TranslateAnimation(0, 0, fromY, toY));
        set.addAnimation(new AlphaAnimation(fromA, toA));
        set.setDuration(dur);
        set.setInterpolator(decel ? new DecelerateInterpolator(1.4f) : new AccelerateInterpolator());
        return set;
    }

    private MediaIconView circleButton(int type, int sizeDp, int fill, String description, View.OnClickListener action) {
        MediaIconView b = new MediaIconView(this, type);
        b.setColors(Color.WHITE, fill);
        b.setContentDescription(description);
        b.setOnClickListener(action);
        return b;
    }

    private void buildPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(14));
        coverBg = new CoverBackgroundDrawable(dp(30), Math.max(1, dp(1)));
        panel.setBackground(coverBg);
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, oldR, ob) -> {
            if (v.getVisibility() != View.VISIBLE || b - t <= 0) return;
            panelHeight = b - t;
            if (basePanelHeight == 0) {
                basePanelWidth = r - l;
                basePanelHeight = b - t;
                if (root != null) root.post(this::onBaseMeasured);
            }
        });
        int style = prefs().getInt("vinyl_style", VinylView.STYLE_MARBLE);

        // linha superior: vinil girando + nome do app + minimizar/fechar
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        vinylPanel = new VinylView(this);
        vinylPanel.setStyle(style);
        header.addView(vinylPanel, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView brand = label(11, Color.argb(225, 255, 255, 255), false);
        brand.setText("Letras do Spotify");
        brand.setLetterSpacing(0.04f);
        brand.setPadding(dp(10), 0, 0, 0);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView identify = new TextView(this);
        identify.setText("♫");
        identify.setTextSize(18);
        identify.setTextColor(0xFFFFFFFF);
        identify.setGravity(android.view.Gravity.CENTER);
        identify.setContentDescription("Identificar música");
        identify.setOnClickListener(v -> startActivity(new android.content.Intent(this, IdentifyActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("ouvir", true)));
        header.addView(identify, new LinearLayout.LayoutParams(dp(36), dp(32)));
        header.addView(circleButton(MediaIconView.MINIMIZE, 32, Color.argb(46, 255, 255, 255), "Minimizar",
                v -> setCollapsed(true)), new LinearLayout.LayoutParams(dp(32), dp(32)));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        closeLp.leftMargin = dp(6);
        header.addView(circleButton(MediaIconView.CLOSE, 32, Color.argb(46, 255, 255, 255), "Fechar",
                v -> closeAnimated()), closeLp);
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // título • artista (centralizado, como na notificação)
        titleLine = label(15, Color.WHITE, false);
        titleLine.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = dp(8);
        panel.addView(titleLine, titleLp);

        // letra: linha anterior, atual (grande) e próxima
        prevLine = label(12, Color.argb(130, 255, 255, 255), false);
        prevLine.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(-1, -2);
        prevLp.topMargin = dp(10);
        panel.addView(prevLine, prevLp);
        lyricSwitcher = new TextSwitcher(this);
        lyricSwitcher.setFactory(() -> {
            TextView t = new TextView(this);
            t.setTextSize(19);
            t.setTextColor(Color.WHITE);
            t.setTypeface(Ui.bold());
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setShadowLayer(dp(4), 0, dp(1), 0xC0000000);
            t.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
            return t;
        });
        lyricSwitcher.setInAnimation(slide(dp(16), 0, 0f, 1f, 320, true));
        lyricSwitcher.setOutAnimation(slide(0, -dp(16), 1f, 0f, 220, false));
        panel.addView(lyricSwitcher, new LinearLayout.LayoutParams(-1, dp(64)));
        nextLine = label(13, Color.argb(150, 255, 255, 255), false);
        nextLine.setGravity(Gravity.CENTER);
        panel.addView(nextLine, new LinearLayout.LayoutParams(-1, -2));

        // progresso com marcador + tempos
        progress = new SeekBarView(this);
        progress.setInteractive(false);
        progress.setFillColor(Color.WHITE);
        progress.setAlwaysThumb(true, tint);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(14));
        pp.topMargin = dp(10);
        panel.addView(progress, pp);
        LinearLayout times = new LinearLayout(this);
        elapsed = label(11, Color.argb(190, 255, 255, 255), false);
        duration = label(11, Color.argb(190, 255, 255, 255), false);
        duration.setGravity(Gravity.END);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1f));
        times.addView(duration, new LinearLayout.LayoutParams(0, -2, 1f));
        panel.addView(times, new LinearLayout.LayoutParams(-1, -2));

        // controles em círculos translúcidos
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        MediaIconView prev = circleButton(MediaIconView.PREV, 46, Color.argb(56, 255, 255, 255), "Anterior", v -> engine.skip(false));
        playPause = circleButton(MediaIconView.PLAY_PAUSE, 58, Color.argb(72, 255, 255, 255), "Tocar ou pausar", v -> engine.togglePlay());
        MediaIconView next = circleButton(MediaIconView.NEXT, 46, Color.argb(56, 255, 255, 255), "Próxima", v -> engine.skip(true));
        controls.addView(prev, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(58), dp(58));
        playLp.leftMargin = dp(14);
        playLp.rightMargin = dp(14);
        controls.addView(playPause, playLp);
        controls.addView(next, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(-1, -2);
        controlsLp.topMargin = dp(6);
        panel.addView(controls, controlsLp);
    }

    private void buildBubble() {
        bubble = new FrameLayout(this);
        bubbleBg = new GradientDrawable();
        bubbleBg.setShape(GradientDrawable.OVAL);
        bubbleBg.setColor(Color.argb(240, 14, 14, 18));
        bubbleBg.setStroke(dp(2), tint);
        bubble.setBackground(bubbleBg);
        vinylBubble = new VinylView(this);
        vinylBubble.setStyle(prefs().getInt("vinyl_style", VinylView.STYLE_MARBLE));
        bubble.addView(vinylBubble, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
    }

    // ------------------------------------------------------------- arrastar

    private final class OverlayRoot extends FrameLayout {
        private float downX, downY, pinchStartDistance, pinchStartScale, pinchStartFocusX, pinchStartFocusY;
        private int pinchStartX, pinchStartY;
        private int startX, startY;
        private boolean dragging, pinching, pinchGesture;
        private final int slop;

        OverlayRoot(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        private float pointerDistance(MotionEvent e) {
            float dx = e.getX(0) - e.getX(1);
            float dy = e.getY(0) - e.getY(1);
            return (float) Math.sqrt(dx * dx + dy * dy);
        }

        private void beginPinch(MotionEvent e) {
            if (dragging) {
                // o primeiro dedo já estava arrastando: desfaz o "levantar" da janela
                root.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            pinching = true;
            pinchGesture = true;
            dragging = false;
            pinchStartDistance = pointerDistance(e);
            pinchStartScale = panelScale;
            pinchStartX = lp.x;
            pinchStartY = lp.y;
            int[] location = new int[2];
            getLocationOnScreen(location);
            pinchStartFocusX = location[0] + (e.getX(0) + e.getX(1)) / 2f;
            pinchStartFocusY = location[1] + (e.getY(0) + e.getY(1)) / 2f;
        }

        private boolean beyondSlop(MotionEvent e) {
            return Math.abs(e.getRawX() - downX) > slop || Math.abs(e.getRawY() - downY) > slop;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    dragging = false;
                    pinching = false;
                    pinchGesture = false;
                    if (posAnim != null) posAnim.cancel();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (!collapsed && !transitioning && e.getPointerCount() >= 2) {
                        beginPinch(e);
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (pinching) return true;
                    if (!dragging && beyondSlop(e)) {
                        dragging = true;
                        beginDrag();
                        return true;
                    }
                    break;
                default:
                    break;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_POINTER_DOWN:
                    // Se o primeiro dedo caiu numa área sem botão, o início da pinça chega aqui.
                    if (!collapsed && !transitioning && !pinching && e.getPointerCount() >= 2) beginPinch(e);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (pinchGesture) {
                        if (pinching && e.getPointerCount() >= 2 && pinchStartDistance > dp(24)) {
                            float distance = pointerDistance(e);
                            applyPanelScale(pinchStartScale * distance / pinchStartDistance,
                                    pinchStartScale, pinchStartX, pinchStartY,
                                    pinchStartFocusX, pinchStartFocusY);
                        }
                        return true;
                    }
                    if (!dragging && beyondSlop(e)) {
                        dragging = true;
                        beginDrag();
                    }
                    if (dragging) moveTo(startX + (int) (e.getRawX() - downX), startY + (int) (e.getRawY() - downY));
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    pinching = false;
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (pinchGesture) {
                        pinchGesture = false;
                        pinching = false;
                        dragging = false;
                        finishPinch();
                        return true;
                    }
                    if (dragging) {
                        dragging = false;
                        endDrag();
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP && collapsed) {
                        setCollapsed(false);
                    }
                    return true;
                default:
                    return true;
            }
        }
    }

    private void beginDrag() {
        root.animate().scaleX(1.04f).scaleY(1.04f).setDuration(120).start();
    }

    private void endDrag() {
        root.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(2f)).start();
        settle();
    }

    private void moveTo(int x, int y) {
        if (!attached) return;
        lp.x = Math.max(0, Math.min(x, sw - curW()));
        lp.y = Math.max(0, Math.min(y, sh - curH()));
        wm.updateViewLayout(root, lp);
    }

    /** Bolha encaixa na borda mais próxima; o painel apenas fica dentro da tela. */
    private void settle() {
        int w = curW(), h = curH(), margin = dp(8);
        int ty = Math.max(margin, Math.min(lp.y, sh - h - margin));
        int tx;
        if (collapsed) tx = (lp.x + w / 2 < sw / 2) ? margin : sw - w - margin;
        else tx = Math.max(margin, Math.min(lp.x, sw - w - margin));
        animateWindowTo(tx, ty);
    }

    private void animateWindowTo(final int tx, final int ty) {
        if (posAnim != null) posAnim.cancel();
        final int sx = lp.x, sy = lp.y;
        if (sx == tx && sy == ty) {
            savePosition();
            return;
        }
        posAnim = ValueAnimator.ofFloat(0f, 1f);
        posAnim.setDuration(340);
        posAnim.setInterpolator(new OvershootInterpolator(0.9f));
        posAnim.addUpdateListener(a -> {
            if (!attached) return;
            float f = (Float) a.getAnimatedValue();
            lp.x = sx + (int) ((tx - sx) * f);
            lp.y = sy + (int) ((ty - sy) * f);
            wm.updateViewLayout(root, lp);
        });
        posAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) { savePosition(); }
        });
        posAnim.start();
    }

    private void savePosition() {
        if (lp != null) prefs().edit().putInt("overlay_x", lp.x).putInt("overlay_y", lp.y).apply();
    }

    // ------------------------------------------------ minimizar / expandir / fechar

    private void setCollapsed(final boolean value) {
        if (value == collapsed || closing || transitioning || !attached) return;
        transitioning = true;
        collapsed = value;
        prefs().edit().putBoolean("overlay_collapsed", value).apply();
        final float ps = panelScale;
        final int vx = Math.round((dp(16) + dp(17)) * ps), vy = Math.round((dp(12) + dp(17)) * ps), bubbleC = bubbleSize() / 2;
        panel.setPivotX(0f);
        panel.setPivotY(0f);
        if (value) {
            panel.animate().alpha(0f).scaleX(0.55f * ps).scaleY(0.55f * ps).setDuration(150)
                    .setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
                panel.setVisibility(View.GONE);
                panel.setAlpha(1f);
                panel.setScaleX(ps);
                panel.setScaleY(ps);
                lp.x += vx - bubbleC;
                lp.y += vy - bubbleC;
                syncWindowSize();
                bubble.setAlpha(0f);
                bubble.setScaleX(0.5f);
                bubble.setScaleY(0.5f);
                bubble.setVisibility(View.VISIBLE);
                if (attached) wm.updateViewLayout(root, lp);
                bubble.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280)
                        .setInterpolator(new OvershootInterpolator(2f)).start();
                transitioning = false;
                applySpin();
                settle();
            }).start();
        } else {
            bubble.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(120).withEndAction(() -> {
                bubble.setVisibility(View.GONE);
                bubble.setAlpha(1f);
                bubble.setScaleX(1f);
                bubble.setScaleY(1f);
                lp.x -= vx - bubbleC;
                lp.y -= vy - bubbleC;
                panel.setAlpha(0f);
                panel.setScaleX(0.55f * ps);
                panel.setScaleY(0.55f * ps);
                panel.setVisibility(View.VISIBLE);
                syncWindowSize();
                if (attached) wm.updateViewLayout(root, lp);
                panel.animate().alpha(1f).scaleX(ps).scaleY(ps).setDuration(300)
                        .setInterpolator(new OvershootInterpolator(1.6f)).start();
                transitioning = false;
                applySpin();
                render(false);
                settle();
            }).start();
        }
    }

    private void closeAnimated() {
        if (closing || root == null) {
            if (root == null) stopSelf();
            return;
        }
        closing = true;
        root.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(170).withEndAction(this::stopSelf).start();
    }

    // ------------------------------------------------------------ renderização

    private final PlayerEngine.Listener listener = new PlayerEngine.Listener() {
        @Override void onPlaybackChanged() { render(true); }
        @Override void onTrackChanged() {
            lastIdx = -3;
            render(true);
            applyArt();
        }
        @Override void onArtChanged() { applyArt(); }
        @Override void onLyricsChanged() { renderLyric(true); }
        @Override void onAuthLost() { render(false); }
        @Override void onMessage(String message) {
            if (!MainActivity.appVisible) Toast.makeText(FloatingLyricsService.this, message, Toast.LENGTH_SHORT).show();
        }
    };

    private void applyArt() {
        if (!attached) return;
        vinylPanel.setArt(engine.art(), engine.accent());
        vinylBubble.setArt(engine.art(), engine.accent());
        coverBg.setArt(engine.art(), true);
        animateTint(engine.accent());
    }

    private void animateTint(int target) {
        if (tintAnim != null) tintAnim.cancel();
        if (target == tint) return;
        tintAnim = ValueAnimator.ofObject(new ArgbEvaluator(), tint, target);
        tintAnim.setDuration(600);
        tintAnim.addUpdateListener(a -> {
            tint = (Integer) a.getAnimatedValue();
            applyTint();
        });
        tintAnim.start();
    }

    private void applyTint() {
        coverBg.setAccentTint(tint);
        bubbleBg.setStroke(dp(2), Ui.withAlpha(tint, 220));
        progress.setAlwaysThumb(true, tint);
    }

    private void applySpin() {
        boolean pl = engine != null && engine.playing();
        vinylPanel.setSpinning(pl && !collapsed);
        vinylBubble.setSpinning(pl && collapsed);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void render(boolean animate) {
        if (!attached) return;
        renderTitle(animate && !collapsed);
        playPause.setPlaying(engine.playing(), animate && !collapsed);
        applySpin();
        renderTimes(engine.position());
        renderLyric(animate);
        if (!collapsed && engine.playing()) kickFrame();
    }

    /** "Título • Artista", com o título em negrito. */
    private void renderTitle(boolean animate) {
        boolean has = engine.hasTrack();
        String t = has ? engine.title() : "Letras do Spotify";
        String a = has ? engine.artist() : (engine.isLoggedIn() ? "" : "faça login no app");
        String key = t + "\u0000" + a;
        if (key.equals(shownTitleKey)) return;
        shownTitleKey = key;
        final SpannableStringBuilder sb = new SpannableStringBuilder(t);
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!a.isEmpty()) sb.append("  •  ").append(a);
        if (!animate) {
            titleLine.setText(sb);
            return;
        }
        titleLine.animate().cancel();
        titleLine.animate().alpha(0f).setDuration(110).withEndAction(() -> {
            titleLine.setText(sb);
            titleLine.animate().alpha(1f).setDuration(240).start();
        }).start();
    }

    private void renderTimes(long pos) {
        long dur = engine.duration();
        progress.setProgress(dur > 0 ? (float) pos / dur : 0f);
        long sec = pos / 1000;
        if (sec != lastElapsedSec) {
            lastElapsedSec = sec;
            elapsed.setText(fmt(pos));
        }
        if (dur != lastDuration) {
            lastDuration = dur;
            duration.setText(fmt(dur));
        }
    }

    private static String clean(String s) { return s == null || s.trim().isEmpty() ? "♪" : s; }

    private void renderLyric(boolean animate) {
        if (!attached) return;
        PlayerEngine.Lyrics ly = engine.lyrics();
        String cur, prev = "", next = "";
        if (!engine.isLoggedIn()) {
            cur = "Conecte-se ao Spotify no aplicativo";
        } else if (!engine.hasTrack()) {
            cur = "Aguardando música…";
        } else {
            switch (engine.lyricsStatus()) {
                case PlayerEngine.LYRICS_LOADING:
                    cur = "Buscando letra…";
                    break;
                case PlayerEngine.LYRICS_READY:
                    if (ly != null && ly.synced) {
                        int idx = PlayerEngine.lineAt(ly, engine.position());
                        cur = idx >= 0 ? clean(ly.lines[idx]) : "♪";
                        prev = idx > 0 ? clean(ly.lines[idx - 1]) : "";
                        next = idx + 1 < ly.size() ? clean(ly.lines[idx + 1]) : "";
                    } else if (ly != null && ly.size() == 1) {
                        cur = clean(ly.lines[0]);
                    } else {
                        cur = "♪";
                        next = "Letra sem sincronização";
                    }
                    break;
                case PlayerEngine.LYRICS_MISSING:
                    cur = "Letra não encontrada";
                    break;
                default:
                    cur = "Não foi possível buscar a letra";
                    break;
            }
        }
        lastIdx = PlayerEngine.lineAt(ly, engine.position());
        lastStatus = engine.lyricsStatus();
        lastLyrics = ly;
        if (!cur.equals(shownLine)) {
            if (shownLine == null || !animate || collapsed) lyricSwitcher.setCurrentText(cur);
            else lyricSwitcher.setText(cur);
            shownLine = cur;
        }
        boolean fade = animate && !collapsed;
        if (!prev.equals(shownPrev)) {
            shownPrev = prev;
            Ui.swapText(prevLine, prev, fade, dp(4));
        }
        if (!next.equals(shownNext)) {
            shownNext = next;
            Ui.swapText(nextLine, next, fade, dp(4));
        }
    }

    private void kickFrame() {
        if (!frameScheduled && attached && !collapsed) {
            frameScheduled = true;
            root.postOnAnimation(frame);
        }
    }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            frameScheduled = false;
            if (!attached || collapsed || closing) return;
            long pos = engine.position();
            renderTimes(pos);
            PlayerEngine.Lyrics ly = engine.lyrics();
            int idx = PlayerEngine.lineAt(ly, pos);
            if (idx != lastIdx || engine.lyricsStatus() != lastStatus || ly != lastLyrics) renderLyric(true);
            if (engine.playing()) {
                frameScheduled = true;
                root.postOnAnimation(this);
            }
        }
    };
}
