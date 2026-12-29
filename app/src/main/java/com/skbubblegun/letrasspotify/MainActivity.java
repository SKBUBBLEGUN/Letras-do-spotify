package com.skbubblegun.letrasspotify;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String REDIRECT = "letrasspotify://callback";
    private static final String SCOPES = "user-read-playback-state user-read-currently-playing user-modify-playback-state";
    private static final int OVERLAY_REQUEST = 7412;
    private static final int SOFT_WHITE = Color.argb(190, 255, 255, 255);
    private static final int THEME_ALBUM = 3;
    /** Cores de fundo dos temas: creme, laranja, cinza, (álbum = dinâmico), preto. */
    private static final int[] THEME_BG = {0xFFEDE7E0, 0xFFF29E0C, 0xFF3C3C3F, 0, 0xFF0D0D0F};

    /** A janela flutuante consulta isto para não duplicar avisos quando o app está aberto. */
    static volatile boolean appVisible;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private SharedPreferences prefs;
    private PlayerEngine engine;

    private FrameLayout rootFrame;
    private BackdropView backdrop;
    private LinearLayout content;
    private int topInset, bottomInset;

    // tela de login
    private EditText clientInput;
    private TextView status;

    // tela do player
    private boolean inPlayer, resumed, seeking, frameScheduled;
    private TurntableView turntable;
    private PillButton playBtn, prevBtn, nextBtn;
    private LinearLayout topBar;
    private MediaIconView themeBtn, menuBtn;
    private TextView trackTitle, artistView, messageView, floatingRow;
    private ScrollView lyricScroll;
    private LinearLayout lyricColumn;
    private SeekBarView seekBar;
    private FrameLayout sheetLayer;
    private final List<TextView> lyricViews = new ArrayList<>();
    private int themeIndex, vinylStyle, textColor = Color.WHITE;
    private boolean vinylShuffle;
    private int activeLine = -2;
    private long userScrollAt;
    private ObjectAnimator scrollAnim, pulseAnim;
    private String boundTrack;
    private Object boundLyrics;
    private int boundStatus = -1;

    private int dp(float v) { return Ui.dp(this, v); }

    private TextView text(String value, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(sp);
        t.setTypeface(bold ? Ui.bold() : Typeface.DEFAULT);
        return t;
    }

    // ------------------------------------------------------------ ciclo de vida

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PlayerEngine.PREF, MODE_PRIVATE);
        engine = PlayerEngine.get(this);
        setupWindow();
        buildFrame();
        Uri data = getIntent() == null ? null : getIntent().getData();
        if (data != null && !engine.isLoggedIn()) handleCallback(data);
        else if (engine.isLoggedIn()) showPlayer();
        else showHome();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getData() != null) handleCallback(intent.getData());
    }

    @Override protected void onStart() {
        super.onStart();
        appVisible = true;
        engine.addListener(listener);
        engine.refreshNow();
        if (inPlayer) bindAll();
    }

    @Override protected void onStop() {
        appVisible = false;
        engine.removeListener(listener);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refreshFloatingRow();
        kick();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onDestroy() {
        stopPulse();
        cancelScroll();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (sheetLayer != null) hideSheet(true);
        else super.onBackPressed();
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Ui.BASE));
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        } else {
            w.setStatusBarColor(Ui.BASE);
            w.setNavigationBarColor(Ui.BASE);
        }
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
    }

    /** Ícones claros ou escuros na barra de status, conforme o tema. */
    @SuppressWarnings("deprecation")
    private void setLightBars(boolean light) {
        View d = getWindow().getDecorView();
        int f = d.getSystemUiVisibility();
        if (light) {
            f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) f &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        d.setSystemUiVisibility(f);
    }

    private void buildFrame() {
        rootFrame = new FrameLayout(this);
        backdrop = new BackdropView(this);
        rootFrame.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(10));
        rootFrame.addView(content, new FrameLayout.LayoutParams(-1, -1));
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            topInset = insets.getSystemWindowInsetTop();
            bottomInset = insets.getSystemWindowInsetBottom();
            content.setPadding(insets.getSystemWindowInsetLeft(), topInset,
                    insets.getSystemWindowInsetRight(), bottomInset + dp(10));
            positionTopBar();
            return insets;
        });
        setContentView(rootFrame);
    }

    private void positionTopBar() {
        if (topBar == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        lp.topMargin = topInset + dp(6);
        lp.rightMargin = dp(12);
        topBar.setLayoutParams(lp);
    }

    // ------------------------------------------------------------------- login

    private void showHome() {
        inPlayer = false;
        stopPulse();
        cancelScroll();
        hideSheet(false);
        if (topBar != null) {
            rootFrame.removeView(topBar);
            topBar = null;
        }
        setLightBars(false);
        content.removeAllViews();
        backdrop.setTint(Ui.GREEN, true);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(20), dp(26), dp(20), dp(12));
        scroll.addView(box, new FrameLayout.LayoutParams(-1, -2));

        VinylView logo = new VinylView(this);
        logo.setArt(null, Ui.GREEN);
        logo.setSpinning(true);
        box.addView(logo, new LinearLayout.LayoutParams(dp(128), dp(128)));

        TextView heading = text("Letras do Spotify", 28, Color.WHITE, true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, dp(22), 0, 0);
        box.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        status = text("Conecte sua conta para ver a letra da música que está tocando.", 15, SOFT_WHITE, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), dp(8), dp(8), dp(22));
        box.addView(status, new LinearLayout.LayoutParams(-1, -2));

        clientInput = new EditText(this);
        clientInput.setHint("Client ID do Spotify");
        clientInput.setText(prefs.getString("client_id", ""));
        clientInput.setSingleLine(true);
        clientInput.setTextSize(15);
        clientInput.setTextColor(Color.WHITE);
        clientInput.setHintTextColor(Color.argb(110, 255, 255, 255));
        clientInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        clientInput.setPadding(dp(18), dp(15), dp(18), dp(15));
        clientInput.setBackground(Ui.rect(Color.argb(34, 255, 255, 255), dp(16), Math.max(1, dp(1)), Color.argb(50, 255, 255, 255)));
        box.addView(clientInput, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(Ui.rect(Color.argb(26, 255, 255, 255), dp(18)));
        card.addView(text("1. Crie um app em developer.spotify.com/dashboard", 13, SOFT_WHITE, false));
        TextView step2 = text("2. Adicione este Redirect URI nas configurações do app:", 13, SOFT_WHITE, false);
        step2.setPadding(0, dp(8), 0, dp(6));
        card.addView(step2);
        TextView uriChip = text(REDIRECT + "   ⧉", 13, Ui.GREEN, true);
        uriChip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        uriChip.setPadding(dp(12), dp(9), dp(12), dp(9));
        uriChip.setBackground(Ui.rect(Color.argb(90, 0, 0, 0), dp(12)));
        uriChip.setClickable(true);
        Ui.press(uriChip);
        uriChip.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Redirect URI", REDIRECT));
            Toast.makeText(this, "Redirect URI copiado", Toast.LENGTH_SHORT).show();
        });
        card.addView(uriChip, new LinearLayout.LayoutParams(-2, -2));
        TextView step3 = text("3. Cole acima o Client ID (nunca use o Client Secret).", 13, SOFT_WHITE, false);
        step3.setPadding(0, dp(8), 0, 0);
        card.addView(step3);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.topMargin = dp(16);
        box.addView(card, cardLp);

        TextView login = text("Conectar ao Spotify", 16, Color.BLACK, true);
        login.setGravity(Gravity.CENTER);
        login.setPadding(dp(16), dp(16), dp(16), dp(16));
        login.setBackground(Ui.rect(Ui.GREEN, dp(30)));
        login.setClickable(true);
        Ui.press(login);
        login.setOnClickListener(v -> beginLogin());
        LinearLayout.LayoutParams loginLp = new LinearLayout.LayoutParams(-1, -2);
        loginLp.topMargin = dp(18);
        box.addView(login, loginLp);

        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        Ui.stagger(dp(16), 0, 60, logo, heading, status, clientInput, card, login);
    }

    private String randomString(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    private void beginLogin() {
        String clientId = clientInput.getText().toString().trim();
        if (clientId.isEmpty()) {
            status.setText("Cole o Client ID primeiro.");
            return;
        }
        try {
            String verifier = randomString(64);
            String challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")),
                    Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            String state = randomString(16);
            prefs.edit().putString("client_id", clientId).putString("verifier", verifier).putString("state", state).apply();
            Uri uri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("client_id", clientId)
                    .appendQueryParameter("scope", SCOPES)
                    .appendQueryParameter("redirect_uri", REDIRECT)
                    .appendQueryParameter("state", state)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .appendQueryParameter("code_challenge", challenge).build();
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception e) {
            status.setText("Não foi possível iniciar o login: " + e.getMessage());
        }
    }

    private void handleCallback(Uri uri) {
        String error = uri.getQueryParameter("error");
        if (error != null) {
            showHome();
            status.setText("Login cancelado: " + error);
            return;
        }
        final String code = uri.getQueryParameter("code");
        String returned = uri.getQueryParameter("state");
        if (code == null || returned == null || !returned.equals(prefs.getString("state", ""))) {
            showHome();
            status.setText("Resposta de login inválida. Tente conectar de novo.");
            return;
        }
        showHome();
        status.setText("Conectando…");
        worker.execute(() -> {
            try {
                String resp = PlayerEngine.request("https://accounts.spotify.com/api/token", "POST",
                        PlayerEngine.form("grant_type", "authorization_code", "code", code, "redirect_uri", REDIRECT,
                                "client_id", prefs.getString("client_id", ""), "code_verifier", prefs.getString("verifier", "")),
                        "application/x-www-form-urlencoded", null);
                engine.saveToken(new JSONObject(resp));
                main.post(() -> {
                    showPlayer();
                    engine.refreshNow();
                });
            } catch (Exception e) {
                final String m = e.getMessage();
                main.post(() -> {
                    showHome();
                    status.setText("Falha no login: " + m);
                });
            }
        });
    }

    // ------------------------------------------------------------------ player

    private void showPlayer() {
        inPlayer = true;
        seeking = false;
        activeLine = -2;
        boundTrack = null;
        boundLyrics = null;
        boundStatus = -1;
        lyricViews.clear();
        content.removeAllViews();
        hideSheet(false);
        if (topBar != null) rootFrame.removeView(topBar);
        themeIndex = prefs.getInt("theme", 2);
        vinylShuffle = prefs.getBoolean("vinyl_shuffle", false);
        vinylStyle = prefs.getInt("vinyl_style", VinylView.STYLE_MARBLE);

        // toca-discos: vinil gigante + braço da agulha
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int th = Math.max((int) (dm.widthPixels * 0.85f), Math.min((int) (dm.widthPixels * 1.3f), dm.heightPixels - dp(380)));
        turntable = new TurntableView(this);
        turntable.vinyl().setStyle(vinylStyle);
        content.addView(turntable, new LinearLayout.LayoutParams(-1, th));

        // título e artista (embaixo à esquerda, como no toca-discos)
        trackTitle = text("Nada tocando", 26, Color.WHITE, true);
        trackTitle.setSingleLine(true);
        trackTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.leftMargin = dp(22);
        titleLp.rightMargin = dp(22);
        content.addView(trackTitle, titleLp);
        artistView = text("", 17, SOFT_WHITE, false);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(-1, -2);
        artistLp.leftMargin = dp(22);
        artistLp.rightMargin = dp(22);
        artistLp.topMargin = dp(2);
        content.addView(artistView, artistLp);

        // letras: ficam no espaço entre o artista e os botões
        FrameLayout lyricFrame = new FrameLayout(this);
        lyricScroll = new ScrollView(this);
        lyricScroll.setVerticalScrollBarEnabled(false);
        lyricScroll.setVerticalFadingEdgeEnabled(true);
        lyricScroll.setFadingEdgeLength(dp(32));
        lyricScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lyricColumn = new LinearLayout(this);
        lyricColumn.setOrientation(LinearLayout.VERTICAL);
        lyricScroll.addView(lyricColumn, new FrameLayout.LayoutParams(-1, -2));
        lyricScroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, oldR, ob) -> {
            int pad = (b - t) / 2;
            if (lyricColumn.getPaddingTop() != pad) lyricColumn.setPadding(0, pad, 0, pad);
        });
        lyricScroll.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) cancelScroll();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) {
                userScrollAt = SystemClock.elapsedRealtime();
            }
            return false;
        });
        lyricFrame.addView(lyricScroll, new FrameLayout.LayoutParams(-1, -1));
        messageView = text("", 16, SOFT_WHITE, false);
        lyricFrame.addView(messageView, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START));
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lyricLp.leftMargin = dp(22);
        lyricLp.rightMargin = dp(22);
        lyricLp.topMargin = dp(6);
        content.addView(lyricFrame, lyricLp);

        // progresso discreto (arrastável)
        seekBar = new SeekBarView(this);
        seekBar.setListener(new SeekBarView.Listener() {
            @Override public void onStart() { seeking = true; }
            @Override public void onChange(float f) { }
            @Override public void onStop(float f) {
                seeking = false;
                if (engine.duration() > 0) engine.seekTo((long) (f * engine.duration()));
                kick();
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(-1, dp(22));
        seekLp.leftMargin = dp(14);
        seekLp.rightMargin = dp(14);
        content.addView(seekBar, seekLp);

        // botões em pílula: PLAY à esquerda, anterior/próxima à direita
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        controls.setPadding(dp(8), 0, dp(8), 0);
        playBtn = new PillButton(this, PillButton.PLAY);
        playBtn.setContentDescription("Tocar ou pausar");
        playBtn.setOnClickListener(v -> engine.togglePlay());
        prevBtn = new PillButton(this, PillButton.PREV);
        prevBtn.setContentDescription("Anterior");
        prevBtn.setOnClickListener(v -> engine.skip(false));
        nextBtn = new PillButton(this, PillButton.NEXT);
        nextBtn.setContentDescription("Próxima");
        nextBtn.setOnClickListener(v -> engine.skip(true));
        controls.addView(playBtn, new LinearLayout.LayoutParams(-2, -2));
        controls.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        controls.addView(prevBtn, new LinearLayout.LayoutParams(-2, -2));
        controls.addView(nextBtn, new LinearLayout.LayoutParams(-2, -2));
        content.addView(controls, new LinearLayout.LayoutParams(-1, -2));

        // ícones do topo: temas e ajustes
        topBar = new LinearLayout(this);
        themeBtn = new MediaIconView(this, MediaIconView.THEME);
        themeBtn.setContentDescription("Temas e vinis");
        themeBtn.setOnClickListener(v -> showThemeSheet());
        menuBtn = new MediaIconView(this, MediaIconView.MENU);
        menuBtn.setContentDescription("Ajustes");
        menuBtn.setOnClickListener(v -> showSettingsSheet());
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        iconLp.leftMargin = dp(8);
        topBar.addView(themeBtn, iconLp);
        topBar.addView(menuBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        ((LinearLayout.LayoutParams) menuBtn.getLayoutParams()).leftMargin = dp(8);
        TextView find = text("🔍 Buscar  ♫", 15, Color.WHITE, true);
        find.setGravity(Gravity.CENTER);
        find.setPadding(dp(16), 0, dp(16), 0);
        find.setBackground(Ui.rect(0x66000000, dp(22)));
        find.setOnClickListener(v -> startActivity(new Intent(this, IdentifyActivity.class)));
        LinearLayout.LayoutParams findLp = new LinearLayout.LayoutParams(-2, dp(44));
        findLp.leftMargin = dp(8);
        topBar.addView(find, findLp);
        rootFrame.addView(topBar, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
        positionTopBar();

        applyTheme(false);
        bindAll();
        content.setAlpha(0f);
        content.animate().alpha(1f).setDuration(320).start();
    }

    // ---------------------------------------------------------------- temas

    private int themeTop() {
        if (themeIndex == THEME_ALBUM) return Ui.blend(engine.accent(), Color.BLACK, 0.15f);
        return Ui.blend(THEME_BG[themeIndex], Color.WHITE, 0.04f);
    }

    private int themeBottom() {
        if (themeIndex == THEME_ALBUM) return Ui.blend(engine.accent(), Color.BLACK, 0.55f);
        return THEME_BG[themeIndex];
    }

    private void applyTheme(boolean animate) {
        if (!inPlayer || trackTitle == null) return;
        boolean light = themeIndex <= 1;
        textColor = light ? 0xFF1A1A1A : Color.WHITE;
        int top = themeTop(), bottom = themeBottom();
        backdrop.setTheme(top, bottom, animate);
        trackTitle.setTextColor(textColor);
        artistView.setTextColor(Ui.withAlpha(textColor, 170));
        messageView.setTextColor(Ui.withAlpha(textColor, 190));
        for (TextView t : lyricViews) t.setTextColor(textColor);
        seekBar.setFillColor(textColor);
        seekBar.setTrackColor(Ui.withAlpha(textColor, 50));
        int mid = Ui.blend(top, bottom, 0.5f);
        playBtn.applyTheme(mid, textColor);
        prevBtn.applyTheme(mid, textColor);
        nextBtn.applyTheme(mid, textColor);
        themeBtn.setColors(textColor, Ui.withAlpha(textColor, 28));
        menuBtn.setColors(textColor, Ui.withAlpha(textColor, 28));
        setLightBars(light);
    }

    // --------------------------------------------------------------- gavetas

    private void showSheet(View body) {
        hideSheet(false);
        sheetLayer = new FrameLayout(this);
        View scrim = new View(this);
        scrim.setBackgroundColor(0x73000000);
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> hideSheet(true));
        sheetLayer.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setPadding(dp(20), dp(10), dp(20), bottomInset + dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1E1B22);
        float rad = dp(26);
        bg.setCornerRadii(new float[]{rad, rad, rad, rad, 0, 0, 0, 0});
        sheet.setBackground(bg);
        View handle = new View(this);
        handle.setBackground(Ui.rect(Color.argb(90, 255, 255, 255), dp(3)));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(38), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(16);
        sheet.addView(handle, handleLp);
        sheet.addView(body, new LinearLayout.LayoutParams(-1, -2));
        sheetLayer.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        rootFrame.addView(sheetLayer, new FrameLayout.LayoutParams(-1, -1));

        scrim.animate().alpha(1f).setDuration(240).start();
        sheet.setTranslationY(dp(420));
        sheet.animate().translationY(0f).setDuration(340).setInterpolator(new DecelerateInterpolator(1.8f)).start();
    }

    private void hideSheet(boolean animate) {
        if (sheetLayer == null) return;
        final FrameLayout layer = sheetLayer;
        sheetLayer = null;
        floatingRow = null;
        if (!animate) {
            rootFrame.removeView(layer);
            return;
        }
        View scrim = layer.getChildAt(0);
        View sheet = layer.getChildAt(1);
        scrim.animate().alpha(0f).setDuration(220).start();
        sheet.animate().translationY(Math.max(sheet.getHeight(), dp(300))).setDuration(240)
                .setInterpolator(new AccelerateInterpolator()).withEndAction(() -> rootFrame.removeView(layer)).start();
    }

    private TextView sheetLabel(String s) {
        TextView t = text(s, 14, Color.argb(170, 255, 255, 255), false);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private GradientDrawable swatchDrawable(int index, boolean selected) {
        GradientDrawable d;
        if (index == THEME_ALBUM) {
            d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                    Ui.blend(engine.accent(), Color.BLACK, 0.15f), Ui.blend(engine.accent(), Color.BLACK, 0.55f)});
        } else {
            d = new GradientDrawable();
            d.setColor(THEME_BG[index]);
        }
        d.setCornerRadius(dp(14));
        d.setStroke(selected ? dp(2) : Math.max(1, dp(1)), selected ? Color.WHITE : Color.argb(50, 255, 255, 255));
        return d;
    }

    private GradientDrawable ringDrawable(boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.TRANSPARENT);
        d.setStroke(dp(2), selected ? Color.WHITE : Color.TRANSPARENT);
        return d;
    }

    private boolean vinylOptionSelected(int option) {
        return option == 0 ? vinylShuffle : (!vinylShuffle && vinylStyle == option - 1);
    }

    private void showThemeSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(sheetLabel("Tema"));

        LinearLayout themes = new LinearLayout(this);
        final List<View> swatches = new ArrayList<>();
        for (int i = 0; i < THEME_BG.length; i++) {
            final int idx = i;
            View swatch = new View(this);
            swatch.setBackground(swatchDrawable(i, i == themeIndex));
            Ui.press(swatch);
            swatch.setOnClickListener(v -> {
                themeIndex = idx;
                prefs.edit().putInt("theme", idx).apply();
                applyTheme(true);
                for (int k = 0; k < swatches.size(); k++) swatches.get(k).setBackground(swatchDrawable(k, k == themeIndex));
            });
            swatches.add(swatch);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            themes.addView(swatch, lp);
        }
        body.addView(themes, new LinearLayout.LayoutParams(-1, -2));

        TextView vinylLabel = sheetLabel("Vinil");
        vinylLabel.setPadding(0, dp(20), 0, dp(10));
        body.addView(vinylLabel);
        LinearLayout vinyls = new LinearLayout(this);
        final List<FrameLayout> rings = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            final int option = i;
            FrameLayout cell = new FrameLayout(this);
            cell.setPadding(dp(4), dp(4), dp(4), dp(4));
            cell.setBackground(ringDrawable(vinylOptionSelected(i)));
            if (i == 0) {
                MediaIconView shuffle = new MediaIconView(this, MediaIconView.SHUFFLE);
                shuffle.setEnabled(false);
                shuffle.setColors(Color.WHITE, Color.argb(30, 255, 255, 255));
                cell.addView(shuffle, new FrameLayout.LayoutParams(-1, -1));
            } else {
                VinylView preview = new VinylView(this);
                preview.setStyle(i - 1);
                preview.setArt(engine.art(), engine.accent());
                cell.addView(preview, new FrameLayout.LayoutParams(-1, -1));
            }
            Ui.press(cell);
            cell.setOnClickListener(v -> {
                if (option == 0) {
                    vinylShuffle = true;
                    vinylStyle = random.nextInt(4);
                } else {
                    vinylShuffle = false;
                    vinylStyle = option - 1;
                }
                prefs.edit().putBoolean("vinyl_shuffle", vinylShuffle).putInt("vinyl_style", vinylStyle).apply();
                turntable.vinyl().setStyle(vinylStyle);
                for (int k = 0; k < rings.size(); k++) rings.get(k).setBackground(ringDrawable(vinylOptionSelected(k)));
            });
            rings.add(cell);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            vinyls.addView(cell, lp);
        }
        body.addView(vinyls, new LinearLayout.LayoutParams(-1, -2));
        showSheet(body);
    }

    private TextView sheetRow(String label, View.OnClickListener action) {
        TextView t = text(label, 16, Color.WHITE, false);
        t.setTypeface(Ui.medium());
        t.setPadding(dp(18), dp(16), dp(18), dp(16));
        t.setBackground(Ui.rect(Color.argb(24, 255, 255, 255), dp(16)));
        t.setClickable(true);
        Ui.press(t);
        t.setOnClickListener(action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        t.setLayoutParams(lp);
        return t;
    }

    private void showSettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(sheetLabel("Ajustes"));
        TextView row = sheetRow("Janela flutuante", v -> toggleFloatingWindow());
        body.addView(row);
        body.addView(sheetRow("Permissão de sobreposição", v -> {
            if (Build.VERSION.SDK_INT >= 23) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            }
        }));
        body.addView(sheetRow("Desconectar do Spotify", v -> disconnect()));
        TextView version = text("Letras do Spotify · versão 1.7.0", 12, Color.argb(110, 255, 255, 255), false);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(6), 0, 0);
        body.addView(version);
        showSheet(body);
        floatingRow = row;
        refreshFloatingRow();
    }

    // ------------------------------------------------------- estado do player

    private void bindAll() {
        Ui.swapText(trackTitle, engine.hasTrack() ? engine.title() : "Nada tocando", false, 0);
        Ui.swapText(artistView, engine.hasTrack() ? engine.artist() : "", false, 0);
        turntable.vinyl().setArt(engine.art(), engine.accent());
        if (themeIndex == THEME_ALBUM) applyTheme(false);
        if (engine.lyrics() != boundLyrics || engine.lyricsStatus() != boundStatus || !engine.trackId().equals(boundTrack)) {
            rebuildLyrics();
        }
        bindPlayback(false);
    }

    private void bindPlayback(boolean animate) {
        if (!inPlayer) return;
        boolean pl = engine.playing();
        playBtn.setPlaying(pl);
        turntable.vinyl().setSpinning(pl);
        turntable.arm().setPlaying(pl, animate);
        if (!seeking) {
            long pos = engine.position(), dur = engine.duration();
            float f = dur > 0 ? (float) pos / dur : 0f;
            seekBar.setProgress(f);
            turntable.arm().setProgress(f);
        }
        kick();
    }

    private final PlayerEngine.Listener listener = new PlayerEngine.Listener() {
        @Override void onPlaybackChanged() { bindPlayback(true); }
        @Override void onTrackChanged() {
            if (!inPlayer) return;
            Ui.swapText(trackTitle, engine.hasTrack() ? engine.title() : "Nada tocando", true, dp(8));
            Ui.swapText(artistView, engine.hasTrack() ? engine.artist() : "", true, dp(8));
            if (vinylShuffle && engine.hasTrack()) {
                vinylStyle = random.nextInt(4);
                prefs.edit().putInt("vinyl_style", vinylStyle).apply();
                turntable.vinyl().setStyle(vinylStyle);
            }
            turntable.vinyl().setArt(engine.art(), engine.accent());
            if (themeIndex == THEME_ALBUM) applyTheme(true);
            rebuildLyrics();
            bindPlayback(true);
        }
        @Override void onArtChanged() {
            if (!inPlayer) return;
            turntable.vinyl().setArt(engine.art(), engine.accent());
            if (themeIndex == THEME_ALBUM) applyTheme(true);
        }
        @Override void onLyricsChanged() { if (inPlayer) rebuildLyrics(); }
        @Override void onMessage(String message) { Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show(); }
        @Override void onAuthLost() {
            stopOverlay();
            showHome();
            status.setText("Sessão expirada. Conecte novamente.");
        }
    };

    // ------------------------------------------------------- loop de animação

    private void kick() {
        if (inPlayer && resumed && !frameScheduled) {
            frameScheduled = true;
            rootFrame.postOnAnimation(frame);
        }
    }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            frameScheduled = false;
            if (!inPlayer || !resumed || seekBar == null) return;
            long pos = engine.position(), dur = engine.duration();
            float f = dur > 0 ? (float) pos / dur : 0f;
            if (!seeking) seekBar.setProgress(f);
            turntable.arm().setProgress(f);
            updateLine(pos, true);
            if (engine.playing()) {
                frameScheduled = true;
                rootFrame.postOnAnimation(this);
            }
        }
    };

    // ------------------------------------------------------------------ letras

    private void startPulse() {
        stopPulse();
        pulseAnim = ObjectAnimator.ofFloat(messageView, "alpha", 0.35f, 1f);
        pulseAnim.setDuration(900);
        pulseAnim.setRepeatCount(ObjectAnimator.INFINITE);
        pulseAnim.setRepeatMode(ObjectAnimator.REVERSE);
        pulseAnim.start();
    }

    private void stopPulse() {
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
        if (messageView != null) messageView.setAlpha(1f);
    }

    private void cancelScroll() {
        if (scrollAnim != null) {
            scrollAnim.cancel();
            scrollAnim = null;
        }
    }

    /** Escala a partir do canto esquerdo (as letras são alinhadas à esquerda). */
    private void anchorLeft(TextView view) {
        view.addOnLayoutChangeListener((v, l1, t1, r1, b1, l2, t2, r2, b2) -> {
            v.setPivotX(0f);
            v.setPivotY((b1 - t1) / 2f);
        });
    }

    private void rebuildLyrics() {
        cancelScroll();
        stopPulse();
        lyricColumn.removeAllViews();
        lyricViews.clear();
        activeLine = -2;
        PlayerEngine.Lyrics ly = engine.lyrics();
        int st = engine.lyricsStatus();
        boundTrack = engine.trackId();
        boundLyrics = ly;
        boundStatus = st;
        if (st == PlayerEngine.LYRICS_READY && ly != null) {
            messageView.setVisibility(View.GONE);
            for (int i = 0; i < ly.size(); i++) {
                String line = ly.lines[i].trim().isEmpty() ? "♪" : ly.lines[i];
                TextView t = text(line, ly.synced ? 21 : 16, textColor, true);
                t.setGravity(Gravity.START);
                t.setPadding(0, dp(6), 0, dp(6));
                if (ly.synced) {
                    anchorLeft(t);
                    t.setAlpha(0.3f);
                    t.setScaleX(0.94f);
                    t.setScaleY(0.94f);
                    final long time = ly.times[i];
                    t.setOnClickListener(v -> engine.seekTo(time));
                }
                lyricColumn.addView(t, new LinearLayout.LayoutParams(-1, -2));
                lyricViews.add(t);
            }
            lyricColumn.setAlpha(0f);
            lyricColumn.animate().alpha(1f).setDuration(350).start();
            updateLine(engine.position(), false);
        } else {
            lyricColumn.setAlpha(1f);
            String msg;
            if (!engine.hasTrack()) msg = "Abra o Spotify e reproduza uma música.";
            else if (st == PlayerEngine.LYRICS_LOADING) msg = "Buscando letra…";
            else if (st == PlayerEngine.LYRICS_MISSING) msg = "Letra não encontrada para esta música.";
            else if (st == PlayerEngine.LYRICS_ERROR) msg = "Não foi possível buscar a letra.";
            else msg = "";
            messageView.setText(msg);
            messageView.setVisibility(View.VISIBLE);
            if (engine.hasTrack() && st == PlayerEngine.LYRICS_LOADING) startPulse();
        }
    }

    private float alphaFor(int i, int idx) {
        if (i == idx) return 1f;
        int d = idx < 0 ? i + 1 : Math.abs(i - idx);
        boolean past = idx >= 0 && i < idx;
        if (d == 1) return past ? 0.45f : 0.62f;
        if (d == 2 && !past) return 0.45f;
        return 0.3f;
    }

    private void updateLine(long pos, boolean animate) {
        PlayerEngine.Lyrics ly = engine.lyrics();
        if (ly == null || !ly.synced || lyricViews.isEmpty()) return;
        int idx = PlayerEngine.lineAt(ly, pos);
        if (idx == activeLine) return;
        int old = activeLine;
        activeLine = idx;
        for (int i = 0; i < lyricViews.size(); i++) {
            boolean near = Math.abs(i - idx) <= 3 || Math.abs(i - old) <= 3;
            if (old != -2 && animate && !near) continue;
            TextView v = lyricViews.get(i);
            float a = alphaFor(i, idx), s = i == idx ? 1f : 0.94f;
            v.animate().cancel();
            if (animate && near) {
                v.animate().alpha(a).scaleX(s).scaleY(s).setDuration(380)
                        .setInterpolator(new DecelerateInterpolator(1.4f)).start();
            } else {
                v.setAlpha(a);
                v.setScaleX(s);
                v.setScaleY(s);
            }
        }
        if (idx >= 0) scrollToLine(idx, animate && old != -2, 0);
    }

    private void scrollToLine(final int idx, final boolean animate, final int attempt) {
        if (SystemClock.elapsedRealtime() - userScrollAt < 3500) return;
        lyricScroll.post(() -> {
            if (idx >= lyricViews.size()) return;
            TextView line = lyricViews.get(idx);
            if ((line.getHeight() == 0 || lyricScroll.getHeight() == 0) && attempt < 6) {
                lyricScroll.postDelayed(() -> scrollToLine(idx, animate, attempt + 1), 60);
                return;
            }
            int max = Math.max(0, lyricColumn.getHeight() - lyricScroll.getHeight());
            int target = Math.max(0, Math.min(max, line.getTop() + line.getHeight() / 2 - lyricScroll.getHeight() / 2));
            cancelScroll();
            if (!animate) {
                lyricScroll.scrollTo(0, target);
                return;
            }
            scrollAnim = ObjectAnimator.ofInt(lyricScroll, "scrollY", lyricScroll.getScrollY(), target);
            scrollAnim.setDuration(520);
            scrollAnim.setInterpolator(new DecelerateInterpolator(1.6f));
            scrollAnim.start();
        });
    }

    // ---------------------------------------------------------- janela flutuante

    private void refreshFloatingRow() {
        if (floatingRow == null) return;
        boolean on = prefs.getBoolean("overlay_enabled", false);
        floatingRow.setText(on ? "Janela flutuante: ligada" : "Janela flutuante: desligada");
        floatingRow.setTextColor(on ? Ui.GREEN : Color.WHITE);
    }

    private void stopOverlay() {
        prefs.edit().putBoolean("overlay_enabled", false).apply();
        stopService(new Intent(this, FloatingLyricsService.class));
        refreshFloatingRow();
    }

    private void toggleFloatingWindow() {
        if (prefs.getBoolean("overlay_enabled", false)) stopOverlay();
        else enableFloatingWindow();
    }

    private void enableFloatingWindow() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Permita \"Exibir sobre outros apps\" e volte.", Toast.LENGTH_LONG).show();
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())), OVERLAY_REQUEST);
            return;
        }
        prefs.edit().putBoolean("overlay_enabled", true).apply();
        Intent service = new Intent(this, FloatingLyricsService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
        else startService(service);
        refreshFloatingRow();
        Toast.makeText(this, "Arraste para mover. Toque em — para minimizar.", Toast.LENGTH_LONG).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == OVERLAY_REQUEST && (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this))) enableFloatingWindow();
    }

    private void disconnect() {
        stopOverlay();
        engine.logout();
        showHome();
    }
}
