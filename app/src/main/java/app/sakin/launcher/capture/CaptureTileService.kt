package app.sakin.launcher.capture

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.sakin.launcher.CaptureActivity
import app.sakin.launcher.R

/**
 * The "Capture" Quick Settings tile. Tap opens the Capture pop-up. Long-press is handled by Android itself:
 * it opens [CaptureActivity] (declared for QS_TILE_PREFERENCES), which turns it into `start_voice = true`.
 */
class CaptureTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Capture"
            icon = Icon.createWithResource(this@CaptureTileService, R.drawable.ic_tile_capture)
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { open() } else open()
    }

    @Suppress("DEPRECATION")
    private fun open() {
        val intent = CaptureActivity.intent(this)
        // Android 14 replaced startActivityAndCollapse(Intent) with a PendingIntent version.
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
        } else startActivityAndCollapse(intent)
    }
}
