package dev.polychromatic.tuneshelf;

import android.content.SharedPreferences;
import android.os.Bundle;
import com.getcapacitor.BridgeActivity;
import java.io.PrintWriter;
import java.io.StringWriter;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                SharedPreferences sp = getSharedPreferences("crash", MODE_PRIVATE);
                sp.edit().putString("last", sw.toString()).commit();
            } catch (Exception ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
        registerPlugin(MusicPlugin.class);
        super.onCreate(savedInstanceState);
        // Edge-to-edge: app content under transparent status/nav bars.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }
}
