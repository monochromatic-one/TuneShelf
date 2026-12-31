package dev.polychromatic.tuneshelf;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Scrollable full-queue list for the home-screen widget. */
public class WidgetQueueService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new QueueFactory(getApplicationContext());
    }

    private static class QueueFactory implements RemoteViewsFactory {
        private final Context context;
        private final List<String[]> songs = new ArrayList<>(); // {title, artist}
        private int curIndex = -1;
        private boolean whiteBg = false;

        QueueFactory(Context context) {
            this.context = context;
        }

        @Override public void onCreate() { load(); }
        @Override public void onDestroy() { songs.clear(); }
        @Override public void onDataSetChanged() { load(); }

        private void load() {
            songs.clear();
            SharedPreferences sp = context.getSharedPreferences(
                    TuneShelfWidget.PREFS, Context.MODE_PRIVATE);
            curIndex = sp.getInt("curIndex", -1);
            whiteBg = sp.getBoolean("listWhite", false);
            String queueJson = sp.getString("queueJson", null);
            if (queueJson == null) return;
            try {
                JSONArray arr = new JSONArray(queueJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject t = arr.optJSONObject(i);
                    if (t == null) continue;
                    songs.add(new String[]{t.optString("title", ""), t.optString("artist", ""), t.optString("uri", "")});
                }
            } catch (Exception ignored) { }
        }

        @Override public int getCount() { return songs.size(); }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_row);
            if (position < 0 || position >= songs.size()) return rv;
            String[] song = songs.get(position);
            boolean current = position == curIndex;
            int text = whiteBg ? Color.parseColor("#222222") : Color.WHITE;
            int muted = whiteBg ? Color.parseColor("#99222222") : Color.parseColor("#B3FFFFFF");
            CharSequence title = song[0];
            if (current) {
                SpannableString bold = new SpannableString("♪ " + song[0]);
                bold.setSpan(new StyleSpan(Typeface.BOLD), 0, bold.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                title = bold;
            }
            // Row artwork thumbnail, like Samsung's queue list.
            try {
                if (song.length > 2 && !song[2].isEmpty() && android.os.Build.VERSION.SDK_INT >= 29) {
                    android.graphics.Bitmap bmp = context.getContentResolver().loadThumbnail(
                            android.net.Uri.parse(song[2]), new android.util.Size(96, 96), null);
                    if (bmp != null) rv.setImageViewBitmap(R.id.widget_row_art, bmp);
                }
            } catch (Exception ignored) { }
            rv.setInt(R.id.widget_row_root, "setBackgroundColor",
                    current ? (whiteBg ? 0x22000000 : 0x33FFFFFF) : 0x00000000);
            rv.setTextViewText(R.id.widget_row_title, title);
            rv.setTextViewText(R.id.widget_row_artist, song[1]);
            rv.setTextColor(R.id.widget_row_title, text);
            rv.setTextColor(R.id.widget_row_artist, muted);
            Intent fillIn = new Intent().putExtra("index", position);
            rv.setOnClickFillInIntent(R.id.widget_row_root, fillIn);
            return rv;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return true; }
    }
}
