package hu.ulpifex.rovidzar.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import hu.ulpifex.rovidzar.MainActivity
import hu.ulpifex.rovidzar.R
import hu.ulpifex.rovidzar.settings.AppSettings

/** The quick settings tile: pauses or resumes the hiding with one tap. */
class ShortsTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (!ServiceStatus.isEnabled(this)) {
            openApp() // first the service has to be switched on in the phone's settings
            return
        }
        val settings = AppSettings(this)
        settings.enabled = !settings.enabled
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val serviceOn = ServiceStatus.isEnabled(this)
        val on = serviceOn && AppSettings(this).enabled
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when {
                    !serviceOn -> R.string.tile_needs_setup
                    on -> R.string.tile_on
                    else -> R.string.tile_paused
                },
            )
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
