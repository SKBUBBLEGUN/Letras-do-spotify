package com.skbubblegun.letrasspotify;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

/** Painel translúcido: identifica pelo app Google ou pesquisa no Spotify, e toca. */
public class IdentifyActivity extends Activity {
    private SharedPreferences prefs;
    private TextView status;
    private EditText query;
    private LinearLayout results;
    private Button listenBtn;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(PlayerEngine.PREF, MODE_PRIVATE);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(20), dp(20), dp(28));
        sheet.setBackground(Ui.rect(0xF21E1B22, dp(26)));
        sheet.setClickable(true);

        query = field("Pesquisar música no Spotify", "");
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v, a, e) -> { search(query.getText().toString(), false); return true; });
        sheet.addView(query);
        listenBtn = new Button(this);
        listenBtn.setText("♫ Identificar o que está tocando");
        listenBtn.setOnClickListener(v -> listen());
        sheet.addView(listenBtn);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(10), 0, dp(10));
        sheet.addView(status);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(results);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, dp(220)));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x66000000);
        root.setFitsSystemWindows(true);
        root.setOnClickListener(v -> finish());
        root.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
        if (getIntent().getBooleanExtra("ouvir", false)) listen();
    }

    private int dp(float v) { return Ui.dp(this, v); }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0x99FFFFFF);
        return e;
    }

    /** Abre a pesquisa de música do app Google. O resultado fica na tela do Google. */
    private void listen() {
        try {
            startActivity(new android.content.Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH")
                    .setPackage("com.google.android.googlequicksearchbox")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            status.setText("Este celular não abriu a pesquisa de música do Google.");
        }
    }

    private void search(String q, boolean autoplay) {
        if (q.trim().isEmpty()) return;
        status.setText("Pesquisando…");
        PlayerEngine.get(this).search(q, (tracks, error) -> {
            if (isFinishing()) return;
            results.removeAllViews();
            status.setText(error != null ? error : tracks.isEmpty() ? "Nada encontrado no Spotify." : "");
            if (tracks == null || tracks.isEmpty()) return;
            for (String[] t : tracks) {
                TextView row = new TextView(this);
                row.setText(t[1] + "\n" + t[2]);
                row.setTextColor(Color.WHITE);
                row.setTextSize(15);
                row.setPadding(dp(8), dp(10), dp(8), dp(10));
                row.setOnClickListener(v -> play(t));
                results.addView(row);
            }
            if (autoplay) play(tracks.get(0));
        });
    }

    private void play(String[] t) {
        PlayerEngine.get(this).playUri(t[0], (x, error) ->
                status.setText(error != null ? error : "Tocando: " + t[1] + " · " + t[2]));
    }
}
