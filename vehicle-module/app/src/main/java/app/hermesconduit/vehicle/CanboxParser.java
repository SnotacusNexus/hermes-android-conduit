package app.hermesconduit.vehicle;

import java.util.Locale;

/**
 * Parser for the xygala 9.13.0 {@code canbox_rx_uart} wire framer
 * (docs/HEADUNIT_VEHICLE_MODULE.md §12.2): {@code 2E | b1 | len | payload[len] | checksum}.
 *
 * <p>Measured from {@code CanbusSerial.canbox_rx_uart()}: {@code b1} seeds the checksum,
 * {@code len} is added to it, then each payload byte is added; the final byte equals
 * {@code (~sum) & 0xff}. The frame handed on is {@code 2E .. checksum} inclusive.
 */
public final class CanboxParser {
    public static final int SYNC = 0x2e;
    /** The host parser drops frames longer than 100 bytes. */
    public static final int MAX_FRAME = 100;

    private CanboxParser() {}

    public static final class Frame {
        public final int type;
        public final int payloadLen;
        public final byte[] raw;
        public final long ts;

        Frame(int type, int payloadLen, byte[] raw, long ts) {
            this.type = type;
            this.payloadLen = payloadLen;
            this.raw = raw;
            this.ts = ts;
        }

        public String hex() {
            return CanboxParser.hex(raw);
        }
    }

    /** Parses and verifies one raw frame; returns null when the sync/length/checksum is bad. */
    public static Frame parse(byte[] raw) {
        return parse(raw, System.currentTimeMillis());
    }

    public static Frame parse(byte[] raw, long ts) {
        if (raw == null || raw.length < 4 || raw.length > MAX_FRAME) return null;
        if ((raw[0] & 0xff) != SYNC) return null;
        int len = raw[2] & 0xff;
        int total = 4 + len;
        if (raw.length < total) return null;
        int sum = (raw[1] & 0xff) + (raw[2] & 0xff);
        for (int i = 0; i < len; i++) sum += raw[3 + i] & 0xff;
        int expected = (~sum) & 0xff;
        if ((raw[3 + len] & 0xff) != expected) return null;
        byte[] copy = new byte[total];
        System.arraycopy(raw, 0, copy, 0, total);
        return new Frame(raw[1] & 0xff, len, copy, ts);
    }

    /** Builds a valid frame (type = byte[1], payload = bytes after len). */
    public static byte[] build(int type, byte[] payload) {
        int len = payload == null ? 0 : payload.length;
        byte[] out = new byte[4 + len];
        out[0] = (byte) SYNC;
        out[1] = (byte) type;
        out[2] = (byte) len;
        int sum = (type & 0xff) + len;
        for (int i = 0; i < len; i++) {
            out[3 + i] = payload[i];
            sum += payload[i] & 0xff;
        }
        out[3 + len] = (byte) ((~sum) & 0xff);
        return out;
    }

    public static String hex(byte[] b) {
        if (b == null) return "";
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xff));
        return sb.toString();
    }

    public static byte[] unhex(String s) {
        if (s == null) return null;
        String t = s.replaceAll("\\s+", "");
        if (t.length() % 2 != 0) return null;
        byte[] out = new byte[t.length() / 2];
        try {
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) Integer.parseInt(t.substring(i * 2, i * 2 + 2), 16);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }
}
