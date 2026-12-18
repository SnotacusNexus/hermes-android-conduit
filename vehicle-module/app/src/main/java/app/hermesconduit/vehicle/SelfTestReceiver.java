package app.hermesconduit.vehicle;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Debug helper: receives -a app.hermesconduit.vehicle.SELFTEST (-p app.hermesconduit.vehicle)
 * with --es hex <frame>, and self-broadcasts it as xy.auto.canbus.RX_DATA_CON KEY_RXDATA
 * so the service's real parse path runs.
 */
public class SelfTestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String hex = intent.getStringExtra("hex");
        byte[] frame;
        if (hex != null && !hex.trim().isEmpty()) {
            frame = CanboxParser.unhex(hex);
        } else {
            // valid 0x21 (AC) frame: 2e 21 02 00 00 + checksum
            frame = CanboxParser.build(0x21, new byte[]{0x00, 0x00});
        }
        if (frame == null) {
            Log.w(VehicleService.TAG, "SELFTEST bad hex");
            return;
        }
        Intent out = new Intent("xy.auto.canbus.RX_DATA_CON");
        out.putExtra("KEY_RXDATA", frame);
        context.sendBroadcast(out);
        Log.i(VehicleService.TAG, "SELFTEST sent RX_DATA_CON hex=" + CanboxParser.hex(frame));
    }
}
