package com.tubify.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;

/**
 * The media player notification: title, channel, artwork and previous /
 * play-pause / next, driven by a MediaSession, shown in the shade and on the
 * lock screen while a video plays. The engine side (GeckoView media session
 * delegate in Full, an injected page script in Lite) only fills in the state
 * here and supplies the Ctl that carries the button taps back to the page.
 */
final class MediaNotif {
    interface Ctl {
        void play();
        void pause();
        void next();
        void prev();
    }

    static final int NID = 7;
    static final String CHANNEL = "playback";

    static volatile Ctl ctl;
    static volatile boolean active, playing, hasNext, hasPrev;
    /** True while the app is in the background with Background playback on. */
    static volatile boolean bgMode;
    static volatile String title = "", artist = "", artUrl = "";
    static volatile Bitmap art;
    static volatile long position = -1, duration = -1;

    private static MediaSession session;

    private MediaNotif() {}

    static void setArt(final Context c, final String url) {
        if (url == null || url.equals(artUrl)) return;
        artUrl = url;
        art = null;
        if (!url.startsWith("https://")) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(8000);
                h.setReadTimeout(8000);
                InputStream in = h.getInputStream();
                Bitmap b = BitmapFactory.decodeStream(in);
                in.close();
                if (b == null || !url.equals(artUrl)) return;
                if (b.getWidth() > 512) {
                    b = Bitmap.createScaledBitmap(b, 512, Math.max(1, b.getHeight() * 512 / b.getWidth()), true);
                }
                art = b;
                new Handler(Looper.getMainLooper()).post(() -> sync(app));
            } catch (Exception ignored) {
            }
        }).start();
    }

    /** Starts, refreshes or removes the notification to match the current state. */
    static void sync(Context c) {
        Context app = c.getApplicationContext();
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        if (active) {
            if (PlaybackService.running) {
                try {
                    nm.notify(NID, build(app));
                } catch (Exception ignored) {
                }
            } else if (!PlaybackService.starting) {
                PlaybackService.starting = true;
                try {
                    app.startForegroundService(new Intent(app, PlaybackService.class));
                } catch (Exception e) {
                    PlaybackService.starting = false;
                    ErrLog.log("media", "service start failed: " + e);
                }
            }
        } else {
            if (session != null) session.setActive(false);
            if (PlaybackService.starting) {
                // A start is in flight: the service must call startForeground first (Android
                // crashes the app otherwise). It stops itself afterwards when nothing plays.
                return;
            }
            if (bgMode) {
                if (PlaybackService.running) nm.notify(NID, build(app));
            } else {
                app.stopService(new Intent(app, PlaybackService.class));
            }
        }
    }

    private static MediaSession ensure(Context c) {
        if (session == null) {
            session = new MediaSession(c, "Tubify");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { android.util.Log.i("QA_MEDIA", "cb play"); Ctl x = ctl; if (x != null) x.play(); }
                @Override public void onPause() { android.util.Log.i("QA_MEDIA", "cb pause"); Ctl x = ctl; if (x != null) x.pause(); }
                @Override public void onSkipToNext() { Ctl x = ctl; if (x != null) x.next(); }
                @Override public void onSkipToPrevious() { Ctl x = ctl; if (x != null) x.prev(); }
            });
        }
        return session;
    }

    /** QA only: fires the same PendingIntent a notification button tap would. */
    static void qaAction(Context c, String which) {
        int code = which.equals("PREV") ? 21 : which.equals("NEXT") ? 23 : 22;
        try { act(c, c.getPackageName() + ".MEDIA_" + which, code).send(); } catch (Exception e) { android.util.Log.i("QA_MEDIA", "send failed " + e); }
    }

    private static PendingIntent act(Context c, String a, int code) {
        Intent i = new Intent(c, MediaActionReceiver.class).setAction(a).setPackage(c.getPackageName());
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static Notification.Action action(Context c, int res, String label, String a, int code) {
        return new Notification.Action.Builder(Icon.createWithResource(c, res), label, act(c, a, code)).build();
    }

    static Notification build(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Background playback",
                NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE);
        if (!active) {
            return new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle("Tubify Lite")
                    .setContentText("Playing in the background. Tap to open.")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .build();
        }
        MediaSession s = ensure(c);
        MediaMetadata.Builder md = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist);
        if (art != null) md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
        if (duration > 0) md.putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
        s.setMetadata(md.build());
        long acts = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE;
        if (hasNext) acts |= PlaybackState.ACTION_SKIP_TO_NEXT;
        if (hasPrev) acts |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        s.setPlaybackState(new PlaybackState.Builder()
                .setActions(acts)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        position >= 0 ? position : PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build());
        s.setActive(true);

        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(title.isEmpty() ? "Tubify Lite" : title)
                .setContentText(artist)
                .setContentIntent(pi)
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (art != null) b.setLargeIcon(art);
        ArrayList<Integer> compact = new ArrayList<>();
        int idx = 0;
        if (hasPrev) {
            b.addAction(action(c, android.R.drawable.ic_media_previous, "Previous", "com.tubify.lite.MEDIA_" + "PREV", 21));
            compact.add(idx++);
        }
        if (playing) {
            b.addAction(action(c, android.R.drawable.ic_media_pause, "Pause", "com.tubify.lite.MEDIA_" + "TOGGLE", 22));
        } else {
            b.addAction(action(c, android.R.drawable.ic_media_play, "Play", "com.tubify.lite.MEDIA_" + "TOGGLE", 22));
        }
        compact.add(idx++);
        if (hasNext) {
            b.addAction(action(c, android.R.drawable.ic_media_next, "Next", "com.tubify.lite.MEDIA_" + "NEXT", 23));
            compact.add(idx++);
        }
        int[] ci = new int[compact.size()];
        for (int k = 0; k < ci.length; k++) ci[k] = compact.get(k);
        b.setStyle(new Notification.MediaStyle().setMediaSession(s.getSessionToken()).setShowActionsInCompactView(ci));
        return b.build();
    }
}
