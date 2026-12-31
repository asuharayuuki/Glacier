package app.glacier.shortcut

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import app.glacier.data.GlacierShortcut
import java.util.UUID

/**
 * Pins shortcuts to the launcher's home screen. Each one opens [ShortcutActivity],
 * which unfreezes what is needed and then runs the shortcut or opens the app.
 */
object LauncherShortcuts {

    const val ACTION_RUN = "app.glacier.action.RUN_SHORTCUT"
    const val EXTRA_SHORTCUT_ID = "app.glacier.extra.SHORTCUT_ID"
    const val EXTRA_PACKAGE = "app.glacier.extra.PACKAGE"

    private fun manager(context: Context) = context.getSystemService(ShortcutManager::class.java)

    fun isSupported(context: Context): Boolean = manager(context)?.isRequestPinShortcutSupported == true

    enum class PinResult { REQUESTED, UNSUPPORTED, FAILED }

    /** Asks the launcher to pin a Glacier shortcut. */
    fun pinShortcut(context: Context, shortcut: GlacierShortcut, icon: Bitmap, label: String): PinResult {
        // The system throws when asked to pin a shortcut that exists but is disabled.
        enableIfDisabled(context, idOf(shortcut.id))
        return request(context, shortcutInfo(context, shortcut, icon, label))
    }

    private fun request(context: Context, info: ShortcutInfo): PinResult {
        if (!isSupported(context)) return PinResult.UNSUPPORTED
        return runCatching { manager(context).requestPinShortcut(info, null) }.fold(
            onSuccess = { if (it) PinResult.REQUESTED else PinResult.UNSUPPORTED },
            onFailure = { PinResult.FAILED },
        )
    }

    /**
     * Makes a pinned copy work again that [remove] disabled: its shortcut was deleted, then came
     * back from a backup.
     */
    private fun enableIfDisabled(context: Context, id: String) {
        runCatching {
            val m = manager(context) ?: return
            if (m.pinnedShortcuts.any { it.id == id && !it.isEnabled }) m.enableShortcuts(listOf(id))
        }
    }

    /** Asks the launcher to pin a shortcut that unfreezes (if needed) and opens [pkg]. */
    fun pinApp(context: Context, pkg: String, name: String, icon: Bitmap): PinResult {
        // A new id each time, so one app can be pinned more than once with different names or icons.
        val info = ShortcutInfo.Builder(context, "app_${pkg}_${UUID.randomUUID()}")
            .setShortLabel(name)
            .setLongLabel(name)
            .setIcon(Icon.createWithBitmap(icon))
            .setIntent(
                Intent(ACTION_RUN).setClass(context, ShortcutActivity::class.java)
                    .putExtra(EXTRA_PACKAGE, pkg),
            )
            .build()
        return request(context, info)
    }

    /** Brings an already pinned shortcut up to date (after an edit, or a new name from its command). */
    fun update(context: Context, shortcut: GlacierShortcut, icon: Bitmap, label: String) {
        val m = manager(context) ?: return
        val id = idOf(shortcut.id)
        enableIfDisabled(context, id)
        runCatching {
            if (m.pinnedShortcuts.any { it.id == id }) {
                m.updateShortcuts(listOf(shortcutInfo(context, shortcut, icon, label)))
            }
        }
    }

    /** Greys out the pinned copies of a deleted shortcut. */
    fun remove(context: Context, shortcutId: String) {
        runCatching {
            manager(context)?.disableShortcuts(listOf(idOf(shortcutId)), "このショートカットは削除されました")
        }
    }

    private fun shortcutInfo(context: Context, shortcut: GlacierShortcut, icon: Bitmap, name: String): ShortcutInfo {
        // Launcher labels are a single line.
        val label = name.replace(Regex("\\s+"), " ").trim().ifBlank { "ショートカット" }
        return ShortcutInfo.Builder(context, idOf(shortcut.id))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(Icon.createWithBitmap(icon))
            .setIntent(
                Intent(ACTION_RUN).setClass(context, ShortcutActivity::class.java)
                    .putExtra(EXTRA_SHORTCUT_ID, shortcut.id),
            )
            .build()
    }

    private fun idOf(shortcutId: String) = "sc_$shortcutId"
}
