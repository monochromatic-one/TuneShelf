package dev.polychromatic.tuneshelf;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Size;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

@CapacitorPlugin(name = "Music", permissions = {
        @Permission(strings = { Manifest.permission.READ_MEDIA_AUDIO }, alias = "audio"),
        @Permission(strings = { Manifest.permission.POST_NOTIFICATIONS }, alias = "notifications"),
        @Permission(strings = { Manifest.permission.READ_EXTERNAL_STORAGE }, alias = "storage")
})
public class MusicPlugin extends Plugin {
    private static MusicPlugin instance;
    private static Boolean lastSkipSilence = null;

    @Override
    public void load() { instance = this; }

    public static void emitState() {
        if (instance == null) return;
        instance.getActivity().runOnUiThread(() ->
                instance.notifyListeners("stateChanged", instance.stateObject()));
    }

    private JSObject stateObject() {
        JSObject o = new JSObject();
        PlaybackService s = PlaybackService.instance;
        if (s == null || s.player == null) {
            o.put("playing", false); o.put("index", -1); o.put("position", 0); o.put("duration", 0);
            return o;
        }
        ExoPlayer p = s.player;
        o.put("playing", p.isPlaying());
        o.put("index", p.getCurrentMediaItemIndex());
        o.put("position", p.getCurrentPosition());
        long d = p.getDuration();
        o.put("duration", d < 0 ? 0 : d);
        o.put("shuffle", p.getShuffleModeEnabled());
        o.put("repeat", p.getRepeatMode()); // 0 off, 1 one, 2 all
        MediaItem item = p.getCurrentMediaItem();
        o.put("trackId", item != null ? item.mediaId : "");
        // Actual playback order (shuffle-aware), current first.
        try {
            org.json.JSONArray order = new org.json.JSONArray();
            androidx.media3.common.Timeline tl = p.getCurrentTimeline();
            if (!tl.isEmpty()) {
                int idx = p.getCurrentMediaItemIndex();
                java.util.Set<Integer> seen = new java.util.HashSet<>();
                while (idx != androidx.media3.common.C.INDEX_UNSET && seen.add(idx)) {
                    order.put(p.getMediaItemAt(idx).mediaId);
                    idx = tl.getNextWindowIndex(idx, p.getRepeatMode(), p.getShuffleModeEnabled());
                    if (order.length() >= p.getMediaItemCount()) break;
                }
            }
            o.put("order", order);
        } catch (Exception ignored) { }
        return o;
    }

    @PluginMethod
    public void checkPermission(PluginCall call) {
        JSObject o = new JSObject();
        o.put("granted", hasAudioPermission());
        String crash = getContext().getSharedPreferences("crash", Context.MODE_PRIVATE)
                .getString("last", "");
        o.put("crash", crash);
        call.resolve(o);
    }

    private boolean hasAudioPermission() {
        String perm = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        return ContextCompat.checkSelfPermission(getContext(), perm)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissionForAliases(new String[]{"audio", "notifications"}, call, "permCallback");
        } else {
            requestPermissionForAlias("storage", call, "permCallback");
        }
    }

    @PermissionCallback
    private void permCallback(PluginCall call) {
        JSObject o = new JSObject();
        o.put("granted", hasAudioPermission());
        call.resolve(o);
    }

    @PluginMethod
    public void getTracks(PluginCall call) {
        if (!hasAudioPermission()) { call.reject("permission-denied"); return; }
        new Thread(() -> {
            JSArray tracks = new JSArray();
            String[] proj = {
                    MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.MIME_TYPE,
                    MediaStore.Audio.Media.RELATIVE_PATH
            };
            // IS_MUSIC can be 0 for some AAC downloads; accept music flag OR audio mime, skip tiny clips
            String sel = "(" + MediaStore.Audio.Media.IS_MUSIC + " != 0 OR "
                    + MediaStore.Audio.Media.MIME_TYPE + " LIKE 'audio/%') AND "
                    + MediaStore.Audio.Media.DURATION + " > 10000";
            try (Cursor c = getContext().getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, sel, null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC")) {
                if (c != null) {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        JSObject t = new JSObject();
                        t.put("id", String.valueOf(id));
                        t.put("title", clean(c.getString(1), "Unknown title"));
                        t.put("artist", clean(c.getString(2), "Unknown artist"));
                        t.put("album", clean(c.getString(3), "Unknown album"));
                        t.put("albumId", String.valueOf(c.getLong(4)));
                        t.put("duration", c.getLong(5));
                        t.put("dateAdded", c.getLong(6));
                        t.put("folder", clean(c.getString(8), "Music/"));
                        t.put("uri", ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString());
                        tracks.put(t);
                    }
                }
            } catch (Exception e) {
                call.reject("query-failed: " + e.getMessage());
                return;
            }
            JSObject o = new JSObject();
            o.put("tracks", tracks);
            call.resolve(o);
        }).start();
    }

    private String clean(String s, String fallback) {
        if (s == null || s.trim().isEmpty() || s.equals("<unknown>")) return fallback;
        return s.trim();
    }

    @PluginMethod
    public void getArtwork(PluginCall call) {
        String albumId = call.getString("albumId", "");
        String trackUri = call.getString("uri", "");
        int size = call.getInt("size", 240);
        new Thread(() -> {
            JSObject o = new JSObject();
            try {
                Bitmap bmp = null;
                if (Build.VERSION.SDK_INT >= 29 && !trackUri.isEmpty()) {
                    try { bmp = getContext().getContentResolver()
                            .loadThumbnail(Uri.parse(trackUri), new Size(size, size), null); }
                    catch (Exception ignored2) { }
                }
                Uri artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"), Long.parseLong(albumId));
                if (bmp == null && Build.VERSION.SDK_INT >= 29) {
                    bmp = getContext().getContentResolver().loadThumbnail(artUri, new Size(size, size), null);
                } else if (bmp == null) {
                    bmp = MediaStore.Images.Media.getBitmap(getContext().getContentResolver(), artUri);
                    if (bmp != null) bmp = Bitmap.createScaledBitmap(bmp, size, size, true);
                }
                if (bmp != null) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, bos);
                    o.put("data", "data:image/jpeg;base64,"
                            + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP));
                }
            } catch (Exception ignored) { }
            call.resolve(o);
        }).start();
    }

    private byte[] artworkBytes(Context ctx, String albumId) {
        return artworkBytes(ctx, albumId, "");
    }

    private byte[] artworkBytes(Context ctx, String albumId, String trackUri) {
        try {
            Bitmap bmp = null;
            // Embedded picture at full resolution first (lock screen / notification).
            if (trackUri != null && !trackUri.isEmpty()) {
                try {
                    android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
                    mmr.setDataSource(ctx, Uri.parse(trackUri));
                    byte[] pic = mmr.getEmbeddedPicture();
                    mmr.release();
                    if (pic != null) bmp = android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.length);
                } catch (Exception ignored) { }
            }
            if (bmp == null) {
                Uri artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"), Long.parseLong(albumId));
                if (Build.VERSION.SDK_INT >= 29) {
                    bmp = ctx.getContentResolver().loadThumbnail(artUri, new Size(1024, 1024), null);
                }
            }
            if (bmp == null) return null;
            int max = Math.max(bmp.getWidth(), bmp.getHeight());
            if (max > 1024) {
                float s = 1024f / max;
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.round(bmp.getWidth() * s), Math.round(bmp.getHeight() * s), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos);
            return bos.toByteArray();
        } catch (Exception e) { return null; }
    }

    private void ensureService() {
        Context ctx = getContext();
        Intent i = new Intent(ctx, PlaybackService.class);
        ContextCompat.startForegroundService(ctx, i);
    }

    @PluginMethod
    public void playQueue(PluginCall call) {
        JSONArray arr = call.getArray("tracks");
        int index = call.getInt("index", 0);
        if (arr == null) { call.reject("no-tracks"); return; }
        ensureService();
        new Thread(() -> {
            // Persist the queue so the widget/notification can cold-start
            // playback without opening the app first.
            try {
                JSONArray saved = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject t = arr.optJSONObject(i);
                    if (t == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("id", t.optString("id"));
                    o.put("title", t.optString("title"));
                    o.put("artist", t.optString("artist"));
                    o.put("album", t.optString("album"));
                    o.put("albumId", t.optLong("albumId", 0));
                    o.put("uri", t.optString("uri"));
                    saved.put(o);
                }
                getContext().getSharedPreferences(TuneShelfWidget.PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putString("queueJson", saved.toString())
                        .putInt("curIndex", Math.max(0, Math.min(index, saved.length() - 1)))
                        .putLong("position", 0)
                        .commit();
            } catch (Exception ignored) { }
            List<MediaItem> items = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject t = arr.optJSONObject(i);
                if (t == null) continue;
                MediaMetadata.Builder meta = new MediaMetadata.Builder()
                        .setTitle(t.optString("title"))
                        .setArtist(t.optString("artist"))
                        .setAlbumTitle(t.optString("album"));
                // Track's own URI: loadThumbnail returns embedded art even
                // for AAC downloads sharing the unknown-album id.
                if (!t.optString("uri").isEmpty()) meta.setArtworkUri(Uri.parse(t.optString("uri")));
                // Full-res embedded art for the starting track so the system
                // media controls / lock screen don't use a tiny thumbnail.
                if (i == index) {
                    byte[] art = artworkBytes(getContext(), t.optString("albumId", "0"), t.optString("uri", ""));
                    if (art != null) meta.setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER);
                }
                items.add(new MediaItem.Builder()
                        .setMediaId(t.optString("id"))
                        .setUri(t.optString("uri"))
                        .setMediaMetadata(meta.build())
                        .build());
            }
            for (int w = 0; w < 60 && PlaybackService.instance == null; w++) {
                try { Thread.sleep(50); } catch (InterruptedException ignored) { }
            }
            getActivity().runOnUiThread(() -> {
                PlaybackService s = PlaybackService.instance;
                if (s == null || s.player == null) { call.reject("service-not-ready"); return; }
                s.player.setMediaItems(items, Math.min(index, items.size() - 1), 0);
                s.player.prepare();
                s.player.play();
                call.resolve(stateObject());
                emitState();
            });
        }).start();
    }

    private void main(Runnable r) { getActivity().runOnUiThread(r); }

    private ExoPlayer player() {
        PlaybackService s = PlaybackService.instance;
        return s != null ? s.player : null;
    }

    @PluginMethod public void toggle(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        if (p != null) { if (p.isPlaying()) p.pause(); else p.play(); }
        call.resolve(stateObject()); emitState();    }); }
    @PluginMethod public void next(PluginCall call) { main(() -> {
        ExoPlayer p = player(); if (p != null) p.seekToNextMediaItem();
        call.resolve(stateObject());    }); }
    @PluginMethod public void previous(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        if (p != null) { if (p.getCurrentPosition() > 3000) p.seekTo(0); else p.seekToPreviousMediaItem(); }
        call.resolve(stateObject());    }); }
    @PluginMethod public void seek(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        long pos = call.getDouble("position", 0.0).longValue();
        if (p != null) p.seekTo(pos);
        call.resolve(stateObject());    }); }
    @PluginMethod public void jumpTo(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        int index = call.getInt("index", 0);
        if (p != null) { p.seekTo(index, 0); p.play(); }
        call.resolve(stateObject()); emitState();    }); }


    @PluginMethod public void addToQueue(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        JSONObject t = call.getObject("track");
        int index = call.getInt("index", 0);
        if (p != null && t != null) {
            new Thread(() -> {
                MediaMetadata.Builder meta = new MediaMetadata.Builder()
                        .setTitle(t.optString("title")).setArtist(t.optString("artist"))
                        .setAlbumTitle(t.optString("album"));
                if (!t.optString("uri").isEmpty()) meta.setArtworkUri(Uri.parse(t.optString("uri")));
                byte[] art = artworkBytes(getContext(), t.optString("albumId", "0"), t.optString("uri", ""));
                if (art != null) meta.setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER);
                MediaItem item = new MediaItem.Builder().setMediaId(t.optString("id"))
                        .setUri(t.optString("uri")).setMediaMetadata(meta.build()).build();
                getActivity().runOnUiThread(() -> {
                    if (p.getMediaItemCount() == 0) { p.setMediaItem(item); p.prepare(); }
                    else p.addMediaItem(Math.max(0, Math.min(index, p.getMediaItemCount())), item);
                });
            }).start();
        }
        call.resolve(stateObject());    }); }
    @PluginMethod public void removeFromQueue(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        JSONArray arr = call.getArray("indices");
        if (p != null && arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                int idx = arr.optInt(i, -1);
                if (idx >= 0 && idx < p.getMediaItemCount()) p.removeMediaItem(idx);
            }
        }
        call.resolve(stateObject()); emitState();    }); }
    @PluginMethod public void moveInQueue(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        int from = call.getInt("from", 0), to = call.getInt("to", 0);
        if (p != null && from >= 0 && to >= 0
                && from < p.getMediaItemCount() && to < p.getMediaItemCount()) {
            // Rebuild the timeline so the new order (and shuffle order)
            // actually takes effect for what plays next.
            java.util.List<MediaItem> items = new java.util.ArrayList<>();
            for (int i = 0; i < p.getMediaItemCount(); i++) items.add(p.getMediaItemAt(i));
            MediaItem moved = items.remove(from);
            items.add(to, moved);
            int cur = p.getCurrentMediaItemIndex();
            String curId = p.getCurrentMediaItem() != null ? p.getCurrentMediaItem().mediaId : "";
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).mediaId.equals(curId)) { cur = i; break; }
            }
            long pos = p.getCurrentPosition();
            boolean wasPlaying = p.isPlaying();
            p.setMediaItems(items, cur, Math.max(0, pos));
            p.prepare();
            if (wasPlaying) p.play();
        }
        call.resolve(stateObject()); emitState();    }); }
    @PluginMethod public void setShuffle(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        if (p != null) p.setShuffleModeEnabled(call.getBoolean("enabled", false));
        call.resolve(stateObject()); emitState();    }); }
    @PluginMethod public void setRepeat(PluginCall call) { main(() -> {
        ExoPlayer p = player();
        int mode = call.getInt("mode", 0);
        if (p != null) p.setRepeatMode(mode == 1 ? Player.REPEAT_MODE_ONE
                : mode == 2 ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_OFF);
        call.resolve(stateObject()); emitState();    }); }
    @PluginMethod public void setSleepTimer(PluginCall call) { main(() -> {
        long minutes = call.getDouble("minutes", 0.0).longValue();
        ensureService();
        PlaybackService s = PlaybackService.instance;
        if (s != null) s.setSleepTimer(minutes * 60_000L);
        call.resolve(stateObject());    }); }

    @PluginMethod
    public void deleteTrack(PluginCall call) {
        String uriStr = call.getString("uri", "");
        try {
            Uri uri = Uri.parse(uriStr);
            int n = getContext().getContentResolver().delete(uri, null, null);
            JSObject o = new JSObject(); o.put("deleted", n > 0); call.resolve(o);
        } catch (android.app.RecoverableSecurityException e) {
            try {
                getActivity().startIntentSenderForResult(e.getUserAction().getActionIntent().getIntentSender(), 4242, null, 0, 0, 0);
                JSObject o = new JSObject(); o.put("deleted", false); o.put("needsConfirm", true); call.resolve(o);
            } catch (Exception ex) { call.reject("delete-failed"); }
        } catch (Exception e) { call.reject("delete-failed"); }
    }

    @PluginMethod
    public void shareTrack(PluginCall call) {
        String uriStr = call.getString("uri", "");
        String title = call.getString("title", "");
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("audio/*");
            intent.putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr));
            intent.putExtra(Intent.EXTRA_TITLE, title);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(intent, title));
            call.resolve();
        } catch (Exception e) { call.reject("share-failed"); }
    }

    @PluginMethod
    public void shareTracks(PluginCall call) {
        try {
            org.json.JSONArray arr = call.getArray("uris");
            java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) uris.add(Uri.parse(arr.getString(i)));
            Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            intent.setType("audio/*");
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(intent, "Share songs"));
            call.resolve();
        } catch (Exception e) { call.reject("share-failed"); }
    }

    @PluginMethod
    public void exportBackup(PluginCall call) {
        String json = call.getString("json", "{}");
        try {
            java.io.File dir = new java.io.File(getContext().getCacheDir(), "backup");
            dir.mkdirs();
            java.io.File file = new java.io.File(dir, "tuneshelf-backup.json");
            java.io.FileWriter w = new java.io.FileWriter(file);
            w.write(json); w.close();
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                getContext(), getContext().getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_TITLE, "tuneshelf-backup.json");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(intent, "Save TuneShelf backup"));
            call.resolve();
        } catch (Exception e) { call.reject("export-failed"); }
    }

    @PluginMethod
    public void setPlaybackSettings(PluginCall call) {
        float speed = call.getFloat("speed", 1f);
        boolean silence = call.getBoolean("skipSilence", false);
        PlaybackService svc = PlaybackService.instance;
        if (svc != null && svc.player != null) {
            getActivity().runOnUiThread(() -> {
                svc.player.setPlaybackSpeed(speed);
                if (lastSkipSilence == null || lastSkipSilence != silence) {
                    svc.player.setSkipSilenceEnabled(silence);
                    lastSkipSilence = silence;
                }
            });
        }
        call.resolve();
    }

    @PluginMethod
    public void setFavourites(PluginCall call) {
        try {
            JSONArray ids = call.getArray("ids");
            getContext().getSharedPreferences(TuneShelfWidget.PREFS, Context.MODE_PRIVATE)
                    .edit().putString("favIds", ids != null ? ids.toString() : "[]").apply();
        } catch (Exception ignored) { }
        call.resolve();
    }

    public static void notifyFavouriteToggle(String id, boolean favourite) {
        if (instance == null) return;
        com.getcapacitor.JSObject data = new com.getcapacitor.JSObject();
        data.put("id", id);
        data.put("favourite", favourite);
        instance.notifyListeners("favouriteToggle", data);
    }

    @PluginMethod public void getState(PluginCall call) { main(() -> call.resolve(stateObject())); }
}
