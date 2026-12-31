package dev.polychromatic.tuneshelf;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class WidgetConfigActivity extends Activity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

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

        SharedPreferences sp = TuneShelfWidget.prefs(this);
        boolean white = sp.getBoolean("color_" + widgetId, false);
        int opacity = sp.getInt("opacity_" + widgetId, 20);
        boolean matchDark = sp.getBoolean("matchDark_" + widgetId, false);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.parseColor("#F2F2F4"));

        TextView title = new TextView(this);
        title.setText("TuneShelf");
        title.setTextSize(22);
        title.setTextColor(Color.BLACK);
        root.addView(title);

        TextView label = new TextView(this);
        label.setText("Background colour");
        label.setTextSize(14);
        label.setPadding(0, pad, 0, pad / 2);
        root.addView(label);

        RadioGroup group = new RadioGroup(this);
        RadioButton whiteBtn = new RadioButton(this);
        whiteBtn.setText("White");
        whiteBtn.setId(1);
        RadioButton blackBtn = new RadioButton(this);
        blackBtn.setText("Black");
        blackBtn.setId(2);
        group.addView(whiteBtn);
        group.addView(blackBtn);
        group.check(white ? 1 : 2);
        root.addView(group);

        TextView pct = new TextView(this);
        pct.setText(opacity + "%");
        pct.setTextSize(16);
        pct.setPadding(0, pad, 0, 0);
        root.addView(pct);

        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        seek.setProgress(opacity);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                pct.setText(p + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(seek);

        Switch match = new Switch(this);
        match.setText("Match with Dark mode");
        match.setChecked(matchDark);
        match.setPadding(0, pad, 0, pad);
        root.addView(match);

        Button done = new Button(this);
        done.setText("Done");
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.END;
        root.addView(done, lp);

        setContentView(root);
    }
}
