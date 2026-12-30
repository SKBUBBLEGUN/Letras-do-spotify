package com.skbubblegun.letrasspotify;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;

import java.util.List;

/** Leitura dos metadados da faixa publicada pelo player ativo do Android. */
final class DevicePlayback {
    static final class Track {
        final String title;
        final String artist;
        final String app;
        final String packageName;
        final boolean playing;

        Track(String title, String artist, String app, String packageName, boolean playing) {
            this.title = title;
            this.artist = artist;
            this.app = app;
            this.packageName = packageName;
            this.playing = playing;
        }
    }

    private DevicePlayback() { }

    static boolean hasAccess(Context context) {
        String enabled = Settings.Secure.getString(
                context.getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(context.getPackageName());
    }

    static Track current(Context context) {
        if (!hasAccess(context)) return null;
        try {
            MediaSessionManager manager = (MediaSessionManager)
                    context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (manager == null) return null;

            ComponentName listener = new ComponentName(context, PlaybackAccessService.class);
            List<MediaController> controllers = manager.getActiveSessions(listener);
            MediaController chosen = null;
            MediaMetadata chosenMetadata = null;
            boolean chosenPlaying = false;
            int chosenPriority = -1;

            for (MediaController controller : controllers) {
                if (controller == null || context.getPackageName().equals(controller.getPackageName())) continue;
                MediaMetadata metadata = controller.getMetadata();
                if (metadata == null) continue;
                String title = first(
                        metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
                        metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
                if (title.isEmpty()) continue;

                PlaybackState state = controller.getPlaybackState();
                int stateValue = state == null ? PlaybackState.STATE_NONE : state.getState();
                boolean playing = stateValue == PlaybackState.STATE_PLAYING
                        || stateValue == PlaybackState.STATE_BUFFERING;
                int priority = playing ? 2 : (stateValue == PlaybackState.STATE_PAUSED ? 1 : 0);
                if (priority > chosenPriority) {
                    chosen = controller;
                    chosenMetadata = metadata;
                    chosenPlaying = playing;
                    chosenPriority = priority;
                }
                if (priority == 2) break;
            }

            if (chosen == null || chosenMetadata == null) return null;
            String title = first(
                    chosenMetadata.getString(MediaMetadata.METADATA_KEY_TITLE),
                    chosenMetadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
            String artist = first(
                    chosenMetadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    chosenMetadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                    chosenMetadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
            String app = chosen.getPackageName();
            try {
                app = context.getPackageManager().getApplicationLabel(
                        context.getPackageManager().getApplicationInfo(app, 0)).toString();
            } catch (Exception ignored) { }
            return new Track(title, artist, app, chosen.getPackageName(), chosenPlaying);
        } catch (SecurityException ignored) {
            return null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String first(String... values) {
        if (values == null) return "";
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value.trim();
        }
        return "";
    }
}
