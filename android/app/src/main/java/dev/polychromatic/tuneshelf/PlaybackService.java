package dev.polychromatic.tuneshelf;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import androidx.media3.session.MediaSessionService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class PlaybackService extends MediaSessionService {
    public static PlaybackService instance;
    public ExoPlayer player;
    private MediaSession session;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable sleepRunnable;

    static final String ACTION_RESTORE = "dev.polychromatic.tuneshelf.RESTORE";
    static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "playback";

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(), true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, player)
                .setSessionActivity(pi)
                .setCallback(new MediaSession.Callback() {
                    @Override
                    public ListenableFuture<SessionResult> onCustomCommand(
                            MediaSession session, MediaSession.ControllerInfo controller,
                            SessionCommand customCommand, android.os.Bundle args) {
                        if ("SHUFFLE".equals(customCommand.customAction)) {
                            if (player != null) {
                                player.setShuffleModeEnabled(!player.getShuffleModeEnabled());
                                updateNotification();
                            }
                            return com.google.common.util.concurrent.Futures.immediateFuture(
                                    new SessionResult(SessionResult.RESULT_SUCCESS));
                        }
                        if ("FAV".equals(customCommand.customAction)) {
                            Intent i = new Intent(PlaybackService.this, TuneShelfWidget.class)
                                    .setAction(TuneShelfWidget.ACTION_FAV);
                            sendBroadcast(i);
                        }
                        return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
                    }
                })
                .build();
        addSession(session);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) { onPlayerEvent(); }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                if (!isPlaying) {
                    savePlaybackState();
                    // Media3 drops foreground state on pause, which lets
                    // Android remove the notification. Re-assert it.
                    handler.postDelayed(() -> {
                        try {
                            Notification n = buildNotification();
                            if (Build.VERSION.SDK_INT >= 29) {
                                startForeground(NOTIFICATION_ID, n,
                                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                            } else {
                                startForeground(NOTIFICATION_ID, n);
                            }
                        } catch (Exception ignored) { }
                    }, 300);
                }
                onPlayerEvent();
            }
            @Override public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
                savePlaybackState();
                refreshCurrentArtwork();
                onPlayerEvent();
            }
            @Override public void onShuffleModeEnabledChanged(boolean enabled) { onPlayerEvent(); }
            @Override public void onRepeatModeChanged(int mode) { onPlayerEvent(); }
        });
    }

    /** Give the current item full-res artworkData so system media UI stays sharp. */
    private void refreshCurrentArtwork() {
        try {
            if (player == null) return;
            MediaItem item = player.getCurrentMediaItem();
            if (item == null || item.mediaMetadata.artworkData != null) return;
            final int idx = player.getCurrentMediaItemIndex();
            final String id = item.mediaId;
            final Uri uri = item.mediaMetadata.artworkUri;
            if (uri == null) return;
            new Thread(() -> {
                Bitmap bmp = null;
                try {
                    android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
                    mmr.setDataSource(this, uri);
                    byte[] pic = mmr.getEmbeddedPicture();
                    mmr.release();
                    if (pic != null) bmp = BitmapFactory.decodeByteArray(pic, 0, pic.length);
                } catch (Exception ignored) { }
                if (bmp == null) return;
                int max = Math.max(bmp.getWidth(), bmp.getHeight());
                if (max > 1024) {
                    float s = 1024f / max;
                    bmp = Bitmap.createScaledBitmap(bmp,
                            Math.round(bmp.getWidth() * s), Math.round(bmp.getHeight() * s), true);
                }
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos);
                final byte[] bytes = bos.toByteArray();
                handler.post(() -> {
                    try {
                        if (player == null || idx >= player.getMediaItemCount()) return;
                        MediaItem cur = player.getMediaItemAt(idx);
                        if (!cur.mediaId.equals(id)) return;
                        MediaMetadata md = cur.mediaMetadata.buildUpon()
                                .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                                .build();
                        player.replaceMediaItem(idx, cur.buildUpon().setMediaMetadata(md).build());
                        lastArt = null; lastArtId = "";
                        updateNotification();
                    } catch (Exception ignored) { }
                });
            }).start();
        } catch (Exception ignored) { }
    }

    private void onPlayerEvent() {
        MusicPlugin.emitState();
        TuneShelfWidget.refreshFromPlayer(this);
        updateNotification();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(TuneShelfWidget.PREFS, Context.MODE_PRIVATE);
    }

    /** Persist where playback is, so the widget can cold-start the queue later. */
    private void savePlaybackState() {
        try {
            if (player == null || player.getMediaItemCount() == 0) return;
            prefs().edit()
                    .putInt("curIndex", player.getCurrentMediaItemIndex())
                    .putLong("position", Math.max(0, player.getCurrentPosition()))
                    .apply();
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Satisfy startForegroundService() immediately with our own media
        // notification (placeholder state if nothing is loaded yet); the same
        // builder re-posts it with artwork/controls as playback changes.
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
        if (intent != null && ACTION_RESTORE.equals(intent.getAction())) {
            handleRestore(intent);
        }
        return super.onStartCommand(intent, flags, startId);
    }

    /**
     * Widget/notification tap while the app process was dead (or the player
     * empty): rebuild the last queue from SharedPreferences and play, instead
     * of opening the app. If items are already loaded, act on them directly.
     */
    private void handleRestore(Intent intent) {
        if (player == null) return;
        String action = intent.getStringExtra("restoreAction");
        if (action == null) action = TuneShelfWidget.ACTION_TOGGLE;
        int offset = intent.getIntExtra("offset", 0);
        int index = intent.getIntExtra("index", -1);

        if (player.getMediaItemCount() > 0) {
            applyAction(action, offset, index);
            updateNotification();
            return;
        }

        SharedPreferences sp = prefs();
        String queueJson = sp.getString("queueJson", null);
        List<MediaItem> items = new ArrayList<>();
        if (queueJson != null) {
            try {
                JSONArray arr = new JSONArray(queueJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject t = arr.optJSONObject(i);
                    if (t == null) continue;
                    String uri = t.optString("uri", "");
                    if (uri.isEmpty()) continue;
                    MediaMetadata.Builder meta = new MediaMetadata.Builder()
                            .setTitle(t.optString("title"))
                            .setArtist(t.optString("artist"))
                            .setAlbumTitle(t.optString("album"));
                    meta.setArtworkUri(Uri.parse(uri));
                    items.add(new MediaItem.Builder()
                            .setMediaId(t.optString("id"))
                            .setUri(uri)
                            .setMediaMetadata(meta.build())
                            .build());
                }
            } catch (Exception ignored) { }
        }
        if (items.isEmpty()) {
            // Nothing was ever played from the app, so there is no queue to
            // restore. Don't sit in the foreground with a placeholder.
            stopForeground(true);
            stopSelf();
            return;
        }

        int cur = sp.getInt("curIndex", 0);
        int target = cur;
        long position = 0;
        switch (action) {
            case TuneShelfWidget.ACTION_JUMP:
                target = index >= 0 ? index : cur + offset;
                if (target == cur) position = sp.getLong("position", 0);
                break;
            case TuneShelfWidget.ACTION_NEXT:
                target = cur + 1;
                break;
            case TuneShelfWidget.ACTION_PREV:
                target = cur - 1;
                break;
            case TuneShelfWidget.ACTION_SHUFFLE:
                player.setShuffleModeEnabled(true);
                position = sp.getLong("position", 0);
                break;
            case TuneShelfWidget.ACTION_REPEAT:
                player.setRepeatMode((sp.getInt("repeat", 0) + 1) % 3);
                position = sp.getLong("position", 0);
                break;
            default: // ACTION_TOGGLE
                position = sp.getLong("position", 0);
                break;
        }
        target = Math.max(0, Math.min(target, items.size() - 1));
        if (action.equals(TuneShelfWidget.ACTION_TOGGLE)
                || action.equals(TuneShelfWidget.ACTION_JUMP)) {
            // Keep the shuffle/repeat modes the widget last showed.
            player.setShuffleModeEnabled(sp.getBoolean("shuffle", false));
            player.setRepeatMode(sp.getInt("repeat", 0));
        }
        player.setMediaItems(items, target, Math.max(0, position));
        player.prepare();
        player.play();
        sp.edit().putInt("curIndex", target).apply();
        refreshCurrentArtwork();
        updateNotification();
    }

    private void applyAction(String action, int offset, int index) {
        switch (action) {
            case TuneShelfWidget.ACTION_NEXT:
                player.seekToNextMediaItem();
                break;
            case TuneShelfWidget.ACTION_PREV:
                if (player.getCurrentPosition() > 3000) player.seekTo(0);
                else player.seekToPreviousMediaItem();
                break;
            case TuneShelfWidget.ACTION_SHUFFLE:
                player.setShuffleModeEnabled(!player.getShuffleModeEnabled());
                break;
            case TuneShelfWidget.ACTION_REPEAT:
                player.setRepeatMode((player.getRepeatMode() + 1) % 3);
                break;
            case TuneShelfWidget.ACTION_JUMP: {
                int target = index >= 0 ? index : prefs().getInt("curIndex", player.getCurrentMediaItemIndex()) + offset;
                if (target >= 0 && target < player.getMediaItemCount()) {
                    player.seekTo(target, 0);
                    player.play();
                }
                break;
            }
            default: // ACTION_TOGGLE
                if (player.isPlaying()) player.pause(); else player.play();
                break;
        }
        MusicPlugin.emitState();
        TuneShelfWidget.refreshFromPlayer(this);
    }

    // ---- Own media notification (Media3's never appeared on device) ----

    public void updateNotification() {
        try {
            if (session != null && player != null && player.getCurrentMediaItem() != null) {
                boolean fav = false;
                try {
                    org.json.JSONArray favIds = new org.json.JSONArray(prefs().getString("favIds", "[]"));
                    for (int i = 0; i < favIds.length(); i++) {
                        if (player.getCurrentMediaItem().mediaId.equals(favIds.optString(i))) { fav = true; break; }
                    }
                } catch (Exception ignored) { }
                CommandButton favBtn = new CommandButton.Builder()
                        .setSessionCommand(new SessionCommand("FAV", android.os.Bundle.EMPTY))
                        .setIconResId(fav ? R.drawable.ic_widget_fav : R.drawable.ic_widget_fav_outline)
                        .setDisplayName(fav ? "Remove favourite" : "Add favourite")
                        .build();
                CommandButton shuffleBtn = new CommandButton.Builder()
                        .setSessionCommand(new SessionCommand("SHUFFLE", android.os.Bundle.EMPTY))
                        .setIconResId(R.drawable.ic_widget_shuffle)
                        .setDisplayName("Shuffle")
                        .build();
                session.setCustomLayout(java.util.Arrays.asList(shuffleBtn, favBtn));
            }
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification());
        } catch (Exception ignored) { }
    }

    private PendingIntent widgetAction(String action, int requestCode) {
        Intent i = new Intent(this, TuneShelfWidget.class).setAction(action);
        return PendingIntent.getBroadcast(this, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW));
        }

        boolean playing = player != null && player.isPlaying();
        String title = "TuneShelf";
        String artist = "";
        Bitmap art = null;
        MediaItem item = player != null ? player.getCurrentMediaItem() : null;
        if (item != null) {
            MediaMetadata md = item.mediaMetadata;
            if (md.title != null && md.title.length() > 0) title = md.title.toString();
            if (md.artist != null) artist = md.artist.toString();
            art = loadArtwork(md);
        } else {
            // Cold start / placeholder: show the last track the widget saved.
            SharedPreferences sp = prefs();
            String savedTitle = sp.getString("title", null);
            if (savedTitle != null && !savedTitle.isEmpty()) {
                title = savedTitle;
                artist = sp.getString("artist", "");
            }
            try {
                File f = new File(getFilesDir(), "widget_art.png");
                if (f.exists()) art = BitmapFactory.decodeFile(f.getAbsolutePath());
            } catch (Exception ignored) { }
        }

        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle(title)
                .setContentText(artist)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(openPi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(true)
                .setAutoCancel(false);
        if (art != null) b.setLargeIcon(art);
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                "Previous", widgetAction(TuneShelfWidget.ACTION_PREV, 21)).build());
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, playing
                        ? android.R.drawable.ic_media_pause
                        : android.R.drawable.ic_media_play),
                playing ? "Pause" : "Play",
                widgetAction(TuneShelfWidget.ACTION_TOGGLE, 22)).build());
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_media_next),
                "Next", widgetAction(TuneShelfWidget.ACTION_NEXT, 23)).build());
        boolean fav = false;
        if (item != null) {
            try {
                org.json.JSONArray favIds = new org.json.JSONArray(prefs().getString("favIds", "[]"));
                for (int i = 0; i < favIds.length(); i++) {
                    if (item.mediaId.equals(favIds.optString(i))) { fav = true; break; }
                }
            } catch (Exception ignored) { }
        }
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, fav ? R.drawable.ic_widget_fav : R.drawable.ic_widget_fav_outline),
                fav ? "Remove favourite" : "Add favourite",
                widgetAction(TuneShelfWidget.ACTION_FAV, 24)).build());
        if (session != null) {
            b.setStyle(new Notification.MediaStyle()
                    .setMediaSession(session.getPlatformToken())
                    .setShowActionsInCompactView(0, 1, 2, 3));
        }
        return b.build();
    }

    private Bitmap lastArt;
    private String lastArtId = "";

    private Bitmap loadArtwork(MediaMetadata md) {
        try {
            String id = player != null && player.getCurrentMediaItem() != null
                    ? player.getCurrentMediaItem().mediaId : "";
            if (lastArt != null && id.equals(lastArtId)) return lastArt;
            Bitmap bmp = null;
            if (md.artworkUri != null) {
                try {
                    android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
                    mmr.setDataSource(this, md.artworkUri);
                    byte[] pic = mmr.getEmbeddedPicture();
                    mmr.release();
                    if (pic != null) bmp = BitmapFactory.decodeByteArray(pic, 0, pic.length);
                } catch (Exception ignored) { }
            }
            if (bmp == null && md.artworkData != null && md.artworkData.length > 0) {
                bmp = BitmapFactory.decodeByteArray(md.artworkData, 0, md.artworkData.length);
            }
            if (bmp == null && md.artworkUri != null && Build.VERSION.SDK_INT >= 29) {
                bmp = getContentResolver().loadThumbnail(md.artworkUri, new Size(1024, 1024), null);
            }
            if (bmp != null) {
                int max = Math.max(bmp.getWidth(), bmp.getHeight());
                if (max > 1024) {
                    float s = 1024f / max;
                    bmp = Bitmap.createScaledBitmap(bmp,
                            Math.round(bmp.getWidth() * s), Math.round(bmp.getHeight() * s), true);
                }
                lastArt = bmp; lastArtId = id;
                return bmp;
            }
        } catch (Exception ignored) { }
        return lastArt; // keep artwork on pause / transient failures
    }

    public void setSleepTimer(long millis) {
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        sleepRunnable = null;
        if (millis > 0) {
            sleepRunnable = () -> { if (player != null) player.pause(); MusicPlugin.emitState(); TuneShelfWidget.refreshFromPlayer(PlaybackService.this); };
            handler.postDelayed(sleepRunnable, millis);
        }
    }

    @Nullable
    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Keep playing in background; only stop if paused.
        savePlaybackState();
        if (player == null || !player.isPlaying()) stopSelf();
    }

    @Override
    public void onDestroy() {
        savePlaybackState();
        if (session != null) { session.release(); session = null; }
        if (player != null) { player.release(); player = null; }
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
