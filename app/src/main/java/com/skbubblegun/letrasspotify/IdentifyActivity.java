package com.skbubblegun.letrasspotify;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;


/** Tela de identificação legível, sem abrir o Google nem iniciar o microfone automaticamente. */
public final class IdentifyActivity extends Activity {
    private static final int BG = 0xFF0B0B0F;
    private static final int CARD = 0xFF18181F;
    private static final int FIELD = 0xFF24242C;
    private static final int WHITE = 0xFFF7F7FA;
    private static final int MUTED = 0xFFB7B7C2;
    private static final int GREEN = 0xFF1ED760;
    private TextView accessButton, trackTitle, trackArtist, trackSource, trackState, status;
    private EditText query;
    private LinearLayout results;
    private DevicePlayback.Track detected;

    private int dp(float value) { return Ui.dp(this, value); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        window.getDecorView().setSystemUiVisibility(0);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(12), dp(20), dp(28));
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            page.setPadding(dp(20), insets.getSystemWindowInsetTop() + dp(12),
                    dp(20), insets.getSystemWindowInsetBottom() + dp(28));
            return insets;
        });
        setContentView(scroll);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 34, WHITE, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(buttonBg(FIELD, dp(16)));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(44)));
        TextView heading = text("Encontrar música", 23, WHITE, true);
        LinearLayout.LayoutParams headingLp = new LinearLayout.LayoutParams(0, -2, 1f);
        headingLp.leftMargin = dp(14);
        top.addView(heading, headingLp);
        page.addView(top);

        TextView intro = text("Veja o que está tocando no aparelho ou procure uma faixa no Spotify.",
                14, MUTED, false);
        intro.setPadding(0, dp(10), 0, dp(20));
        page.addView(intro);

        TextView listen = actionButton("OUVIR E IDENTIFICAR", true);
        LinearLayout.LayoutParams listenLp = new LinearLayout.LayoutParams(-1, dp(56));
        listenLp.bottomMargin = dp(20);
        page.addView(listen, listenLp);
        listen.setOnClickListener(v -> startActivity(new Intent(this, ListenActivity.class)));

        LinearLayout nowCard = card();
        page.addView(sectionLabel("REPRODUÇÃO DO APARELHO"));
        trackTitle = text("Nenhuma faixa detectada", 20, WHITE, true);
        trackTitle.setPadding(0, dp(4), 0, dp(4));
        nowCard.addView(trackTitle);
        trackArtist = text("Ative o acesso à reprodução para ler título e artista dos players compatíveis.",
                14, MUTED, false);
        nowCard.addView(trackArtist);
        trackSource = text("", 12, MUTED, false);
        LinearLayout.LayoutParams sourceLp = new LinearLayout.LayoutParams(-1, -2);
        sourceLp.topMargin = dp(8);
        nowCard.addView(trackSource, sourceLp);
        trackState = text("", 12, GREEN, true);
        nowCard.addView(trackState);

        accessButton = actionButton("ATIVAR ACESSO À REPRODUÇÃO", true);
        LinearLayout.LayoutParams accessLp = new LinearLayout.LayoutParams(-1, dp(48));
        accessLp.topMargin = dp(16);
        nowCard.addView(accessButton, accessLp);
        accessButton.setOnClickListener(v -> onAccessButton());

        TextView permissionNote = text(
                "O Android exige a permissão ampla de Acesso às notificações para liberar as sessões de mídia. Este serviço consulta os metadados dos players e não processa o texto das notificações nem grava áudio.",
                12, MUTED, false);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
        noteLp.topMargin = dp(12);
        nowCard.addView(permissionNote, noteLp);
        page.addView(nowCard);

        TextView limitation = text(
                "Importante: isso funciona com aplicativos que publicam uma sessão de mídia. Para outros sons, use Ouvir e identificar, que usa o microfone e envia o trecho ao AudD.",
                12, MUTED, false);
        limitation.setPadding(dp(4), dp(12), dp(4), dp(20));
        page.addView(limitation);

        page.addView(sectionLabel("PESQUISAR NO SPOTIFY"));
        LinearLayout searchCard = card();
        page.addView(searchCard);
        query = new EditText(this);
        query.setSingleLine(true);
        query.setTextColor(WHITE);
        query.setHintTextColor(0xFF9B9BA6);
        query.setHint("Nome da música ou artista");
        query.setTextSize(15);
        query.setPadding(dp(14), 0, dp(14), 0);
        query.setBackground(buttonBg(FIELD, dp(13), 0xFF454550));
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v, action, event) -> { search(); return true; });
        searchCard.addView(query, new LinearLayout.LayoutParams(-1, dp(50)));
        TextView searchButton = actionButton("PESQUISAR FAIXAS", true);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(48));
        searchLp.topMargin = dp(12);
        searchCard.addView(searchButton, searchLp);
        searchButton.setOnClickListener(v -> search());
        status = text("", 13, MUTED, false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.topMargin = dp(10);
        searchCard.addView(status, statusLp);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams resultsLp = new LinearLayout.LayoutParams(-1, -2);
        resultsLp.topMargin = dp(8);
        searchCard.addView(results, resultsLp);

        TextView footer = text("Dica: abra o aplicativo de música, dê Play e toque em Atualizar faixa.",
                12, MUTED, false);
        footer.setPadding(dp(4), dp(18), dp(4), 0);
        page.addView(footer);
        refreshDeviceTrack();
    }

    @Override protected void onResume() {
        super.onResume();
        if (accessButton != null) refreshDeviceTrack();
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(buttonBg(CARD, dp(20), 0xFF30303A));
        return box;
    }

    private TextView sectionLabel(String value) {
        TextView label = text(value, 11, GREEN, true);
        label.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(9);
        return label;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(bold ? Typeface.create("sans-serif", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL));
        return view;
    }

    private GradientDrawable buttonBg(int color, int radius) {
        return Ui.rect(color, radius);
    }

    private GradientDrawable buttonBg(int color, int radius, int stroke) {
        return Ui.rect(color, radius, dp(1), stroke);
    }

    private TextView actionButton(String label, boolean primary) {
        TextView button = text(label, 13, primary ? 0xFF07130B : WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setLetterSpacing(0.04f);
        button.setBackground(buttonBg(primary ? GREEN : FIELD, dp(14), primary ? GREEN : 0xFF4B4B55));
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void onAccessButton() {
        if (!DevicePlayback.hasAccess(this)) {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Exception e) {
                trackArtist.setText("Não foi possível abrir as configurações de acesso às notificações.");
            }
        } else {
            refreshDeviceTrack();
        }
    }

    private void refreshDeviceTrack() {
        boolean allowed = DevicePlayback.hasAccess(this);
        accessButton.setText(allowed ? "ATUALIZAR FAIXA" : "ATIVAR ACESSO À REPRODUÇÃO");
        accessButton.setOnClickListener(v -> onAccessButton());
        if (!allowed) {
            detected = null;
            trackTitle.setText("Acesso ainda não ativado");
            trackArtist.setText("Toque no botão acima e permita o acesso do Letras às notificações de mídia.");
            trackSource.setText("");
            trackState.setText("");
            return;
        }

        detected = DevicePlayback.current(this);
        if (detected == null) {
            trackTitle.setText("Nenhuma faixa detectada");
            trackArtist.setText("Abra Spotify, YouTube Music ou outro player compatível, dê Play e toque em Atualizar faixa.");
            trackSource.setText("");
            trackState.setText("Somente apps que publicam metadados de mídia podem ser lidos.");
            return;
        }
        trackTitle.setText(detected.title);
        trackArtist.setText(detected.artist.isEmpty() ? "Artista não informado pelo aplicativo" : detected.artist);
        trackSource.setText("FONTE: " + detected.app);
        trackState.setText(detected.playing ? "●  TOCANDO AGORA" : "Ⅱ  PAUSADO");
        query.setText(detected.title + (detected.artist.isEmpty() ? "" : " " + detected.artist));
    }

    private void search() {
        String q = query.getText().toString().trim();
        if (q.isEmpty()) {
            status.setText("Digite o nome de uma música ou artista.");
            return;
        }
        status.setText("Buscando no Spotify…");
        results.removeAllViews();
        PlayerEngine.get(this).search(q, (tracks, error) -> {
            if (isFinishing()) return;
            results.removeAllViews();
            if (error != null) {
                status.setText(error);
                return;
            }
            if (tracks == null || tracks.isEmpty()) {
                status.setText("Nenhuma faixa encontrada.");
                return;
            }
            status.setText("Selecione uma faixa para tocar no Spotify:");
            for (String[] track : tracks) {
                TextView row = text(track[1] + "\n" + track[2] + "   ›", 14, WHITE, true);
                row.setPadding(dp(12), dp(13), dp(12), dp(13));
                row.setBackground(buttonBg(FIELD, dp(12), 0xFF383842));
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
                rowLp.topMargin = dp(7);
                results.addView(row, rowLp);
                row.setOnClickListener(v -> play(track));
            }
        });
    }

    private void play(String[] track) {
        status.setText("Enviando faixa ao Spotify…");
        PlayerEngine.get(this).playUri(track[0], (unused, error) ->
                status.setText(error != null ? error : "Tocando: " + track[1] + " · " + track[2]));
    }
}
