package app.hermesconduit.vehicle;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CanboxParserTest {
    @Test
    public void buildsAndParsesValidFrame() {
        byte[] frame = CanboxParser.build(0x21, new byte[]{0x01, 0x02, 0x03});
        assertEquals(0x2e, frame[0] & 0xff);
        assertEquals(0x21, frame[1] & 0xff);
        assertEquals(3, frame[2] & 0xff);
        CanboxParser.Frame parsed = CanboxParser.parse(frame);
        assertNotNull(parsed);
        assertEquals(0x21, parsed.type);
        assertEquals(3, parsed.payloadLen);
        assertArrayEquals(frame, parsed.raw);
    }

    @Test
    public void checksumCoversTypeLenAndPayload() {
        // 2e 99 00 00: sum = 0x99 + 0 = 0x99, complement 0x66
        byte[] frame = CanboxParser.unhex("2e990066");
        CanboxParser.Frame parsed = CanboxParser.parse(frame);
        assertNotNull(parsed);
        assertEquals(0x99, parsed.type);
        assertEquals(0, parsed.payloadLen);
        assertArrayEquals(frame, parsed.raw);
    }

    @Test
    public void rejectsBadSyncChecksumAndTruncated() {
        assertNull(CanboxParser.parse(CanboxParser.unhex("2e990066".replace("2e", "2f"))));
        assertNull(CanboxParser.parse(CanboxParser.unhex("2e990067")));
        assertNull(CanboxParser.parse(CanboxParser.unhex("2e9900")));
        assertNull(CanboxParser.parse(null));
        assertNull(CanboxParser.parse(new byte[]{0x2e, 0x21}));
    }

    @Test
    public void rejectsPayloadWithWrongChecksum() {
        byte[] good = CanboxParser.build(0x21, new byte[]{0x10, 0x20});
        byte[] bad = good.clone();
        bad[bad.length - 1] ^= 0x01;
        assertNull(CanboxParser.parse(bad));
    }

    @Test
    public void hexRoundTrip() {
        byte[] b = CanboxParser.build(0x17, new byte[]{(byte) 0x80, 0x00, (byte) 0xff});
        String hex = CanboxParser.hex(b);
        assertArrayEquals(b, CanboxParser.unhex(hex));
        assertNotNull(CanboxParser.parse(CanboxParser.unhex(hex)));
    }
}
