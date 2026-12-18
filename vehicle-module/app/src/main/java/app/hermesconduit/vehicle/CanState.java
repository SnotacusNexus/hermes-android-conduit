package app.hermesconduit.vehicle;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** In-memory capture state shared by the foreground service and the activity. */
public final class CanState {
    public static final int RING_MAX = 200;
    private static final String FILE_NAME = "last_frames.txt";

    public static final class Frame {
        public final long ts;
        public final int type;
        public final String hex;
        public final int payloadLen;

        Frame(long ts, int type, String hex, int payloadLen) {
            this.ts = ts;
            this.type = type;
            this.hex = hex;
            this.payloadLen = payloadLen;
        }
    }

    private static final Deque<Frame> RING = new ArrayDeque<>();
    private static final TreeMap<Integer, Integer> TYPE_COUNTS = new TreeMap<>();
    private static final Map<Integer, String> TYPE_LAST = new HashMap<>();
    private static final Map<String, Integer> SUPPLEMENTAL = new HashMap<>();
    private static final Map<String, String> SUPPLEMENTAL_LAST = new HashMap<>();

    private static long framesTotal = 0;
    private static long framesInvalid = 0;
    private static long lastFrameMs = 0;
    private static boolean monitorEnabled = true;
    private static int receiversRegistered = 0;
    private static String receiversList = "";
    private static String serviceState = "stopped";
    private static String gatewayState = "not started";
    private static String deviceId = "q91-headunit";

    // Decoded signal state (see CanSignals): last door mask + when it was seen.
    private static int doorMask = 0;
    private static long doorMs = 0;
    private static int doorPayload = -1;

    private CanState() {}

    public static synchronized void setService(String state, String gateway, String device) {
        serviceState = state;
        if (gateway != null) gatewayState = gateway;
        if (device != null && !device.isEmpty()) deviceId = device;
    }

    public static synchronized void setGateway(String gateway) {
        gatewayState = gateway == null ? "" : gateway;
    }

    public static synchronized void setReceivers(String list, int count) {
        receiversList = list == null ? "" : list;
        receiversRegistered = count;
    }

    public static synchronized String getServiceState() { return serviceState; }
    public static synchronized String getGatewayState() { return gatewayState; }
    public static synchronized String getReceiversList() { return receiversList; }
    public static synchronized int getReceiversCount() { return receiversRegistered; }
    public static synchronized String getDeviceId() { return deviceId; }
    public static synchronized boolean isMonitorEnabled() { return monitorEnabled; }
    public static synchronized long getFramesTotal() { return framesTotal; }
    public static synchronized long getFramesInvalid() { return framesInvalid; }
    public static synchronized long getLastFrameMs() { return lastFrameMs; }

    public static synchronized void setMonitorEnabled(boolean on) {
        monitorEnabled = on;
    }

    /** Called for every broadcast frame (byte[] payload from RX_DATA_CON). */
    public static synchronized String onRawFrame(Context ctx, byte[] raw) {
        CanboxParser.Frame parsed = CanboxParser.parse(raw);
        if (parsed == null) {
            framesInvalid++;
            return null;
        }
        framesTotal++;
        lastFrameMs = parsed.ts;
        if (!monitorEnabled) return parsed.hex();
        Frame f = new Frame(parsed.ts, parsed.type, parsed.hex(), parsed.payloadLen);
        RING.addLast(f);
        while (RING.size() > RING_MAX) RING.removeFirst();
        Integer c = TYPE_COUNTS.get(parsed.type);
        TYPE_COUNTS.put(parsed.type, c == null ? 1 : c + 1);
        TYPE_LAST.put(parsed.type, f.hex);
        if (parsed.type == CanSignals.TYPE_DOOR && parsed.raw.length >= 4) {
            doorMask = CanSignals.doorsFrom24(parsed.raw[3]);
            doorPayload = parsed.raw[3] & 0xff;
            doorMs = parsed.ts;
        }
        persist(ctx);
        return f.hex;
    }

    /** Supplemental broadcasts: RX_AIR_CON, RX_OUTTEMP_CON, key, cmd. */
    public static synchronized void onSupplemental(String tag, String detail) {
        Integer c = SUPPLEMENTAL.get(tag);
        SUPPLEMENTAL.put(tag, c == null ? 1 : c + 1);
        if (detail != null && !detail.isEmpty()) SUPPLEMENTAL_LAST.put(tag, detail);
    }

    private static void persist(Context ctx) {
        if (ctx == null) return;
        try {
            File file = new File(ctx.getFilesDir(), FILE_NAME);
            StringBuilder sb = new StringBuilder();
            for (Frame f : RING) {
                sb.append(f.ts).append(' ').append(String.format(java.util.Locale.US, "0x%02x", f.type))
                  .append(' ').append(f.hex).append('\n');
            }
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized void clear(Context ctx) {
        RING.clear();
        TYPE_COUNTS.clear();
        TYPE_LAST.clear();
        SUPPLEMENTAL.clear();
        SUPPLEMENTAL_LAST.clear();
        framesTotal = 0;
        framesInvalid = 0;
        lastFrameMs = 0;
        doorMask = 0;
        doorPayload = -1;
        doorMs = 0;
        persist(ctx);
    }

    public static synchronized List<Frame> recent() {
        return new ArrayList<>(RING);
    }

    /** Lines for `vehicle read` / can_monitor summary. */
    public static synchronized String readText(int limit) {
        if (framesTotal == 0) {
            return "no frames — canbox not connected";
        }
        StringBuilder sb = new StringBuilder();
        if (TYPE_LAST.isEmpty()) {
            sb.append("(monitor off — no frames recorded)\n");
        } else {
            List<Integer> types = new ArrayList<>(TYPE_COUNTS.keySet());
            Collections.sort(types, (a, b) -> Integer.compare(TYPE_COUNTS.get(b), TYPE_COUNTS.get(a)));
            for (int type : types) {
                sb.append(String.format(java.util.Locale.US, "type=0x%02x n=%d last=%s",
                        type, TYPE_COUNTS.get(type), TYPE_LAST.get(type))).append('\n');
            }
        }
        addSupplemental(sb);
        addSignals(sb, System.currentTimeMillis());
        List<Frame> frames = new ArrayList<>(RING);
        int n = Math.min(Math.max(1, limit), frames.size());
        if (n > 0) {
            sb.append("recent:\n");
            for (int i = frames.size() - n; i < frames.size(); i++) {
                Frame f = frames.get(i);
                sb.append(String.format(java.util.Locale.US, "ts=%d type=0x%02x len=%d hex=%s",
                        f.ts, f.type, f.payloadLen, f.hex)).append('\n');
            }
        }
        return sb.toString().trim();
    }

    private static void addSupplemental(StringBuilder sb) {
        if (SUPPLEMENTAL.isEmpty()) return;
        sb.append("supplemental:");
        for (Map.Entry<String, Integer> e : SUPPLEMENTAL.entrySet()) {
            sb.append(' ').append(e.getKey()).append('=').append(e.getValue());
            String last = SUPPLEMENTAL_LAST.get(e.getKey());
            if (last != null) sb.append('(').append(last).append(')');
        }
        sb.append('\n');
    }

    private static void addSignals(StringBuilder sb, long now) {
        if (doorMs == 0) return;
        sb.append("doors=").append(CanSignals.doorNames(doorMask))
          .append(String.format(java.util.Locale.US, " (0x%02x, %ds ago)", doorPayload,
                  Math.max(0, (now - doorMs) / 1000)))
          .append('\n');
    }

    public static synchronized String canMonitorText(boolean enabled, int limit) {
        StringBuilder sb = new StringBuilder();
        sb.append("monitor=").append(enabled ? "on" : "off").append('\n');
        sb.append("frames_total=").append(framesTotal).append('\n');
        sb.append("frames_recorded=").append(RING.size());
        if (enabled) {
            sb.append('\n').append(readText(limit));
        }
        return sb.toString().trim();
    }

    public static synchronized String statusText(Context ctx, String canbusStr, String pkgVersion,
                                                 int pkgVersionCode, String profile, String protocolId) {
        long now = System.currentTimeMillis();
        long ageS = lastFrameMs == 0 ? -1 : (now - lastFrameMs) / 1000;
        // The profile string flips to "...--connect" when the framework's canbus monitor picks
        // up the canbox; frames themselves are event-driven (doors, AC, …), so freshness lives
        // in last_frame_age_s instead of gating connected.
        boolean connected = !(canbusStr != null && canbusStr.trim().endsWith("--disconnect"));
        StringBuilder sb = new StringBuilder();
        sb.append("device=").append(deviceId).append('\n');
        sb.append("monitor=").append(monitorEnabled ? "on" : "off").append('\n');
        sb.append("receivers=").append(receiversRegistered).append(" (");
        sb.append(receiversList.isEmpty() ? "none" : receiversList).append(")\n");
        sb.append("package=com.xygala.canbus");
        if (pkgVersion != null && !pkgVersion.isEmpty()) {
            sb.append(" version=").append(pkgVersion);
            if (pkgVersionCode > 0) sb.append(" (versionCode=").append(pkgVersionCode).append(')');
        } else {
            sb.append(" (not installed)");
        }
        sb.append('\n');
        sb.append("canbus_str=").append(canbusStr == null ? "" : canbusStr.trim()).append('\n');
        sb.append("profile=").append(profile == null ? "" : profile).append('\n');
        sb.append("protocol_id=").append(protocolId == null ? "unknown" : protocolId).append('\n');
        sb.append("canbox_connected=").append(connected).append('\n');
        sb.append("frames_total=").append(framesTotal).append('\n');
        sb.append("frames_invalid=").append(framesInvalid).append('\n');
        if (lastFrameMs == 0) {
            sb.append("last_frame_age_s=none\n");
        } else {
            sb.append("last_frame_age_s=").append(ageS).append('\n');
        }
        if (gatewayState != null && !gatewayState.isEmpty()) {
            sb.append("gateway=").append(gatewayState).append('\n');
        }
        return sb.toString().trim();
    }
}
