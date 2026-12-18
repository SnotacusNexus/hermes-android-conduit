package app.hermesconduit.vehicle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decoders for the XINPU Jeep Cherokee profile (protocol id 0x1ea3c4 = 2008004), recovered
 * from CanBus.apk 9.13.0 smali: {@code CanbusDoor.RxData} sparse-switch case
 * {@code 0x1ea3c4 -> :sswitch_3c} and {@code CanbusDoor.RxData_Door(int)}.
 *
 * <p>Verified live on a Jeep Cherokee: opening the driver door toggles the 0x24 frame payload
 * between 0x01 (closed) and 0x41 (front-left open).
 *
 * <pre>
 * 0x24 frame (len 2):  2e 24 02 &lt;p0&gt; &lt;p1&gt; &lt;cs&gt;
 * payload[0] bits    ->  RxData_Door(da) bit  ->  view
 *   0x40  front-left  ->  0x80                ->  v_doorfl
 *   0x80  front-right ->  0x40                ->  v_doorfr
 *   0x10  rear-left   ->  0x20                ->  v_doorrl
 *   0x20  rear-right  ->  0x10                ->  v_doorrr
 *   0x08  back        ->  0x08                ->  v_doorb
 *   0x04  back 2      ->  0x04                ->  v_doofb
 *   (payload is masked with 0xfc; bits 0x02/0x01 are seat belts, not decoded here)
 * </pre>
 */
public final class CanSignals {
    public static final int TYPE_DOOR = 0x24;

    public static final int DOOR_FL = 0x80;
    public static final int DOOR_FR = 0x40;
    public static final int DOOR_RL = 0x20;
    public static final int DOOR_RR = 0x10;
    public static final int DOOR_BACK = 0x08;
    public static final int DOOR_BACK2 = 0x04;

    private CanSignals() {}

    /** Maps the 0x24 frame's payload[0] byte to RxData_Door's door mask (0 = all closed). */
    public static int doorsFrom24(byte payload0) {
        int p = payload0 & 0xfc;
        int d = 0;
        if ((p & 0x40) != 0) d |= DOOR_FL;
        if ((p & 0x80) != 0) d |= DOOR_FR;
        if ((p & 0x10) != 0) d |= DOOR_RL;
        if ((p & 0x20) != 0) d |= DOOR_RR;
        if ((p & 0x08) != 0) d |= DOOR_BACK;
        if ((p & 0x04) != 0) d |= DOOR_BACK2;
        return d;
    }

    public static String doorNames(int mask) {
        if (mask == 0) return "none";
        List<String> names = new ArrayList<>();
        if ((mask & DOOR_FL) != 0) names.add("FL");
        if ((mask & DOOR_FR) != 0) names.add("FR");
        if ((mask & DOOR_RL) != 0) names.add("RL");
        if ((mask & DOOR_RR) != 0) names.add("RR");
        if ((mask & DOOR_BACK) != 0) names.add("BACK");
        if ((mask & DOOR_BACK2) != 0) names.add("BACK2");
        return join(names, ",");
    }

    /**
     * Decodes a parsed frame into a short signal line ({@code doors=FL (0x41)}) or null when
     * the frame type has no decoder yet.
     */
    public static String decode(CanboxParser.Frame f) {
        if (f == null) return null;
        byte[] raw = f.raw;
        if (f.type == TYPE_DOOR && raw.length >= 4) {
            int p0 = raw[3] & 0xff;
            int d = doorsFrom24(raw[3]);
            return String.format(Locale.US, "doors=%s (0x%02x)", doorNames(d), p0);
        }
        return null;
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts.get(i));
        }
        return sb.toString();
    }
}
