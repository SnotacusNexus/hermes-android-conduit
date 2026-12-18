package app.hermesconduit.vehicle;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One-screen control panel: gateway config, service start/stop, capture status. */
public class MainActivity extends Activity {
    private EditText baseUrl, username, password, deviceId;
    private CheckBox enabled;
    private TextView status;
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            status.setText(uiStatus());
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(VehicleService.PREFS, MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        baseUrl = field("Base URL", "https://hermes-web.gophernuttz.us", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        username = field("Username", "", InputType.TYPE_CLASS_TEXT);
        password = field("Password", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        deviceId = field("Device id", "q91-headunit", InputType.TYPE_CLASS_TEXT);
        enabled = new CheckBox(this);
        enabled.setText("Enable device channel");
        enabled.setChecked(prefs.getBoolean("enabled", true));

        root.addView(label("Base URL"));
        root.addView(baseUrl);
        root.addView(label("Username"));
        root.addView(username);
        root.addView(label("Password"));
        root.addView(password);
        root.addView(label("Device id"));
        root.addView(deviceId);
        root.addView(enabled);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button start = new Button(this);
        start.setText("Save + Start");
        start.setOnClickListener(v -> {
            save();
            Intent svc = new Intent(this, VehicleService.class);
            startForegroundService(svc);
            status.setText(uiStatus());
        });
        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> {
            save();
            stopService(new Intent(this, VehicleService.class));
        });
        buttons.addView(start);
        buttons.addView(stop);
        root.addView(buttons);

        Button selftest = new Button(this);
        selftest.setText("Inject test canbox frame");
        selftest.setOnClickListener(v -> injectTest());
        root.addView(selftest);

        status = new TextView(this);
        status.setTypeface(android.graphics.Typeface.MONOSPACE);
        status.setTextSize(11);
        status.setText(uiStatus());
        root.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        load();
        applyIntentExtras(getIntent());
        handler.post(refresh);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyIntentExtras(intent);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(refresh);
        super.onDestroy();
    }

    private EditText field(String hint, String def, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setText(def);
        e.setSingleLine(true);
        return e;
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        return t;
    }

    private void load() {
        baseUrl.setText(prefs.getString("base_url", "https://hermes-web.gophernuttz.us"));
        username.setText(prefs.getString("username", ""));
        password.setText(prefs.getString("password", ""));
        deviceId.setText(prefs.getString("device_id", "q91-headunit"));
        enabled.setChecked(prefs.getBoolean("enabled", true));
    }

    private void save() {
        prefs.edit()
                .putString("base_url", baseUrl.getText().toString().trim())
                .putString("username", username.getText().toString().trim())
                .putString("password", password.getText().toString())
                .putString("device_id", deviceId.getText().toString().trim().isEmpty()
                        ? "q91-headunit" : deviceId.getText().toString().trim())
                .putBoolean("enabled", enabled.isChecked())
                .apply();
    }

    /** Seed config through `am start` extras: --es url ... --es user ... --es pass ... --ez autostart true */
    private void applyIntentExtras(Intent intent) {
        if (intent == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        boolean changed = false;
        if (intent.hasExtra("url")) { ed.putString("base_url", intent.getStringExtra("url").trim()); changed = true; }
        if (intent.hasExtra("base_url")) { ed.putString("base_url", intent.getStringExtra("base_url").trim()); changed = true; }
        if (intent.hasExtra("user")) { ed.putString("username", intent.getStringExtra("user").trim()); changed = true; }
        if (intent.hasExtra("username")) { ed.putString("username", intent.getStringExtra("username").trim()); changed = true; }
        if (intent.hasExtra("pass")) { ed.putString("password", intent.getStringExtra("pass")); changed = true; }
        if (intent.hasExtra("password")) { ed.putString("password", intent.getStringExtra("password")); changed = true; }
        if (intent.hasExtra("device_id")) { ed.putString("device_id", intent.getStringExtra("device_id").trim()); changed = true; }
        if (changed) ed.apply();
        if (intent.getBooleanExtra("autostart", false)) {
            Intent svc = new Intent(this, VehicleService.class);
            startForegroundService(svc);
        }
        if (intent.getBooleanExtra("selftest", false)) injectTest();
    }

    private void injectTest() {
        byte[] frame = CanboxParser.build(0x21, new byte[]{0x00, 0x00});
        Intent out = new Intent("xy.auto.canbus.RX_DATA_CON");
        out.putExtra("KEY_RXDATA", frame);
        sendBroadcast(out);
    }

    private String uiStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("service=").append(CanState.getServiceState()).append('\n');
        sb.append("gateway=").append(CanState.getGatewayState()).append('\n');
        sb.append("receivers=").append(CanState.getReceiversCount()).append('\n');
        sb.append("monitor=").append(CanState.isMonitorEnabled() ? "on" : "off").append('\n');
        sb.append("frames_total=").append(CanState.getFramesTotal())
          .append(" invalid=").append(CanState.getFramesInvalid()).append('\n');
        long last = CanState.getLastFrameMs();
        sb.append("last_frame=").append(last == 0 ? "none" : ((System.currentTimeMillis() - last) / 1000) + "s ago").append('\n');
        sb.append("device=").append(CanState.getDeviceId()).append('\n');
        String read = CanState.readText(10);
        if (!read.isEmpty()) sb.append('\n').append(read);
        return sb.toString();
    }
}
