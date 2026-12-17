package app.hermesconduit

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile: "Talk to Hermes". Tapping it unlocks the device if needed and opens
 * MainActivity on the Local Live voice screen (action OPEN_LOCAL_LIVE). Single tile, no toggle
 * state; it is a shortcut into the app rather than an on/off switch.
 */
class ConduitTileService : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_talk_label)
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_LOCAL_LIVE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Runs once the lock screen (if any) is dismissed; no-op unlock when insecure.
        unlockAndRun {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            } catch (_: Exception) {
            }
        }
    }
}
