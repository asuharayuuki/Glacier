package app.glacier.tile

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import app.glacier.GlacierApp
import app.glacier.data.QuickTile
import app.glacier.data.TileAction

/**
 * Keeps the system's view of the tiles in step with the configured ones. All are "active" tiles:
 * the system starts Glacier for them only when one is tapped or [refresh] asks for it, not each
 * time the quick settings open, and lets go of it shortly afterwards.
 */
object QuickTiles {

    private val services: List<Class<out CustomTile>> = listOf(
        CustomTile1::class.java, CustomTile2::class.java, CustomTile3::class.java, CustomTile4::class.java,
        CustomTile5::class.java, CustomTile6::class.java, CustomTile7::class.java, CustomTile8::class.java,
    )

    fun component(context: Context, slot: Int) = ComponentName(context, services[slot - 1])

    fun openGlacier(context: Context) = ComponentName(context, OpenGlacierTile::class.java)

    /** Offers exactly the configured tiles in the system's tile editor. */
    fun sync(app: GlacierApp) {
        val pm = app.packageManager
        val used = app.store.tiles.value.map { it.slot }.toSet()
        for (slot in 1..QuickTile.MAX_TILES) {
            val state = if (slot in used) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            val component = component(app, slot)
            if (pm.getComponentEnabledSetting(component) != state) {
                pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            }
        }
    }

    /** Has the system fetch the current look of [tiles] (those the user placed in the panel). */
    fun refresh(app: GlacierApp, tiles: List<QuickTile> = app.store.tiles.value) =
        tiles.forEach { requestUpdate(app, component(app, it.slot)) }

    fun requestUpdate(context: Context, component: ComponentName) {
        runCatching { TileService.requestListeningState(context, component) }
    }

    /** The name [tile] shows. Must be called off the main thread. */
    fun label(app: GlacierApp, tile: QuickTile): String = tile.label.ifBlank {
        when (val a = tile.action) {
            TileAction.FreezeAll -> "すべて凍結"
            TileAction.UnfreezeAll -> "すべて解凍"
            is TileAction.App -> app.apps.load(a.packageName)?.label ?: a.packageName
            is TileAction.Shortcut -> app.store.shortcut(a.id)?.let { app.labels.displayName(it) } ?: "ショートカット"
        }
    }

    /** False if the app or shortcut [tile] stands for is gone. Must be called off the main thread. */
    fun isAvailable(app: GlacierApp, tile: QuickTile): Boolean = when (val a = tile.action) {
        is TileAction.App -> app.apps.applicationInfo(a.packageName) != null
        is TileAction.Shortcut -> app.store.shortcut(a.id) != null
        else -> true
    }

    /** Asks the user, in a system dialog, to put a tile into the panel. [onMessage] tells how it went. */
    @RequiresApi(33)
    fun requestAdd(context: Context, component: ComponentName, label: String, icon: Bitmap, onMessage: (String) -> Unit) {
        val executor = ContextCompat.getMainExecutor(context)
        runCatching {
            context.getSystemService(StatusBarManager::class.java)
                .requestAddTileService(component, label, Icon.createWithBitmap(icon), executor) { result ->
                    when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> onMessage("クイック設定に追加しました")
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> onMessage("すでにクイック設定にあります")
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                        else -> onMessage(ADD_FAILED)
                    }
                }
        }.onFailure { onMessage(ADD_FAILED) }
    }

    /** Whether [requestAdd] exists; before Android 13 only the panel's own editor can add tiles. */
    val canRequestAdd: Boolean get() = Build.VERSION.SDK_INT >= 33

    private const val ADD_FAILED = "追加できませんでした。クイック設定パネルの編集画面から追加してください"
}
