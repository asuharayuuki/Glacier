package app.glacier.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.glacier.GlacierApp
import app.glacier.R
import app.glacier.data.TileAction
import app.glacier.notify.NotificationActionReceiver
import app.glacier.shortcut.LauncherShortcuts
import app.glacier.shortcut.ShortcutActivity
import app.glacier.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The process must not end itself while the system is bound to a tile (it would be restarted), and
 * should end once it lets go: the lifetime of the service counts as work.
 */
abstract class GlacierTileService : TileService() {

    protected val app: GlacierApp get() = GlacierApp.get(this)

    override fun onCreate() {
        super.onCreate()
        app.beginWork()
    }

    override fun onDestroy() {
        app.endWork()
        super.onDestroy()
    }

    /** Just placed in the panel: it shows only what the manifest says until it is updated. */
    override fun onTileAdded() = QuickTiles.requestUpdate(this, ComponentName(this, javaClass))

    /** Closes the panel and starts [intent], after unlocking the device if it is locked. */
    protected fun open(intent: Intent, requestCode: Int) {
        if (isLocked) unlockAndRun { start(intent, requestCode) } else start(intent, requestCode)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun start(intent: Intent, requestCode: Int) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** The tile that is always there and opens Glacier's main screen. */
class OpenGlacierTile : GlacierTileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.tile_open)
            icon = Icon.createWithResource(this@OpenGlacierTile, R.drawable.ic_ac_unit)
            updateTile()
        }
    }

    override fun onClick() = open(Intent(this, MainActivity::class.java), requestCode = 0)
}

/** The tile configured for [slot]; see [app.glacier.data.QuickTile]. */
abstract class CustomTile(private val slot: Int) : GlacierTileService() {

    private var update: Job? = null

    override fun onStartListening() {
        val app = app
        update?.cancel()
        update = app.scope.launch {
            val config = app.store.tile(slot)
            val look = config?.let {
                withContext(Dispatchers.IO) {
                    Triple(QuickTiles.label(app, it), TileIcons.load(app, it), QuickTiles.isAvailable(app, it))
                }
            }
            qsTile?.apply {
                state = if (look?.third == true) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (look != null) {
                    label = look.first
                    contentDescription = look.first
                    icon = Icon.createWithBitmap(look.second)
                }
                if (Build.VERSION.SDK_INT >= 29) subtitle = config?.subtitle?.ifBlank { null }
                updateTile()
            }
        }
    }

    override fun onDestroy() {
        update?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        when (val a = app.store.tile(slot)?.action ?: return) {
            // Works on the lock screen too, like the notification's button; the others need unlocking.
            TileAction.FreezeAll -> broadcast(NotificationActionReceiver.ACTION_FREEZE_ALL)
            TileAction.UnfreezeAll -> {
                val run = Runnable { broadcast(NotificationActionReceiver.ACTION_UNFREEZE_ALL) }
                if (isLocked) unlockAndRun(run) else run.run()
            }
            is TileAction.App -> open(shortcutIntent().putExtra(LauncherShortcuts.EXTRA_PACKAGE, a.packageName), slot)
            is TileAction.Shortcut -> open(shortcutIntent().putExtra(LauncherShortcuts.EXTRA_SHORTCUT_ID, a.id), slot)
        }
    }

    private fun broadcast(action: String) =
        sendBroadcast(Intent(this, NotificationActionReceiver::class.java).setAction(action))

    private fun shortcutIntent() = Intent(LauncherShortcuts.ACTION_RUN).setClass(this, ShortcutActivity::class.java)
}

class CustomTile1 : CustomTile(1)
class CustomTile2 : CustomTile(2)
class CustomTile3 : CustomTile(3)
class CustomTile4 : CustomTile(4)
class CustomTile5 : CustomTile(5)
class CustomTile6 : CustomTile(6)
class CustomTile7 : CustomTile(7)
class CustomTile8 : CustomTile(8)

/**
 * Before Android 14 the system forgets the icons of active tiles when it restarts and does not ask
 * for them again, so they are sent once after booting. Disabled on later versions.
 */
class TileBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = GlacierApp.get(context)
        app.beginWork()
        QuickTiles.requestUpdate(app, QuickTiles.openGlacier(app))
        QuickTiles.refresh(app)
        app.endWork()
    }
}
