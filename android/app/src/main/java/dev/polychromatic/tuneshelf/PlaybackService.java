package dev.polychromatic.tuneshelf;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

public class PlaybackService extends MediaSessionService {
    public static PlaybackService instance;
    public ExoPlayer player;
    private MediaSession session;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable sleepRunnable;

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
                .build();
        addSession(session);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) { MusicPlugin.emitState(); TuneShelfWidget.refreshFromPlayer(PlaybackService.this); }
            @Override public void onIsPlayingChanged(boolean isPlaying) { MusicPlugin.emitState(); TuneShelfWidget.refreshFromPlayer(PlaybackService.this); }
            @Override public void onMediaItemTransition(@Nullable androidx.media3.common.MediaItem item, int reason) { MusicPlugin.emitState(); TuneShelfWidget.refreshFromPlayer(PlaybackService.this); }
            @Override public void onShuffleModeEnabledChanged(boolean enabled) { MusicPlugin.emitState(); TuneShelfWidget.refreshFromPlayer(PlaybackService.this); }
            @Override public void onRepeatModeChanged(int mode) { MusicPlugin.emitState(); TuneShelfWidget.refreshFromPlayer(PlaybackService.this); }
        });
    }


    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Satisfy startForegroundService() immediately; Media3 replaces this
        // notification (same id 1001) with the real media notification on play.
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "playback", "Playback", NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "playback")
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("TuneShelf")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1001, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(1001, n);
        }
        return super.onStartCommand(intent, flags, startId);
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
        if (player == null || !player.isPlaying()) stopSelf();
    }

    @Override
    public void onDestroy() {
        if (session != null) { session.release(); session = null; }
        if (player != null) { player.release(); player = null; }
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
