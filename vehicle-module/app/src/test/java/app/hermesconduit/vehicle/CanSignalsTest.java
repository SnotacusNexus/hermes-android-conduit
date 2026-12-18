package app.hermesconduit.vehicle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CanSignalsTest {
    @Test
    public void closedDoorFrameIsZero() {
        // observed parked frame: 2e 24 02 01 00 d8
        assertEquals(0, CanSignals.doorsFrom24((byte) 0x01));
        assertEquals("none", CanSignals.doorNames(0));
    }

    @Test
    public void driverDoorOpenIsFrontLeft() {
        // observed when the driver door opened: 2e 24 02 41 00 98
        int d = CanSignals.doorsFrom24((byte) 0x41);
        assertEquals(CanSignals.DOOR_FL, d);
        assertEquals("FL", CanSignals.doorNames(d));
    }

    @Test
    public void allBitsMapToTheirViews() {
        assertEquals(CanSignals.DOOR_FR, CanSignals.doorsFrom24((byte) 0x80));
        assertEquals(CanSignals.DOOR_RL, CanSignals.doorsFrom24((byte) 0x10));
        assertEquals(CanSignals.DOOR_RR, CanSignals.doorsFrom24((byte) 0x20));
        assertEquals(CanSignals.DOOR_BACK, CanSignals.doorsFrom24((byte) 0x08));
        assertEquals(CanSignals.DOOR_BACK2, CanSignals.doorsFrom24((byte) 0x04));
        assertEquals(CanSignals.DOOR_FL | CanSignals.DOOR_RR,
                CanSignals.doorsFrom24((byte) 0x61));
    }

    @Test
    public void decodeProducesSignalLine() {
        CanboxParser.Frame f = CanboxParser.parse(CanboxParser.unhex("2e2402410098"));
        assertEquals("doors=FL (0x41)", CanSignals.decode(f));
        assertNull(CanSignals.decode(CanboxParser.parse(CanboxParser.unhex("2e21020000dc"))));
    }
}
