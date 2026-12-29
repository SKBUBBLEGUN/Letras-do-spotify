package com.skbubblegun.letrasspotify;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Estado único do player, compartilhado pelo app e pela janela flutuante.
 * Consulta o Spotify, busca letra e capa, e aplica comandos de forma otimista:
 * a interface reage no mesmo instante do toque e a rede confirma depois.
 * Todos os métodos públicos devem ser chamados na thread principal.
 */
final class PlayerEngine {
    static final int LYRICS_NONE = 0, LYRICS_LOADING = 1, LYRICS_READY = 2, LYRICS_MISSING = 3, LYRICS_ERROR = 4;
    static final String PREF = "spotify_native";
    private static final String API = "https://api.spotify.com/v1";
    private static final String USER_AGENT = "LetrasDoSpotify/1.5 (Android)";
    private static final Pattern LRC_STAMP = Pattern.compile("\\[(\\d+):(\\d+(?:[.:]\\d+)?)\\]");

    static final class HttpException extends Exception {
        final int code;
        final long retryAfterMs;
        HttpException(int code, String body, long retryAfterMs) {
            super("HTTP " + code + (body == null || body.isEmpty() ? "" : ": " + body));
            this.code = code;
            this.retryAfterMs = retryAfterMs;
        }
    }

    static final class Lyrics {
        final long[] times;
        final String[] lines;
        final boolean synced;
        Lyrics(long[] times, String[] lines, boolean synced) {
            this.times = times;
            this.lines = lines;
            this.synced = synced;
        }
        int size() { return lines.length; }
    }

    abstract static class Listener {
        void onPlaybackChanged() { }
        void onTrackChanged() { }
        void onArtChanged() { }
        void onLyricsChanged() { }
        void onMessage(String message) { }
        void onAuthLost() { }
    }

    private static final class Snapshot {
        boolean hasItem, playing;
        String id = "", name = "", artist = "", artUrl = "";
        long progress, duration, rtt;
    }

    private static final class Entry {
        final long t;
        final String s;
        Entry(long t, String s) { this.t = t; this.s = s; }
    }

    private static PlayerEngine instance;

    static synchronized PlayerEngine get(Context context) {
        if (instance == null) instance = new PlayerEngine(context.getApplicationContext());
        return instance;
    }

    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pollExec = Executors.newSingleThreadExecutor();
    private final ExecutorService controlExec = Executors.newSingleThreadExecutor();
    private final ExecutorService lyricsExec = Executors.newSingleThreadExecutor();
    private final ExecutorService artExec = Executors.newSingleThreadExecutor();
    private final List<Listener> listeners = new ArrayList<>();
    private final LruCache<String, Lyrics> lyricsCache = new LruCache<>(12);
    private final LruCache<String, Bitmap> artCache = new LruCache<>(6);
    private final Object tokenLock = new Object();

    private boolean hasTrack, playing;
    private String trackId = "", title = "", artist = "", artUrl = "", lastMessage = "";
    private long durationMs, progressMs, progressAt, optimisticUntil;
    private Lyrics lyrics;
    private int lyricsStatus = LYRICS_NONE;
    private long lyricsGen;
    private Bitmap art;
    private int accent = Ui.GREEN;
    private int commandEpoch, burst;

    private final Runnable pollTick = new Runnable() {
        @Override public void run() { poll(); }
    };

    private PlayerEngine(Context context) {
        prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        progressAt = SystemClock.elapsedRealtime();
    }

    // ---------------------------------------------------------------- estado

    boolean isLoggedIn() { return prefs.contains("access"); }
    boolean hasTrack() { return hasTrack; }
    boolean playing() { return playing; }
    String trackId() { return trackId; }
    String title() { return title; }
    String artist() { return artist; }
    long duration() { return durationMs; }
    Lyrics lyrics() { return lyrics; }
    int lyricsStatus() { return lyricsStatus; }
    Bitmap art() { return art; }
    int accent() { return accent; }

    /** Posição estimada agora (extrapola o relógio entre uma consulta e outra). */
    long position() {
        if (!hasTrack) return 0;
        long p = progressMs;
        if (playing) p += SystemClock.elapsedRealtime() - progressAt;
        if (durationMs > 0) p = Math.min(p, durationMs);
        return Math.max(0, p);
    }

    /** Índice da linha atual (com pequena antecipação) ou -1. */
    static int lineAt(Lyrics l, long positionMs) {
        if (l == null || !l.synced || l.times.length == 0) return -1;
        long p = positionMs + 220;
        int lo = 0, hi = l.times.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (l.times[mid] <= p) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    // ------------------------------------------------------------ listeners

    void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
        if (listeners.isEmpty()) main.removeCallbacks(pollTick);
    }

    private List<Listener> snapshot() { return new ArrayList<>(listeners); }
    private void firePlayback() { for (Listener l : snapshot()) l.onPlaybackChanged(); }
    private void fireTrack() { for (Listener l : snapshot()) l.onTrackChanged(); }
    private void fireMessage(String m) { for (Listener l : snapshot()) l.onMessage(m); }

    // ------------------------------------------------------------- consulta

    void refreshNow() {
        main.removeCallbacks(pollTick);
        if (!listeners.isEmpty() && isLoggedIn()) main.post(pollTick);
    }

    private void schedulePoll(long delay) {
        main.removeCallbacks(pollTick);
        if (listeners.isEmpty() || !isLoggedIn()) return;
        main.postDelayed(pollTick, delay);
    }

    private void poll() {
        if (listeners.isEmpty() || !isLoggedIn()) return;
        final int epoch = commandEpoch;
        pollExec.execute(() -> {
            Snapshot snap = null;
            HttpException http = null;
            Exception other = null;
            try {
                long t0 = SystemClock.elapsedRealtime();
                String raw = spotify("/me/player?additional_types=episode", "GET", null);
                long rtt = SystemClock.elapsedRealtime() - t0;
                snap = parseSnapshot(raw, rtt);
            } catch (HttpException e) {
                http = e;
            } catch (Exception e) {
                other = e;
            }
            final Snapshot fs = snap;
            final HttpException fh = http;
            final Exception fo = other;
            main.post(() -> onPollResult(epoch, fs, fh, fo));
        });
    }

    private static String str(JSONObject j, String key) {
        return j.isNull(key) ? "" : j.optString(key, "");
    }

    private static String pickImage(JSONArray images) {
        if (images == null) return "";
        String best = "", largest = "";
        int bestW = Integer.MAX_VALUE, largestW = -1;
        for (int i = 0; i < images.length(); i++) {
            JSONObject im = images.optJSONObject(i);
            if (im == null) continue;
            String u = str(im, "url");
            int w = im.optInt("width", 0);
            if (u.isEmpty()) continue;
            if (w >= 250 && w < bestW) {
                bestW = w;
                best = u;
            }
            if (w > largestW) {
                largestW = w;
                largest = u;
            }
        }
        return best.isEmpty() ? largest : best;
    }

    private static Snapshot parseSnapshot(String raw, long rtt) throws Exception {
        Snapshot s = new Snapshot();
        s.rtt = rtt;
        if (raw == null || raw.trim().isEmpty()) return s;
        JSONObject data = new JSONObject(raw);
        JSONObject item = data.optJSONObject("item");
        if (item == null) return s;
        s.hasItem = true;
        s.name = str(item, "name");
        if (s.name.isEmpty()) s.name = "Música";
        JSONArray artists = item.optJSONArray("artists");
        JSONObject show = item.optJSONObject("show");
        StringBuilder by = new StringBuilder();
        if (artists != null) {
            for (int i = 0; i < artists.length(); i++) {
                JSONObject a = artists.optJSONObject(i);
                if (a == null) continue;
                if (by.length() > 0) by.append(", ");
                by.append(str(a, "name"));
            }
        } else if (show != null) {
            by.append(str(show, "publisher"));
        }
        s.artist = by.toString();
        s.id = str(item, "id");
        if (s.id.isEmpty()) s.id = s.name + "|" + s.artist;
        JSONObject album = item.optJSONObject("album");
        JSONArray images = album != null ? album.optJSONArray("images") : item.optJSONArray("images");
        if ((images == null || images.length() == 0) && show != null) images = show.optJSONArray("images");
        s.artUrl = pickImage(images);
        s.progress = data.optLong("progress_ms", 0);
        s.duration = item.optLong("duration_ms", 0);
        s.playing = data.optBoolean("is_playing", false);
        return s;
    }

    private void onPollResult(int epoch, Snapshot s, HttpException http, Exception other) {
        long delay = 4000;
        if (http != null) {
            if (http.code == 401) {
                handleAuthLost();
                return;
            }
            if (http.code == 429) {
                delay = Math.max(8000, http.retryAfterMs);
            } else if (http.code == 403) {
                String detail = http.getMessage() == null ? "" : http.getMessage();
                if (detail.length() > 160) detail = detail.substring(0, 160);
                emitOnce("O Spotify recusou o acesso (403). Verifique as permissões do app.\n" + detail);
                delay = 8000;
            } else {
                delay = 6000;
            }
            schedulePoll(delay);
            return;
        }
        if (other != null) {
            schedulePoll(6000);
            return;
        }
        lastMessage = "";
        if (epoch != commandEpoch) {
            schedulePoll(250);
            return;
        }
        boolean changed = applySnapshot(s);
        if (playing && durationMs > 0) {
            long remaining = durationMs - position();
            if (remaining < 4000) delay = Math.max(500, remaining + 400);
        }
        if (changed) {
            burst = 0;
        } else if (burst > 0) {
            burst--;
            delay = Math.min(delay, 700);
        }
        schedulePoll(delay);
    }

    private void emitOnce(String message) {
        if (message.equals(lastMessage)) return;
        lastMessage = message;
        fireMessage(message);
    }

    /** Aplica o retorno do Spotify. Devolve true quando a música mudou. */
    private boolean applySnapshot(Snapshot s) {
        long now = SystemClock.elapsedRealtime();
        if (!s.hasItem) {
            if (hasTrack) {
                resetTrack();
                fireTrack();
                firePlayback();
                return true;
            }
            return false;
        }
        boolean changed = !s.id.equals(trackId);
        boolean wasPlaying = playing;
        long estimate = position();
        hasTrack = true;
        durationMs = s.duration;
        if (changed) {
            trackId = s.id;
            title = s.name;
            artist = s.artist;
            artUrl = s.artUrl;
            playing = s.playing;
            progressMs = s.progress;
            progressAt = now - s.rtt / 2;
            beginTrack();
            fireTrack();
            firePlayback();
            return true;
        }
        if (now >= optimisticUntil) {
            playing = s.playing;
            long reported = s.progress + s.rtt / 2;
            // evita "tremida": se a estimativa local já está quase certa, mantém
            if (!(wasPlaying && playing && Math.abs(reported - estimate) < 250)) {
                progressMs = s.progress;
                progressAt = now - s.rtt / 2;
            }
        }
        firePlayback();
        return false;
    }

    private void resetTrack() {
        hasTrack = false;
        playing = false;
        progressMs = 0;
        durationMs = 0;
        progressAt = SystemClock.elapsedRealtime();
        trackId = "";
        title = "";
        artist = "";
        artUrl = "";
        art = null;
        lyrics = null;
        lyricsStatus = LYRICS_NONE;
        lyricsGen++;
    }

    private void beginTrack() {
        lyricsGen++;
        Lyrics cached = lyricsCache.get(trackId);
        if (cached != null) {
            lyrics = cached;
            lyricsStatus = LYRICS_READY;
        } else {
            lyrics = null;
            lyricsStatus = LYRICS_LOADING;
            fetchLyrics(trackId, title, artist, durationMs);
        }
        Bitmap cachedArt = artUrl.isEmpty() ? null : artCache.get(artUrl);
        if (cachedArt != null) {
            art = cachedArt;
            accent = pickAccent(cachedArt);
        } else {
            art = null;
            if (artUrl.isEmpty()) accent = Ui.GREEN;
            else fetchArt(artUrl, trackId);
        }
    }

    // --------------------------------------------------------------- sessão

    void logout() {
        prefs.edit().remove("access").remove("refresh").remove("expires").apply();
        main.removeCallbacks(pollTick);
        commandEpoch++;
        resetTrack();
    }

    private void handleAuthLost() {
        logout();
        fireTrack();
        firePlayback();
        for (Listener l : snapshot()) l.onAuthLost();
    }

    void saveToken(JSONObject j) throws Exception {
        long expires = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000L - 30000;
        SharedPreferences.Editor e = prefs.edit()
                .putString("access", j.getString("access_token")).putLong("expires", expires);
        if (j.has("refresh_token")) e.putString("refresh", j.getString("refresh_token"));
        e.apply();
    }

    private String accessToken() throws Exception {
        synchronized (tokenLock) {
            if (System.currentTimeMillis() < prefs.getLong("expires", 0)) {
                String t = prefs.getString("access", null);
                if (t != null) return t;
            }
            String refresh = prefs.getString("refresh", null);
            if (refresh == null) throw new HttpException(401, "sem sessão", 0);
            try {
                String resp = request("https://accounts.spotify.com/api/token", "POST",
                        form("grant_type", "refresh_token", "refresh_token", refresh,
                                "client_id", prefs.getString("client_id", "")),
                        "application/x-www-form-urlencoded", null);
                saveToken(new JSONObject(resp));
            } catch (HttpException e) {
                if (e.code == 400 || e.code == 401) throw new HttpException(401, "sessão expirada", 0);
                throw e;
            }
            return prefs.getString("access", null);
        }
    }

    private String spotify(String path, String method, String body) throws Exception {
        return request(API + path, method, body, "application/json", accessToken());
    }

    // ------------------------------------------------------------- busca

    interface Result { void done(List<String[]> tracks, String error); }

    /** Cada item: {uri, título, artista}. */
    void search(final String q, final Result cb) {
        controlExec.execute(() -> {
            List<String[]> out = new ArrayList<>();
            String error = null;
            try {
                org.json.JSONArray items = new JSONObject(spotify("/search?type=track&limit=8&q="
                        + enc(q), "GET", null)).getJSONObject("tracks").getJSONArray("items");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject t = items.getJSONObject(i);
                    out.add(new String[]{t.getString("uri"), t.getString("name"),
                            t.getJSONArray("artists").getJSONObject(0).getString("name")});
                }
            } catch (Exception e) {
                error = "Não foi possível pesquisar no Spotify.";
            }
            final String err = error;
            main.post(() -> cb.done(out, err));
        });
    }

    void playUri(final String uri, final Result cb) {
        controlExec.execute(() -> {
            String error = null;
            try {
                String body = new JSONObject().put("uris", new org.json.JSONArray().put(uri)).toString();
                try {
                    spotify("/me/player/play", "PUT", body);
                } catch (HttpException e) {
                    if (e.code != 404) throw e;
                    String id = new JSONObject(spotify("/me/player/devices", "GET", null))
                            .getJSONArray("devices").getJSONObject(0).getString("id");
                    spotify("/me/player/play?device_id=" + enc(id), "PUT", body);
                }
            } catch (Exception e) {
                error = "Não consegui tocar. Abra o Spotify uma vez e confira se a conta é Premium.";
            }
            final String err = error;
            main.post(() -> { schedulePoll(400); cb.done(null, err); });
        });
    }

    // ------------------------------------------------------------- comandos

    void togglePlay() {
        if (!hasTrack) {
            send("/me/player/play", "PUT");
            return;
        }
        boolean target = !playing;
        long now = SystemClock.elapsedRealtime();
        progressMs = position();
        progressAt = now;
        playing = target;
        commandEpoch++;
        optimisticUntil = now + 1800;
        burst = 1;
        firePlayback();
        send(target ? "/me/player/play" : "/me/player/pause", "PUT");
    }

    void skip(boolean forward) {
        if (hasTrack) {
            progressMs = 0;
            progressAt = SystemClock.elapsedRealtime();
            optimisticUntil = 0;
            firePlayback();
        }
        commandEpoch++;
        burst = 3;
        send(forward ? "/me/player/next" : "/me/player/previous", "POST");
    }

    void seekTo(long ms) {
        if (!hasTrack) return;
        long target = Math.max(0, durationMs > 0 ? Math.min(ms, durationMs) : ms);
        progressMs = target;
        progressAt = SystemClock.elapsedRealtime();
        commandEpoch++;
        burst = 1;
        firePlayback();
        send("/me/player/seek?position_ms=" + target, "PUT");
    }

    private void send(final String path, final String method) {
        final boolean isSkip = path.contains("/next") || path.contains("/previous");
        controlExec.execute(() -> {
            try {
                spotify(path, method, null);
                main.post(() -> schedulePoll(isSkip ? 350 : 450));
            } catch (Exception e) {
                final boolean authLost = e instanceof HttpException && ((HttpException) e).code == 401;
                final String msg = controlError(e);
                main.post(() -> {
                    if (authLost) {
                        handleAuthLost();
                        return;
                    }
                    commandEpoch++;
                    optimisticUntil = 0;
                    burst = 0;
                    fireMessage(msg);
                    schedulePoll(0);
                });
            }
        });
    }

    private static String controlError(Exception e) {
        if (e instanceof HttpException) {
            int c = ((HttpException) e).code;
            if (c == 401) return "Sessão expirada. Conecte novamente.";
            if (c == 403) return "Este controle pode exigir Spotify Premium.";
            if (c == 404) return "Nenhum dispositivo Spotify ativo. Abra o Spotify e toque uma música.";
            if (c == 429) return "Muitos comandos seguidos. Aguarde um instante.";
        }
        return "Falha no controle: " + (e.getMessage() == null ? "sem conexão" : e.getMessage());
    }

    // --------------------------------------------------------------- letras

    private void fetchLyrics(final String id, final String name, final String by, final long dur) {
        final long gen = lyricsGen;
        lyricsExec.execute(() -> {
            Lyrics result = null;
            int status;
            try {
                result = lookupLyrics(name, by, dur);
                status = result == null ? LYRICS_MISSING : LYRICS_READY;
            } catch (Exception e) {
                status = LYRICS_ERROR;
            }
            final Lyrics fr = result;
            final int fs = status;
            main.post(() -> {
                if (gen != lyricsGen) return; // a música já mudou
                lyrics = fr;
                lyricsStatus = fs;
                if (fr != null) lyricsCache.put(id, fr);
                for (Listener l : snapshot()) l.onLyricsChanged();
            });
        });
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    private static Lyrics lookupLyrics(String name, String by, long dur) throws Exception {
        try {
            String raw = request("https://lrclib.net/api/get?track_name=" + enc(name) + "&artist_name=" + enc(by)
                    + "&album_name=" + enc("") + "&duration=" + (dur / 1000), "GET", null, null, null);
            Lyrics l = fromJson(new JSONObject(raw));
            if (l != null) return l;
        } catch (Exception ignored) {
            // cai para a busca
        }
        String raw = request("https://lrclib.net/api/search?q=" + enc(name + " " + by), "GET", null, null, null);
        JSONArray arr = new JSONArray(raw);
        JSONObject pick = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject x = arr.getJSONObject(i);
            if (Math.abs(x.optLong("duration") - dur / 1000) <= 15 && !str(x, "syncedLyrics").isEmpty()) {
                pick = x;
                break;
            }
        }
        if (pick == null && arr.length() > 0) pick = arr.getJSONObject(0);
        return pick == null ? null : fromJson(pick);
    }

    private static Lyrics fromJson(JSONObject j) {
        String synced = str(j, "syncedLyrics"), plain = str(j, "plainLyrics");
        if (!synced.isEmpty()) {
            Lyrics l = parse(synced, true);
            if (l.size() > 0) return l;
        }
        if (!plain.isEmpty()) {
            Lyrics l = parse(plain, false);
            if (l.size() > 0) return l;
        }
        if (j.optBoolean("instrumental", false)) {
            return new Lyrics(new long[]{0}, new String[]{"♪ Instrumental ♪"}, false);
        }
        return null;
    }

    private static Lyrics parse(String raw, boolean synced) {
        List<Entry> list = new ArrayList<>();
        String[] rows = raw.split("\\r?\\n");
        if (synced) {
            for (String row : rows) {
                Matcher m = LRC_STAMP.matcher(row);
                List<Long> stamps = new ArrayList<>();
                int end = 0;
                while (m.find()) {
                    double sec = Double.parseDouble(m.group(2).replace(':', '.'));
                    stamps.add((long) (Integer.parseInt(m.group(1)) * 60000L + sec * 1000));
                    end = m.end();
                }
                if (stamps.isEmpty()) continue;
                String text = row.substring(Math.min(end, row.length())).trim();
                for (Long t : stamps) list.add(new Entry(t, text));
            }
            Collections.sort(list, (a, b) -> Long.compare(a.t, b.t));
        } else {
            for (String row : rows) list.add(new Entry(0L, row.trim()));
            while (!list.isEmpty() && list.get(0).s.isEmpty()) list.remove(0);
            while (!list.isEmpty() && list.get(list.size() - 1).s.isEmpty()) list.remove(list.size() - 1);
        }
        long[] times = new long[list.size()];
        String[] lines = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            times[i] = list.get(i).t;
            lines[i] = list.get(i).s;
        }
        return new Lyrics(times, lines, synced);
    }

    // ----------------------------------------------------------------- capa

    private void fetchArt(final String url, final String forTrack) {
        artExec.execute(() -> {
            Bitmap bmp = null;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", USER_AGENT);
                if (c.getResponseCode() == 200) {
                    InputStream in = c.getInputStream();
                    try {
                        bmp = BitmapFactory.decodeStream(in);
                    } finally {
                        in.close();
                    }
                }
            } catch (Exception ignored) {
                // sem capa: o vinil usa a cor de destaque
            } finally {
                if (c != null) c.disconnect();
            }
            if (bmp == null) return;
            final Bitmap fb = bmp;
            final int acc = pickAccent(fb);
            main.post(() -> {
                artCache.put(url, fb);
                if (!forTrack.equals(trackId)) return;
                art = fb;
                accent = acc;
                for (Listener l : snapshot()) l.onArtChanged();
            });
        });
    }

    /** Cor viva dominante da capa (ou um cinza azulado quando a capa é neutra). */
    static int pickAccent(Bitmap b) {
        if (b == null) return Ui.GREEN;
        Bitmap s = Bitmap.createScaledBitmap(b, 16, 16, true);
        float[] hsv = new float[3];
        float best = -1f, bestSat = 0f;
        int bestColor = Ui.GREEN;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int c = s.getPixel(x, y);
                Color.colorToHSV(c, hsv);
                float score = hsv[1] * (0.35f + hsv[2]);
                if (hsv[2] < 0.2f) score *= 0.2f;
                if (score > best) {
                    best = score;
                    bestSat = hsv[1];
                    bestColor = c;
                }
            }
        }
        if (s != b) s.recycle();
        if (bestSat < 0.15f) return Color.rgb(78, 82, 96);
        Color.colorToHSV(bestColor, hsv);
        hsv[1] = Math.max(hsv[1], 0.45f);
        hsv[2] = Math.min(Math.max(hsv[2], 0.55f), 0.95f);
        return Color.HSVToColor(hsv);
    }

    // ------------------------------------------------------------------ rede

    static String form(String... pairs) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (b.length() > 0) b.append('&');
            b.append(URLEncoder.encode(pairs[i], "UTF-8")).append('=').append(URLEncoder.encode(pairs[i + 1], "UTF-8"));
        }
        return b.toString();
    }

    static String request(String address, String method, String body, String contentType, String bearer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(10000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", USER_AGENT);
            if (contentType != null) c.setRequestProperty("Content-Type", contentType);
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
            if (body != null) {
                c.setDoOutput(true);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes("UTF-8"));
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
            StringBuilder result = new StringBuilder();
            if (in != null) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
                    String line;
                    while ((line = r.readLine()) != null) result.append(line);
                }
            }
            if (code < 200 || code >= 400) {
                long retry = 0;
                String h = c.getHeaderField("Retry-After");
                if (h != null) {
                    try {
                        retry = Long.parseLong(h.trim()) * 1000L;
                    } catch (NumberFormatException ignored) {
                        retry = 0;
                    }
                }
                throw new HttpException(code, result.toString(), retry);
            }
            return result.toString();
        } finally {
            c.disconnect();
        }
    }
}
