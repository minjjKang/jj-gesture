package io.github.minjj.oho

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class GestureTileService : TileService() {
    companion object {
        fun refresh(context: Context) {
            requestListeningState(context, ComponentName(context, GestureTileService::class.java))
        }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refresh(this)
    }

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (OverlayService.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::toggle) else toggle()
    }

    private fun toggle() {
        if (OverlayService.running) {
            OverlayService.stop(this)
        } else if (!OverlayService.start(this)) {
            openConnectionSettings()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openConnectionSettings() {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.OPEN_CONNECTION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
