package com.skbubblegun.letrasspotify;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

/** Tela invisível: confere permissões, liga a escuta e sai, para o vídeo continuar tocando. */
public final class ListenActivity extends Activity {
    private boolean waiting;

    @Override protected void onResume() {
        super.onResume();
        if (waiting) return;
        waiting = true;
        continueFlow();
    }

    private void continueFlow() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        } else if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Permita a sobreposição e toque em Identificar de novo.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            finish();
        } else if (getIntent().getBooleanExtra("token", false)
                || getSharedPreferences("listen", 0).getString("token", "").isEmpty()) {
            askToken();
        } else {
            begin();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] result) {
        super.onRequestPermissionsResult(code, p, result);
        if (code == 1 && result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED) {
            waiting = false;
            continueFlow();
        } else {
            Toast.makeText(this, "Sem o microfone não dá para identificar.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void askToken() {
        EditText field = new EditText(this);
        field.setHint("Cole o token de dashboard.audd.io");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Token do AudD").setView(field)
                .setPositiveButton("Salvar e ouvir", (d, w) -> {
                    String t = field.getText().toString().trim();
                    if (t.isEmpty()) { finish(); return; }
                    getSharedPreferences("listen", 0).edit().putString("token", t).apply();
                    begin();
                })
                .setNegativeButton("Cancelar", (d, w) -> finish())
                .setOnCancelListener(d -> finish()).show();
    }

    private void begin() {
        Intent service = new Intent(this, ListenService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
        else startService(service);
        finish();
    }
}
