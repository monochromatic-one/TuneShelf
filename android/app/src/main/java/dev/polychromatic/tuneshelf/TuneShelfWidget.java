package dev.polychromatic.tuneshelf;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.net.Uri;
import android.os.Looper;
import android.util.Size;
import android.widget.RemoteViews;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.core.content.ContextCompat;
import androidx.media3.exoplayer.ExoPlayer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class TuneShelfWidget extends AppWidgetProvider {
    public static final String ACTION_TOGGLE = "dev.polychromatic.tuneshelf.WIDGET_TOGGLE";
    public static final String ACTION_NEXT = "dev.polychromatic.tuneshelf.WIDGET_NEXT";
    public static final String ACTION_PREV = "dev.polychromatic.tuneshelf.WIDGET_PREV";
    public static final String ACTION_SHUFFLE = "dev.polychromatic.tuneshelf.WIDGET_SHUFFLE";
    public static final String ACTION_REPEAT = "dev.polychromatic.tuneshelf.WIDGET_REPEAT";
    public static final String ACTION_JUMP = "dev.polychromatic.tuneshelf.WIDGET_JUMP";
    public static final String ACTION_FAV = "dev.polychromatic.tuneshelf.WIDGET_FAV";
    static final String PREFS = "tuneshelf_widget";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) updateWidget(context, manager, id);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        SharedPreferences.Editor e = prefs(context).edit();
        for (int id : ids) {
            e.remove("color_" + id).remove("opacity_" + id).remove("matchDark_" + id);
        }
        e.apply();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        String action = intent.getAction();
        if (action == null || !action.startsWith("dev.polychromatic.tuneshelf.WIDGET_")) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            PlaybackService svc = PlaybackService.instance;
            if (ACTION_FAV.equals(action)) {
                String id = null;
                if (svc != null && svc.player != null && svc.player.getCurrentMediaItem() != null) {
                    id = svc.player.getCurrentMediaItem().mediaId;
                } else {
                    try {
                        SharedPreferences sp = prefs(context);
                        org.json.JSONArray q = new org.json.JSONArray(sp.getString("queueJson", "[]"));
                        int cur = sp.getInt("curIndex", 0);
                        if (cur >= 0 && cur < q.length()) id = q.getJSONObject(cur).optString("id");
                    } catch (Exception ignored) { }
                }
                if (id != null && !id.isEmpty()) {
                    try {
                        SharedPreferences sp = prefs(context);
                        org.json.JSONArray favIds = new org.json.JSONArray(sp.getString("favIds", "[]"));
                        org.json.JSONArray out = new org.json.JSONArray();
                        boolean wasFav = false;
                        for (int i = 0; i < favIds.length(); i++) {
                            String v = favIds.optString(i);
                            if (id.equals(v)) wasFav = true; else out.put(v);
                        }
                        if (!wasFav) out.put(id);
                        sp.edit().putString("favIds", out.toString()).apply();
                        MusicPlugin.notifyFavouriteToggle(id, !wasFav);
                    } catch (Exception ignored) { }
                }
                if (svc != null) svc.updateNotification();
                return;
            }
            if (svc == null || svc.player == null || svc.player.getMediaItemCount() == 0) {
                // Cold start: ask the service to rebuild the saved queue and
                // play, instead of opening the app.
                Intent restore = new Intent(context, PlaybackService.class)
                        .setAction(PlaybackService.ACTION_RESTORE)
                        .putExtra("restoreAction", action)
                        .putExtra("offset", intent.getIntExtra("offset", 0))
                        .putExtra("index", intent.getIntExtra("index", -1));
                try {
                    ContextCompat.startForegroundService(context, restore);
                } catch (Exception e) {
                    // Background FGS start refused: fall back to opening the app.
                    Intent open = new Intent(context, MainActivity.class);
                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(open);
                }
                return;
            }
            ExoPlayer p = svc.player;
            switch (action) {
                case ACTION_TOGGLE:
                    if (p.isPlaying()) p.pause(); else p.play();
                    break;
                case ACTION_NEXT: p.seekToNextMediaItem(); break;
                case ACTION_PREV:
                    if (p.getCurrentPosition() > 3000) p.seekTo(0);
                    else p.seekToPreviousMediaItem();
                    break;
                case ACTION_SHUFFLE: p.setShuffleModeEnabled(!p.getShuffleModeEnabled()); break;
                case ACTION_REPEAT: p.setRepeatMode((p.getRepeatMode() + 1) % 3); break;
                case ACTION_JUMP: {
                    int index = intent.getIntExtra("index", -1);
                    int target = index >= 0 ? index
                            : prefs(context).getInt("curIndex", 0) + intent.getIntExtra("offset", 0);
                    if (target >= 0 && target < p.getMediaItemCount()) { p.seekTo(target, 0); p.play(); }
                    break;
                }
            }
            MusicPlugin.emitState();
            refreshFromPlayer(context);
        });
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Snapshot player state into prefs + artwork file, then redraw all widgets. Main thread only. */
    public static void refreshFromPlayer(Context context) {
        try {
            SharedPreferences.Editor e = prefs(context).edit();
            PlaybackService svc = PlaybackService.instance;
            ExoPlayer p = svc != null ? svc.player : null;
            if (p == null || p.getCurrentMediaItem() == null) {
                e.putBoolean("playing", false);
                if (!prefs(context).contains("queueJson")) {
                    e.putString("title", "TuneShelf").putString("artist", "Not playing");
                }
            } else {
                MediaMetadata md = p.getCurrentMediaItem().mediaMetadata;
                e.putString("title", str(md.title, "Unknown"))
                 .putString("artist", str(md.artist, ""))
                 .putBoolean("playing", p.isPlaying())
                 .putBoolean("shuffle", p.getShuffleModeEnabled())
                 .putInt("repeat", p.getRepeatMode());
                e.putInt("curIndex", p.getCurrentMediaItemIndex());
                saveArtwork(context, md);
            }
            e.apply();
        } catch (Exception ignored) {}
        updateAll(context);
    }

    private static String str(CharSequence cs, String fallback) {
        return cs != null && cs.length() > 0 ? cs.toString() : fallback;
    }

    private static void saveArtwork(Context context, MediaMetadata md) {
        try {
            Bitmap bmp = null;
            if (md.artworkData != null && md.artworkData.length > 0) {
                bmp = BitmapFactory.decodeByteArray(md.artworkData, 0, md.artworkData.length);
            } else if (md.artworkUri != null) {
                if (Build.VERSION.SDK_INT >= 29) {
                    bmp = context.getContentResolver().loadThumbnail(md.artworkUri, new Size(512, 512), null);
                } else {
                    try (InputStream in = context.getContentResolver().openInputStream(md.artworkUri)) {
                        if (in != null) bmp = BitmapFactory.decodeStream(in);
                    }
                }
            }
            File f = new File(context.getFilesDir(), "widget_art.png");
            if (bmp == null) { f.delete(); return; }
            float s = 384f / Math.max(bmp.getWidth(), bmp.getHeight());
            Bitmap scaled = s < 1 ? Bitmap.createScaledBitmap(bmp,
                    Math.max(1, Math.round(bmp.getWidth() * s)),
                    Math.max(1, Math.round(bmp.getHeight() * s)), true) : bmp;
            try (FileOutputStream out = new FileOutputStream(f)) {
                scaled.compress(Bitmap.CompressFormat.PNG, 90, out);
            }
        } catch (Exception ignored) {}
    }

    public static void updateAll(Context context) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(context, TuneShelfWidget.class));
            for (int id : ids) updateWidget(context, mgr, id);
            if (ids.length > 0) mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_list);
        } catch (Exception ignored) {}
    }

    static void updateWidget(Context context, AppWidgetManager mgr, int id) {
        SharedPreferences sp = prefs(context);
        boolean white = sp.getBoolean("color_" + id, false); // false=black, true=white
        int opacity = sp.getInt("opacity_" + id, 20);
        boolean matchDark = sp.getBoolean("matchDark_" + id, false);
        if (matchDark) {
            int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            white = night != Configuration.UI_MODE_NIGHT_YES;
        }
        sp.edit().putBoolean("listWhite", white).apply();
        RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_tuneshelf);
        int alpha = Math.round(255f * Math.max(0, Math.min(100, opacity)) / 100f);
        rv.setImageViewBitmap(R.id.widget_bg, roundedBg(white ? Color.WHITE : Color.BLACK, alpha));
        int text = white ? Color.parseColor("#222222") : Color.WHITE;
        String sfx = white ? "_dark" : "";

        rv.setTextViewText(R.id.widget_title, sp.getString("title", "TuneShelf"));
        rv.setTextViewText(R.id.widget_artist, sp.getString("artist", "Not playing"));
        for (int viewId : new int[]{R.id.widget_title, R.id.widget_artist, R.id.widget_empty}) {
            rv.setTextColor(viewId, text);
        }

        Bitmap art = null;
        try {
            File f = new File(context.getFilesDir(), "widget_art.png");
            if (f.exists()) art = BitmapFactory.decodeFile(f.getAbsolutePath());
        } catch (Exception ignored) {}
        if (art != null) rv.setImageViewBitmap(R.id.widget_art, art);
        else rv.setImageViewResource(R.id.widget_art, resId(context, "ic_widget_note" + sfx));

        boolean playing = sp.getBoolean("playing", false);
        rv.setImageViewResource(R.id.widget_toggle, resId(context, (playing ? "ic_widget_pause" : "ic_widget_play") + sfx));
        rv.setImageViewResource(R.id.widget_prev, resId(context, "ic_widget_prev" + sfx));
        rv.setImageViewResource(R.id.widget_next, resId(context, "ic_widget_next" + sfx));
        rv.setImageViewResource(R.id.widget_shuffle, resId(context, "ic_widget_shuffle" + sfx));
        int repeatMode = sp.getInt("repeat", 0);
        rv.setImageViewResource(R.id.widget_repeat,
                resId(context, (repeatMode == 1 ? "ic_widget_repeat_one" : "ic_widget_repeat") + sfx));
        rv.setInt(R.id.widget_shuffle, "setImageAlpha", sp.getBoolean("shuffle", false) ? 255 : 110);
        rv.setInt(R.id.widget_repeat, "setImageAlpha", repeatMode > 0 ? 255 : 110);
        rv.setInt(R.id.widget_header, "setBackgroundResource",
                resId(context, white ? "widget_header_bg_light" : "widget_header_bg_dark"));

        rv.setOnClickPendingIntent(R.id.widget_toggle, actionIntent(context, ACTION_TOGGLE, 1));
        rv.setOnClickPendingIntent(R.id.widget_next, actionIntent(context, ACTION_NEXT, 2));
        rv.setOnClickPendingIntent(R.id.widget_prev, actionIntent(context, ACTION_PREV, 3));
        rv.setOnClickPendingIntent(R.id.widget_shuffle, actionIntent(context, ACTION_SHUFFLE, 4));
        rv.setOnClickPendingIntent(R.id.widget_repeat, actionIntent(context, ACTION_REPEAT, 5));
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(context, 6, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.widget_header, openPi);
        Intent listIntent = new Intent(context, WidgetQueueService.class);
        listIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        listIntent.setData(Uri.parse(listIntent.toUri(Intent.URI_INTENT_SCHEME)));
        rv.setRemoteAdapter(R.id.widget_list, listIntent);
        rv.setEmptyView(R.id.widget_list, R.id.widget_empty);
        Intent jumpTemplate = new Intent(context, TuneShelfWidget.class).setAction(ACTION_JUMP);
        PendingIntent templatePi = PendingIntent.getBroadcast(context, 20, jumpTemplate,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        rv.setPendingIntentTemplate(R.id.widget_list, templatePi);
        mgr.updateAppWidget(id, rv);
        mgr.notifyAppWidgetViewDataChanged(id, R.id.widget_list);
    }

    private static int resId(Context c, String name) {
        return c.getResources().getIdentifier(name, "drawable", c.getPackageName());
    }

    private static PendingIntent actionIntent(Context context, String action, int code) {
        Intent i = new Intent(context, TuneShelfWidget.class).setAction(action);
        return PendingIntent.getBroadcast(context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static Bitmap roundedBg(int color, int alpha) {
        Bitmap b = Bitmap.createBitmap(600, 420, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setAlpha(alpha);
        canvas.drawRoundRect(new RectF(0, 0, 600, 420), 48, 48, paint);
        return b;
    }
}
