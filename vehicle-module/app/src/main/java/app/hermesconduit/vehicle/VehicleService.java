package app.hermesconduit.vehicle;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Foreground service: runtime BroadcastReceiver on the xygala canbus broadcasts
 * (RX_DATA_CON primary read path) + the conduit_push device-channel long-poll.
 */
public class VehicleService extends Service {
    public static final String TAG = "VEHICLE";
    public static final String PREFS = "config";
    public static final String CHANNEL_ID = "vehicle";

    private static final String[] ACTIONS = {
            "xy.auto.canbus.RX_DATA_CON",
            "xy.auto.canbus.RX_AIR_CON",
            "xy.auto.canbus.RX_OUTTEMP_CON",
            "canbus.intent.action.key",
            "canbus.intent.action.cmd",
    };

    private BroadcastReceiver receiver;
    private volatile boolean running = false;
    private Thread loop;
    private SharedPreferences prefs;
    private DeviceClient client;
    private String clientBase = "";
    private boolean loggedIn = false;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        createChannel();
        startForeground(1, buildNotification());
        registerCanReceivers();
        CanState.setService("running", "starting", prefs.getString("device_id", "q91-headunit"));
        running = true;
        loop = new Thread(this::runLoop, "vehicle-device-channel");
        loop.setDaemon(true);
        loop.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (loop != null) loop.interrupt();
        if (receiver != null) {
            try {
                unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
            receiver = null;
        }
        CanState.setReceivers("", 0);
        CanState.setService("stopped", CanState.getGatewayState(), null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Vehicle module",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Canbox capture and device channel");
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        return b.setContentTitle("Hermes Vehicle")
                .setContentText("Canbox capture + device channel")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void registerCanReceivers() {
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                handleBroadcast(intent);
            }
        };
        IntentFilter filter = new IntentFilter();
        for (String a : ACTIONS) filter.addAction(a);
        filter.setPriority(1000);
        registerReceiver(receiver, filter);
        List<String> names = new ArrayList<>();
        for (String a : ACTIONS) names.add(a.substring(a.lastIndexOf('.') + 1));
        CanState.setReceivers(join(names, ","), ACTIONS.length);
        Log.i(TAG, "ARMED receivers=" + ACTIONS.length + " " + join(names, ","));
    }

    private void handleBroadcast(Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if ("xy.auto.canbus.RX_DATA_CON".equals(action)) {
            byte[] raw = intent.getByteArrayExtra("KEY_RXDATA");
            if (raw == null) return;
            Log.i(TAG, "RX_DATA_CON len=" + raw.length + " hex=" + CanboxParser.hex(raw));
            CanState.onRawFrame(this, raw);
        } else if ("xy.auto.canbus.RX_AIR_CON".equals(action)) {
            byte[] data = intent.getByteArrayExtra("KEY_DATA");
            int user = intent.getIntExtra("KEY_USER", -1);
            CanState.onSupplemental("RX_AIR_CON", "user=" + user + " hex=" + CanboxParser.hex(data));
        } else if ("xy.auto.canbus.RX_OUTTEMP_CON".equals(action)) {
            String s = intent.getStringExtra("KEY_OUTTEMPDATA");
            CanState.onSupplemental("RX_OUTTEMP_CON", s == null ? "" : s);
        } else if ("canbus.intent.action.key".equals(action)) {
            byte[] data = intent.getByteArrayExtra("canbus_key");
            CanState.onSupplemental("KEY", CanboxParser.hex(data));
        } else if ("canbus.intent.action.cmd".equals(action)) {
            byte[] data = intent.getByteArrayExtra("mcu_cmd");
            CanState.onSupplemental("CMD", CanboxParser.hex(data));
        }
    }

    private void runLoop() {
        long backoff = 1000;
        String deviceId = prefs.getString("device_id", "q91-headunit");
        String deviceName = prefs.getString("device_name", "Q91 Head Unit");
        String model = Build.MODEL == null ? "Q91" : Build.MODEL;
        String androidVer = Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")";
        while (running) {
            try {
                boolean enabled = prefs.getBoolean("enabled", true);
                String base = prefs.getString("base_url", "").trim();
                String user = prefs.getString("username", "").trim();
                String pass = prefs.getString("password", "");
                if (!enabled || base.isEmpty()) {
                    CanState.setService("running", "disabled — configure gateway in app", deviceId);
                    sleep(2000);
                    continue;
                }
                if (client == null || !base.equals(clientBase)) {
                    client = new DeviceClient(base);
                    clientBase = base;
                    loggedIn = false;
                }
                if (!loggedIn) {
                    CanState.setService("running", "logging in…", deviceId);
                    int code = client.login(user, pass);
                    if (code != 200) {
                        CanState.setGateway("login failed HTTP " + code);
                        sleep(backoff);
                        backoff = Math.min(backoff * 2, 15000);
                        continue;
                    }
                    loggedIn = true;
                }
                JSONObject obj = client.next(deviceId, deviceName, model, androidVer, "0", "vehicle", 25);
                backoff = 1000;
                CanState.setGateway("online — waiting for ops");
                CanState.setService("running", null, deviceId);
                JSONArray requests = obj.optJSONArray("requests");
                if (requests == null) continue;
                for (int i = 0; i < requests.length() && running; i++) {
                    JSONObject req = requests.optJSONObject(i);
                    if (req == null) continue;
                    String rid = req.optString("id", "");
                    String op = req.optString("op", "");
                    JSONObject args = req.optJSONObject("args");
                    if (args == null) args = new JSONObject();
                    if (rid.isEmpty()) continue;
                    CanState.setGateway("online — running " + op);
                    long started = System.currentTimeMillis();
                    boolean ok = true;
                    String out = "";
                    String err = "";
                    try {
                        out = execute(op, args, deviceId);
                    } catch (Throwable t) {
                        ok = false;
                        err = String.valueOf(t.getMessage());
                        Log.w(TAG, "op failed: " + op, t);
                    }
                    long ms = System.currentTimeMillis() - started;
                    boolean posted = false;
                    for (int attempt = 0; attempt < 2 && !posted; attempt++) {
                        try {
                            posted = client.postResult(deviceId, rid, ok, out, err, ms);
                        } catch (Exception e) {
                            Log.w(TAG, "postResult failed: " + e.getMessage());
                        }
                    }
                    CanState.setGateway("online — last op " + op + " ok=" + ok + " ms=" + ms);
                    Log.i(TAG, "OP " + op + " ok=" + ok + " ms=" + ms + " posted=" + posted);
                }
            } catch (DeviceClient.HttpStatusException e) {
                if (e.code == 401 || e.code == 403) {
                    loggedIn = false;
                    CanState.setGateway("session expired (HTTP " + e.code + "), re-login");
                } else {
                    CanState.setGateway("gateway error HTTP " + e.code);
                    sleep(backoff);
                    backoff = Math.min(backoff * 2, 15000);
                }
            } catch (Exception e) {
                if (running) {
                    CanState.setGateway("offline: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                    Log.w(TAG, "channel loop: " + e.getMessage());
                    sleep(backoff);
                    backoff = Math.min(backoff * 2, 15000);
                }
            }
        }
    }

    private String execute(String op, JSONObject args, String deviceId) throws Exception {
        String action;
        if ("vehicle".equals(op)) {
            action = args.optString("action", "status");
        } else if (op != null && op.startsWith("vehicle.")) {
            action = op.substring("vehicle.".length());
        } else {
            throw new IllegalArgumentException("unsupported op: " + op);
        }
        int limit = args.optInt("limit", 40);
        if (limit < 1) limit = 1;
        if (limit > 200) limit = 200;
        switch (action) {
            case "status":
                return statusText(deviceId);
            case "read":
                return CanState.readText(limit);
            case "can_monitor": {
                boolean enable = args.has("enable") ? args.optBoolean("enable", true) : true;
                CanState.setMonitorEnabled(enable);
                return CanState.canMonitorText(enable, limit);
            }
            default:
                throw new IllegalArgumentException("unknown vehicle action: " + action);
        }
    }

    private String statusText(String deviceId) {
        String canbusStr = null;
        try {
            canbusStr = Settings.System.getString(getContentResolver(), "canbus_str");
        } catch (Exception ignored) {
        }
        if (canbusStr == null || canbusStr.trim().isEmpty() || "null".equals(canbusStr.trim())) {
            canbusStr = shellSettings("canbus_str");
        }
        String version = "";
        int versionCode = 0;
        try {
            PackageInfo pi = getPackageManager().getPackageInfo("com.xygala.canbus", 0);
            version = pi.versionName == null ? "" : pi.versionName;
            versionCode = pi.versionCode;
        } catch (Exception ignored) {
        }
        String profile = "";
        if (canbusStr != null && !canbusStr.isEmpty()) {
            String s = canbusStr.trim();
            int idx = s.indexOf("--");
            profile = idx > 0 ? s.substring(0, idx) : s;
        }
        String protocolId = null;
        if (profile.contains("Jeep Cherokee")) {
            protocolId = "2008004 (0x1ea3c4)";
        }
        CanState.setService("running", null, deviceId);
        return CanState.statusText(this, canbusStr, version, versionCode, profile, protocolId);
    }

    private String shellSettings(String key) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", "settings get system " + key});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line = r.readLine();
            p.waitFor();
            if (line == null) return null;
            line = line.trim();
            return "null".equals(line) ? null : line;
        } catch (Exception e) {
            return null;
        }
    }

    private static String join(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(s);
        }
        return sb.toString();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
