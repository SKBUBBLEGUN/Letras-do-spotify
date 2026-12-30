package com.skbubblegun.letrasspotify;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Grava alguns segundos, consulta o AudD e mostra o resultado sobre o app aberto. */
public final class ListenService extends Service {
    private final Handler main = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private LinearLayout panel;
    private TextView title, subtitle;
    private ImageView cover;
    private ValueAnimator pulse;
    private MediaRecorder recorder;
    private File clip;
    private int session;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Notification.Builder n;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("listen", "Identificar música", NotificationManager.IMPORTANCE_LOW));
            n = new Notification.Builder(this, "listen");
        } else n = new Notification.Builder(this);
        Notification note = n.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Identificando música").build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(77, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(77, note);
            if (root == null) show();
            record();
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Não foi possível iniciar a escuta.", android.widget.Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private TextView label(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void button(String s, boolean primary, Runnable action) {
        TextView b = label(s, 15, primary ? 0xFF06140B : 0xFFFFFFFF);
        b.setTypeface(Ui.medium());
        b.setBackground(Ui.rect(primary ? Ui.GREEN : 0xFF2A2A34, Ui.dp(this, 24)));
        b.setOnClickListener(v -> action.run());
        Ui.press(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 48));
        lp.topMargin = Ui.dp(this, 10);
        panel.addView(b, lp);
    }

    private void show() {
        int d = Ui.dp(this, 16);
        root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0x99304BFF, 0x338B2CF5, 0xAA12B85A}));
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(d, d, d, d);
        panel.setBackground(Ui.rect(0xF2000000, Ui.dp(this, 32)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(d, d, d, d * 3);
        root.addView(panel, lp);

        TextView close = label("✕", 20, 0xFFFFFFFF);
        close.setContentDescription("Fechar");
        close.setBackground(Ui.rect(0xB3000000, d * 2));
        close.setOnClickListener(v -> stopSelf());
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(d * 3, d * 3);
        cl.setMargins(d, d * 3, 0, 0);
        root.addView(close, cl);

        getSystemService(WindowManager.class).addView(root, new WindowManager.LayoutParams(-1, -1,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT));
        panel.setTranslationY(d * 12);
        panel.animate().translationY(0).setDuration(320).start();
    }

    private void base(String head, String sub) {
        if (pulse != null) pulse.cancel();
        panel.removeAllViews();
        cover = new ImageView(this);
        cover.setVisibility(android.view.View.GONE);
        panel.addView(cover, new LinearLayout.LayoutParams(Ui.dp(this, 112), Ui.dp(this, 112)));
        title = label(head, 20, 0xFFFFFFFF);
        title.setTypeface(Ui.bold());
        subtitle = label(sub, 14, 0xFFB9B9C4);
        panel.addView(title);
        panel.addView(subtitle);
    }

    private void record() {
        release();
        final int id = ++session;
        base("Ouvindo…", "Deixe a música tocar no alto-falante");
        pulse = ValueAnimator.ofFloat(1f, 0.35f);
        pulse.setDuration(700);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.addUpdateListener(a -> title.setAlpha((float) a.getAnimatedValue()));
        pulse.start();
        try {
            clip = new File(getCacheDir(), "clip" + id + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setOutputFile(clip.getAbsolutePath());
            recorder.prepare();
            recorder.start();
        } catch (Exception e) {
            fail("O microfone está indisponível.");
            return;
        }
        main.postDelayed(() -> {
            if (id != session) return;
            try { recorder.stop(); } catch (Exception e) { fail("A gravação falhou."); return; }
            release();
            base("Procurando…", "Consultando o AudD");
            File file = clip;
            String token = getSharedPreferences("listen", 0).getString("token", "");
            new Thread(() -> recognize(id, file, token)).start();
        }, 8000);
    }

    private void recognize(int id, File file, String token) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.audd.io/").openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=letras");
            try (OutputStream out = c.getOutputStream()) {
                out.write(("--letras\r\nContent-Disposition: form-data; name=\"api_token\"\r\n\r\n" + token
                        + "\r\n--letras\r\nContent-Disposition: form-data; name=\"return\"\r\n\r\nspotify"
                        + "\r\n--letras\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.m4a\""
                        + "\r\nContent-Type: audio/mp4\r\n\r\n").getBytes("UTF-8"));
                out.write(Files_read(file));
                out.write("\r\n--letras--\r\n".getBytes("UTF-8"));
            }
            JSONObject json;
            try (InputStream in = c.getInputStream()) { json = new JSONObject(new String(read(in), "UTF-8")); }
            if (!"success".equals(json.optString("status"))) {
                JSONObject err = json.optJSONObject("error");
                String msg = err == null ? "O AudD recusou o pedido." : err.optString("error_message");
                main.post(() -> { if (id == session) fail(msg); });
                return;
            }
            JSONObject r = json.optJSONObject("result");
            if (r == null) {
                main.post(() -> { if (id == session) fail("Não reconheci. Aumente o volume e tente de novo."); });
                return;
            }
            JSONObject sp = r.optJSONObject("spotify");
            String uri = sp == null ? "" : sp.optString("uri");
            main.post(() -> { if (id == session) found(r.optString("title"), r.optString("artist"), uri); });
            if (sp != null) {
                String art = sp.getJSONObject("album").getJSONArray("images").getJSONObject(0).getString("url");
                try (InputStream in = new URL(art).openStream()) {
                    android.graphics.Bitmap bmp = BitmapFactory.decodeStream(in);
                    main.post(() -> {
                        if (id != session || bmp == null) return;
                        cover.setImageBitmap(bmp);
                        cover.setVisibility(android.view.View.VISIBLE);
                    });
                }
            }
        } catch (Exception e) {
            main.post(() -> { if (id == session && "Procurando…".contentEquals(title.getText()))
                fail("Sem resposta. Confira a internet."); });
        } finally {
            file.delete();
        }
    }

    private static byte[] Files_read(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) { return read(in); }
    }

    private static byte[] read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private void found(String name, String artist, String uri) {
        base(name, artist);
        button("Tocar no Spotify e ver a letra", true, () -> {
            subtitle.setText("Abrindo no Spotify…");
            if (!uri.isEmpty()) { play(uri); return; }
            PlayerEngine.get(this).search(name + " " + artist, (tracks, error) -> {
                if (tracks == null || tracks.isEmpty())
                    subtitle.setText(error != null ? error : "Não achei essa faixa no Spotify.");
                else play(tracks.get(0)[0]);
            });
        });
        button("Ouvir de novo", false, this::record);
    }

    private void play(String uri) {
        PlayerEngine.get(this).playUri(uri, (unused, error) -> {
            if (error != null) { subtitle.setText(error); return; }
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            stopSelf();
        });
    }

    private void fail(String message) {
        release();
        base(message, "");
        button("Tentar de novo", true, this::record);
        button("Trocar token do AudD", false, () -> {
            startActivity(new Intent(this, ListenActivity.class).putExtra("token", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            stopSelf();
        });
    }

    private void release() {
        if (recorder != null) { recorder.release(); recorder = null; }
    }

    @Override public void onDestroy() {
        session++;
        main.removeCallbacksAndMessages(null);
        release();
        if (pulse != null) pulse.cancel();
        if (clip != null) clip.delete();
        if (root != null) getSystemService(WindowManager.class).removeView(root);
        root = null;
        super.onDestroy();
    }
}
