package dev.polychromatic.tuneshelf;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Samsung Music-style widget settings: preview card, background colour
 *  card (White/Black radio + transparency slider), Match with Dark mode
 *  switch card, Cancel / Done. */
public class WidgetConfigActivity extends Activity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private float density;

    private int dp(int v) { return Math.round(v * density); }

    private GradientDrawable cardBg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(24));
        return d;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setResult(RESULT_CANCELED);
        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return; }

        density = getResources().getDisplayMetrics().density;
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int bg = night ? Color.parseColor("#101014") : Color.parseColor("#F2F2F4");
        int card = night ? Color.parseColor("#1E1E24") : Color.WHITE;
        int fg = night ? Color.WHITE : Color.parseColor("#111111");
        int muted = night ? Color.parseColor("#AAAAAA") : Color.parseColor("#666666");
        int accent = Color.parseColor("#2f7cf6");

        SharedPreferences sp = TuneShelfWidget.prefs(this);
        boolean white = sp.getBoolean("color_" + widgetId, false);
        int opacity = sp.getInt("opacity_" + widgetId, 20);
        boolean matchDark = sp.getBoolean("matchDark_" + widgetId, false);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(24), dp(18), dp(24));
        scroll.addView(root);

        TextView title = text("TuneShelf", 24, fg, true);
        title.setPadding(dp(4), 0, 0, dp(16));
        root.addView(title);

        // Live-ish preview of the widget background choice.
        LinearLayout preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setPadding(dp(18), dp(16), dp(18), dp(16));
        preview.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(150));
        previewLp.bottomMargin = dp(20);
        root.addView(preview, previewLp);
        TextView pTitle = text("Track", 17, Color.WHITE, true);
        TextView pArtist = text("Artist", 14, Color.WHITE, false);
        TextView pControls = text("⇄    ⏮    ▶    ⏭    ↻", 18, Color.WHITE, false);
        pControls.setPadding(0, dp(14), 0, dp(14));
        TextView pRow = text("Track · Artist", 13, Color.WHITE, false);
        preview.addView(pTitle);
        preview.addView(pArtist);
        preview.addView(pControls);
        preview.addView(pRow);

        TextView label = text("Background colour", 14, muted, true);
        label.setPadding(dp(10), 0, 0, dp(8));
        root.addView(label);

        // Colour + transparency card.
        LinearLayout colourCard = new LinearLayout(this);
        colourCard.setOrientation(LinearLayout.VERTICAL);
        colourCard.setBackground(cardBg(card));
        colourCard.setPadding(dp(8), dp(6), dp(8), dp(14));
        root.addView(colourCard);

        RadioGroup group = new RadioGroup(this);
        RadioButton whiteBtn = new RadioButton(this);
        whiteBtn.setText("White");
        whiteBtn.setTextSize(16);
        whiteBtn.setTextColor(fg);
        whiteBtn.setId(1);
        whiteBtn.setPadding(dp(6), dp(12), 0, dp(12));
        RadioButton blackBtn = new RadioButton(this);
        blackBtn.setText("Black");
        blackBtn.setTextSize(16);
        blackBtn.setTextColor(fg);
        blackBtn.setId(2);
        blackBtn.setPadding(dp(6), dp(12), 0, dp(12));
        group.addView(whiteBtn);
        View divider = new View(this);
        divider.setBackgroundColor(night ? Color.parseColor("#33333A") : Color.parseColor("#E8E8EC"));
        group.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
        group.addView(blackBtn);
        group.check(white ? 1 : 2);
        colourCard.addView(group);

        View divider2 = new View(this);
        divider2.setBackgroundColor(night ? Color.parseColor("#33333A") : Color.parseColor("#E8E8EC"));
        LinearLayout.LayoutParams d2lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        d2lp.topMargin = dp(4);
        d2lp.bottomMargin = dp(10);
        colourCard.addView(divider2, d2lp);

        LinearLayout sliderRow = new LinearLayout(this);
        sliderRow.setOrientation(LinearLayout.HORIZONTAL);
        sliderRow.setGravity(Gravity.CENTER_VERTICAL);
        sliderRow.setPadding(dp(10), 0, dp(10), 0);
        TextView pct = text(opacity + "%", 16, fg, true);
        pct.setWidth(dp(56));
        sliderRow.addView(pct);
        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        seek.setProgress(opacity);
        sliderRow.addView(seek, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        colourCard.addView(sliderRow);

        Runnable refreshPreview = () -> {
            boolean w = group.getCheckedRadioButtonId() == 1;
            int alpha = Math.round(255f * seek.getProgress() / 100f);
            int base = w ? Color.WHITE : Color.BLACK;
            GradientDrawable d = new GradientDrawable();
            d.setColor(Color.argb(Math.max(alpha, 40), Color.red(base), Color.green(base), Color.blue(base)));
            d.setCornerRadius(dp(24));
            preview.setBackground(d);
            int pfg = w ? Color.parseColor("#222222") : Color.WHITE;
            pTitle.setTextColor(pfg);
            pArtist.setTextColor(pfg);
            pControls.setTextColor(pfg);
            pRow.setTextColor(pfg);
        };
        group.setOnCheckedChangeListener((g, id) -> refreshPreview.run());
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                pct.setText(p + "%");
                refreshPreview.run();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        refreshPreview.run();

        // Match with Dark mode card.
        LinearLayout matchCard = new LinearLayout(this);
        matchCard.setOrientation(LinearLayout.HORIZONTAL);
        matchCard.setGravity(Gravity.CENTER_VERTICAL);
        matchCard.setBackground(cardBg(card));
        matchCard.setPadding(dp(20), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams matchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        matchLp.topMargin = dp(16);
        root.addView(matchCard, matchLp);
        TextView matchLabel = text("Match with Dark mode", 16, fg, false);
        matchCard.addView(matchLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch match = new Switch(this);
        match.setChecked(matchDark);
        match.setShowText(false);
        matchCard.addView(match);
        matchCard.setOnClickListener(v -> match.setChecked(!match.isChecked()));

        // Cancel / Done.
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(28);
        root.addView(buttons, btnLp);

        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setTextColor(fg);
        cancel.setBackgroundColor(Color.TRANSPARENT);
        cancel.setOnClickListener(v -> finish());
        buttons.addView(cancel);

        Button done = new Button(this);
        done.setText("Done");
        done.setTextColor(Color.WHITE);
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setColor(accent);
        doneBg.setCornerRadius(dp(999));
        done.setBackground(doneBg);
        done.setPadding(dp(28), 0, dp(28), 0);
        done.setOnClickListener(v -> {
            sp.edit()
                .putBoolean("color_" + widgetId, group.getCheckedRadioButtonId() == 1)
                .putInt("opacity_" + widgetId, seek.getProgress())
                .putBoolean("matchDark_" + widgetId, match.isChecked())
                .apply();
            AppWidgetManager mgr = AppWidgetManager.getInstance(this);
            TuneShelfWidget.updateWidget(this, mgr, widgetId);
            Intent result = new Intent();
            result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
            setResult(RESULT_OK, result);
            finish();
        });
        buttons.addView(done);

        setContentView(scroll);
    }
}
