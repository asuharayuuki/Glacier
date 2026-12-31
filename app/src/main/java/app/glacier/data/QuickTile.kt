package app.glacier.data

import org.json.JSONArray
import org.json.JSONObject

/** What tapping a quick settings tile does. */
sealed interface TileAction {
    data object FreezeAll : TileAction
    data object UnfreezeAll : TileAction

    /** Unfreezes the app if needed and opens it. */
    data class App(val packageName: String) : TileAction
    data class Shortcut(val id: String) : TileAction
}

/**
 * A quick settings tile set up by the user. Android only knows tiles declared in the manifest, so
 * each one takes a [slot] (1 to [MAX_TILES]), backed by a service that is enabled while in use.
 */
data class QuickTile(
    val slot: Int,
    /** Empty: a name that follows from [action]. */
    val label: String = "",
    /** Second line, shown from Android 10. */
    val subtitle: String = "",
    /** [IconSpec.Auto]: an icon that follows from [action]. */
    val icon: IconSpec = IconSpec.Auto,
    val action: TileAction = TileAction.FreezeAll,
) {
    companion object {
        const val MAX_TILES = 8
    }
}

internal object TileJson {

    fun read(raw: String?): List<QuickTile> =
        raw?.let { runCatching { fromArray(JSONArray(it)) }.getOrNull() } ?: emptyList()

    fun toArray(tiles: List<QuickTile>): JSONArray = JSONArray().apply { tiles.forEach { put(toJson(it)) } }

    /** Skips entries that cannot be read; a slot is used once. */
    fun fromArray(arr: JSONArray): List<QuickTile> = (0 until arr.length())
        .mapNotNull { runCatching { fromJson(arr.getJSONObject(it)) }.getOrNull() }
        .filter { it.slot in 1..QuickTile.MAX_TILES }
        .distinctBy { it.slot }
        .sortedBy { it.slot }

    fun toJson(t: QuickTile): JSONObject = JSONObject()
        .put("slot", t.slot)
        .put("label", t.label)
        .put("subtitle", t.subtitle)
        .put("icon", ShortcutJson.iconJson(t.icon))
        .put(
            "action",
            when (val a = t.action) {
                TileAction.FreezeAll -> JSONObject().put("type", "freeze_all")
                TileAction.UnfreezeAll -> JSONObject().put("type", "unfreeze_all")
                is TileAction.App -> JSONObject().put("type", "app").put("package", a.packageName)
                is TileAction.Shortcut -> JSONObject().put("type", "shortcut").put("id", a.id)
            },
        )

    fun fromJson(o: JSONObject): QuickTile {
        val a = o.getJSONObject("action")
        return QuickTile(
            slot = o.getInt("slot"),
            label = o.optString("label"),
            subtitle = o.optString("subtitle"),
            icon = o.optJSONObject("icon")?.let(ShortcutJson::iconFrom) ?: IconSpec.Auto,
            action = when (val type = a.getString("type")) {
                "freeze_all" -> TileAction.FreezeAll
                "unfreeze_all" -> TileAction.UnfreezeAll
                "app" -> TileAction.App(a.getString("package"))
                "shortcut" -> TileAction.Shortcut(a.getString("id"))
                else -> throw IllegalArgumentException(type)
            },
        )
    }
}
