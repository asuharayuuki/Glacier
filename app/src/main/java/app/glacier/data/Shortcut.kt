package app.glacier.data

import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Value type of an intent extra, as with `am start --es / --ei / --ez ...`. */
enum class ExtraType(val label: String) {
    STRING("文字列"),
    INT("整数（int）"),
    LONG("整数（long）"),
    FLOAT("小数（float）"),
    DOUBLE("小数（double）"),
    BOOLEAN("真偽値"),
}

data class IntentExtra(val key: String, val type: ExtraType, val value: String) {
    /** Null if valid, otherwise why the value cannot be used. */
    fun error(): String? = when {
        key.isBlank() -> "キーが空のパラメータがあります"
        parsedValue() == null -> "パラメータ「$key」の値が${type.label}として不正です"
        else -> null
    }

    fun parsedValue(): Any? = when (type) {
        ExtraType.STRING -> value
        ExtraType.INT -> value.trim().toIntOrNull()
        ExtraType.LONG -> value.trim().toLongOrNull()
        ExtraType.FLOAT -> value.trim().toFloatOrNull()
        ExtraType.DOUBLE -> value.trim().toDoubleOrNull()
        ExtraType.BOOLEAN -> value.trim().lowercase().toBooleanStrictOrNull()
    }
}

/** What a shortcut does after unfreezing its apps. */
sealed interface ShortcutAction {
    /** Only unfreezes the apps. */
    data object None : ShortcutAction

    /** Starts an activity. Non-exported activities need [root]. */
    data class Activity(
        val packageName: String = "",
        val className: String = "",
        val action: String = "",
        val data: String = "",
        val extras: List<IntentExtra> = emptyList(),
        val root: Boolean = false,
    ) : ShortcutAction

    /** Opens a URL / URL scheme, optionally in a specific app. */
    data class Url(
        val url: String = "",
        val packageName: String = "",
        val extras: List<IntentExtra> = emptyList(),
        val root: Boolean = false,
    ) : ShortcutAction

    /** Runs a shell command. */
    data class Shell(val command: String = "", val root: Boolean = true) : ShortcutAction
}

/** Where a shortcut's icon comes from. */
sealed interface IconSpec {
    /** The icon of the app the shortcut opens (or of the first app it unfreezes). */
    data object Auto : IconSpec
    data class App(val packageName: String) : IconSpec
    data class Pack(val pack: String, val drawable: String) : IconSpec
    /** An image picked from a file, stored by Glacier under [name] (see CustomIcons). */
    data class File(val name: String) : IconSpec
    /** One of the symbols that come with Glacier (see TileSymbols), offered for quick settings tiles. */
    data class Symbol(val name: String) : IconSpec
}

/**
 * A shell command that checks a shortcut: its output as the name ([GlacierShortcut.labelCommand])
 * or its exit code as the disable condition ([GlacierShortcut.disabledWhen]).
 */
data class LabelCommand(val command: String = "", val root: Boolean = true)

/**
 * A user-defined shortcut: unfreezes [unfreeze], then performs [action].
 * Shown on the home grid and can be pinned to the launcher.
 */
data class GlacierShortcut(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val icon: IconSpec = IconSpec.Auto,
    val unfreeze: List<String> = emptyList(),
    val action: ShortcutAction = ShortcutAction.None,
    /** When set, the name shown is this command's output ([name] when it prints nothing). */
    val labelCommand: LabelCommand? = null,
    /** When set, exit code 0 disables the shortcut in the app (greyed out, cannot be tapped), as in Honoka. */
    val disabledWhen: LabelCommand? = null,
) {
    /** Has a command that runs on opening the app, after running and on pull-to-refresh. */
    val hasChecks: Boolean
        get() = labelCommand?.command?.isNotBlank() == true || disabledWhen?.command?.isNotBlank() == true

    /** The app whose icon [IconSpec.Auto] shows. */
    val iconPackage: String?
        get() = when (val a = action) {
            is ShortcutAction.Activity -> a.packageName.ifBlank { null }
            is ShortcutAction.Url -> a.packageName.ifBlank { null }
            else -> null
        } ?: unfreeze.firstOrNull()

    /** Null if the shortcut can be saved, otherwise what is missing. */
    fun error(): String? = when (val a = action) {
        ShortcutAction.None -> if (unfreeze.isEmpty()) "解凍するアプリか、実行する内容を指定してください" else null
        is ShortcutAction.Activity -> when {
            a.packageName.isBlank() -> "アクティビティのパッケージ名を指定してください"
            a.className.isBlank() -> "アクティビティを指定してください"
            else -> a.extras.firstNotNullOfOrNull { it.error() }
        }
        is ShortcutAction.Url -> when {
            a.url.isBlank() -> "URL を入力してください"
            !a.url.contains(':') -> "URL にはスキーム（https: など）が必要です"
            else -> a.extras.firstNotNullOfOrNull { it.error() }
        }
        is ShortcutAction.Shell -> if (a.command.isBlank()) "コマンドを入力してください" else null
    }
}

/** The intent an activity / URL action starts, or null for other actions. */
fun ShortcutAction.toIntent(): Intent? {
    val intent = when (this) {
        is ShortcutAction.Activity -> {
            val pkg = packageName.trim()
            val cls = className.trim().let { if (it.startsWith(".")) pkg + it else it }
            val uri = data.trim()
            Intent(action.trim().ifEmpty { null }).setClassName(pkg, cls).also {
                if (uri.isNotEmpty()) it.data = Uri.parse(uri)
            }
        }
        is ShortcutAction.Url -> Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).apply {
            if (packageName.isNotBlank()) setPackage(packageName.trim())
        }
        else -> return null
    }
    val extras = when (this) {
        is ShortcutAction.Activity -> extras
        is ShortcutAction.Url -> extras
        else -> emptyList()
    }
    for (e in extras) {
        when (val v = e.parsedValue()) {
            is String -> intent.putExtra(e.key, v)
            is Int -> intent.putExtra(e.key, v)
            is Long -> intent.putExtra(e.key, v)
            is Float -> intent.putExtra(e.key, v)
            is Double -> intent.putExtra(e.key, v)
            is Boolean -> intent.putExtra(e.key, v)
        }
    }
    return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

// ---- JSON ----

internal object ShortcutJson {

    fun write(list: List<GlacierShortcut>): String = toArray(list).toString()

    fun read(raw: String?): List<GlacierShortcut> {
        if (raw == null) return emptyList()
        return runCatching { fromArray(JSONArray(raw)) }.getOrDefault(emptyList())
    }

    fun toArray(list: List<GlacierShortcut>): JSONArray = JSONArray().apply { list.forEach { put(toJson(it)) } }

    fun fromArray(arr: JSONArray): List<GlacierShortcut> =
        (0 until arr.length()).mapNotNull { runCatching { fromJson(arr.getJSONObject(it)) }.getOrNull() }

    private fun toJson(s: GlacierShortcut) = JSONObject()
        .put("id", s.id)
        .put("name", s.name)
        .put("icon", iconJson(s.icon))
        .put("unfreeze", JSONArray(s.unfreeze))
        .put("action", actionJson(s.action))
        .apply {
            s.labelCommand?.let { put("label_command", commandJson(it)) }
            s.disabledWhen?.let { put("disabled_when", commandJson(it)) }
        }

    private fun fromJson(o: JSONObject) = GlacierShortcut(
        id = o.getString("id"),
        name = o.optString("name"),
        icon = o.optJSONObject("icon")?.let(::iconFrom) ?: IconSpec.Auto,
        unfreeze = o.optJSONArray("unfreeze")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        action = o.optJSONObject("action")?.let(::actionFrom) ?: ShortcutAction.None,
        labelCommand = o.optJSONObject("label_command")?.let(::commandFrom),
        disabledWhen = o.optJSONObject("disabled_when")?.let(::commandFrom),
    )

    private fun commandJson(c: LabelCommand) = JSONObject().put("command", c.command).put("root", c.root)

    private fun commandFrom(o: JSONObject) = LabelCommand(o.optString("command"), o.optBoolean("root", true))

    fun iconJson(i: IconSpec) = when (i) {
        IconSpec.Auto -> JSONObject().put("type", "auto")
        is IconSpec.App -> JSONObject().put("type", "app").put("package", i.packageName)
        is IconSpec.Pack -> JSONObject().put("type", "pack").put("pack", i.pack).put("drawable", i.drawable)
        is IconSpec.File -> JSONObject().put("type", "file").put("name", i.name)
        is IconSpec.Symbol -> JSONObject().put("type", "symbol").put("name", i.name)
    }

    fun iconFrom(o: JSONObject): IconSpec = when (o.optString("type")) {
        "app" -> IconSpec.App(o.getString("package"))
        "pack" -> IconSpec.Pack(o.getString("pack"), o.getString("drawable"))
        "file" -> IconSpec.File(o.getString("name"))
        "symbol" -> IconSpec.Symbol(o.getString("name"))
        else -> IconSpec.Auto
    }

    private fun actionJson(a: ShortcutAction): JSONObject = when (a) {
        ShortcutAction.None -> JSONObject().put("type", "none")
        is ShortcutAction.Activity -> JSONObject().put("type", "activity")
            .put("package", a.packageName).put("class", a.className)
            .put("action", a.action).put("data", a.data)
            .put("extras", extrasJson(a.extras)).put("root", a.root)
        is ShortcutAction.Url -> JSONObject().put("type", "url")
            .put("url", a.url).put("package", a.packageName)
            .put("extras", extrasJson(a.extras)).put("root", a.root)
        is ShortcutAction.Shell -> JSONObject().put("type", "shell")
            .put("command", a.command).put("root", a.root)
    }

    private fun actionFrom(o: JSONObject): ShortcutAction = when (o.optString("type")) {
        "activity" -> ShortcutAction.Activity(
            packageName = o.optString("package"),
            className = o.optString("class"),
            action = o.optString("action"),
            data = o.optString("data"),
            extras = extrasFrom(o.optJSONArray("extras")),
            root = o.optBoolean("root"),
        )
        "url" -> ShortcutAction.Url(
            url = o.optString("url"),
            packageName = o.optString("package"),
            extras = extrasFrom(o.optJSONArray("extras")),
            root = o.optBoolean("root"),
        )
        "shell" -> ShortcutAction.Shell(command = o.optString("command"), root = o.optBoolean("root", true))
        else -> ShortcutAction.None
    }

    private fun extrasJson(list: List<IntentExtra>) = JSONArray().apply {
        list.forEach { put(JSONObject().put("key", it.key).put("type", it.type.name).put("value", it.value)) }
    }

    private fun extrasFrom(arr: JSONArray?): List<IntentExtra> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            IntentExtra(
                key = o.optString("key"),
                type = runCatching { ExtraType.valueOf(o.optString("type")) }.getOrDefault(ExtraType.STRING),
                value = o.optString("value"),
            )
        }
    }
}
