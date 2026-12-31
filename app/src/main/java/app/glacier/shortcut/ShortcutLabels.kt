package app.glacier.shortcut

import android.content.Context
import androidx.core.content.edit
import app.glacier.GlacierApp
import app.glacier.data.FreezeStore
import app.glacier.data.GlacierShortcut
import app.glacier.data.LabelCommand
import app.glacier.data.TileAction
import app.glacier.root.RootShell
import app.glacier.tile.QuickTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * The command-driven state of shortcuts: names that show a shell command's output
 * ([GlacierShortcut.labelCommand]) and the disable condition ([GlacierShortcut.disabledWhen],
 * exit code 0 = disabled, as in Honoka).
 *
 * The last results are kept on disk, so they show up immediately; the commands run only
 * when asked ([refresh]: on opening the app, after the shortcut ran, on pull-to-refresh),
 * in the background, never holding up the home screen.
 */
class ShortcutLabels(private val context: Context, private val store: FreezeStore) {

    private val prefs = context.getSharedPreferences("glacier_labels", Context.MODE_PRIVATE)

    private val _labels = MutableStateFlow(readLabels())
    /** Shortcut id → last output of its label command. */
    val labels: StateFlow<Map<String, String>> = _labels.asStateFlow()

    private val _disabled = MutableStateFlow(readDisabled())
    /** Ids of shortcuts whose disable condition last exited with 0. */
    val disabled: StateFlow<Set<String>> = _disabled.asStateFlow()

    /** Only one full refresh at a time (opening the app repeatedly does not pile them up). */
    private val fullRefresh = Mutex()

    /** The name to show for [shortcut]: its command's output, or its own name. */
    fun displayName(shortcut: GlacierShortcut, labels: Map<String, String> = _labels.value): String =
        shortcut.labelCommand?.let { labels[shortcut.id]?.takeIf(String::isNotBlank) } ?: shortcut.name

    /** True when [shortcut] has a disable condition and it last exited with 0. */
    fun isDisabled(shortcut: GlacierShortcut, disabled: Set<String> = _disabled.value): Boolean =
        shortcut.disabledWhen?.command?.isNotBlank() == true && shortcut.id in disabled

    /** Runs the label commands and disable conditions of [ids] (every shortcut with one when null). */
    suspend fun refresh(ids: Collection<String>? = null) {
        if (ids == null && !fullRefresh.tryLock()) return
        try {
            val targets = store.shortcuts.value.filter { it.hasChecks && (ids == null || it.id in ids) }
            if (targets.isEmpty()) return
            val checks = targets.flatMap(::checksOf)
            val out = withContext(Dispatchers.IO) { run(checks) }
            if (out.isEmpty()) return

            // Disable conditions: a check without output (no root, killed) keeps the last state.
            val exits = checks.filter { it.kind == Kind.DISABLED }
                .mapNotNull { c -> out[c.key]?.lineSequence()?.lastOrNull(String::isNotBlank)?.trim()?.toIntOrNull()?.let { c.id to it } }
            if (exits.isNotEmpty()) {
                val newDisabled = _disabled.value - exits.map { it.first }.toSet() +
                    exits.filter { it.second == 0 }.map { it.first }
                if (newDisabled != _disabled.value) {
                    _disabled.value = newDisabled
                    prefs.edit { putString(KEY_DISABLED, JSONArray(newDisabled.toList()).toString()) }
                }
            }

            // Names.
            val names = checks.filter { it.kind == Kind.LABEL }
                .mapNotNull { c -> out[c.key]?.let { c.id to it.trim().take(MAX_LENGTH) } }
                .toMap()
            if (names.isEmpty()) return
            val old = _labels.value
            val new = old + names
            _labels.value = new
            writeLabels(new)
            // Pinned copies on the launcher follow the new name.
            val changed = targets.filter { it.id in names && old[it.id] != new[it.id] }
            if (changed.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    val iconPack = store.settings.value.iconPack
                    changed.forEach { s ->
                        LauncherShortcuts.update(
                            context, s,
                            ShortcutIcons.load(context, s.icon, s.iconPackage, iconPack),
                            displayName(s, new),
                        )
                    }
                }
                // So do the tiles that run them.
                val ids = changed.map { it.id }.toSet()
                QuickTiles.refresh(
                    GlacierApp.get(context),
                    store.tiles.value.filter { (it.action as? TileAction.Shortcut)?.id in ids },
                )
            }
        } finally {
            if (ids == null) fullRefresh.unlock()
        }
    }

    /** Runs one label command for the editor's preview; returns its output or why it failed. */
    suspend fun test(command: LabelCommand): String = withContext(Dispatchers.IO) {
        val r = exec(command.root, listOf(wrap(command.command)))
        when {
            command.root && r.exitCode == -1 && r.stderr != "timeout" -> ROOT_FAILED
            r.stdout.isNotBlank() -> r.stdout.trim().take(MAX_LENGTH)
            else -> "（出力なし: 名前がそのまま表示されます）"
        }
    }

    /** Runs one disable condition for the editor's preview; says what it would do. */
    suspend fun testDisabled(command: LabelCommand): String = withContext(Dispatchers.IO) {
        val r = exec(command.root, listOf(exitCode(command.command)))
        val code = r.stdout.lineSequence().lastOrNull(String::isNotBlank)?.trim()?.toIntOrNull()
        when {
            code == null && command.root -> ROOT_FAILED
            code == null -> "実行できませんでした"
            code == 0 -> "終了コード 0: 無効になります"
            code == TIMEOUT_EXIT -> "時間切れ（${COMMAND_TIMEOUT} 秒）: 有効のままです"
            else -> "終了コード $code: 有効のままです"
        }
    }

    fun forget(id: String) {
        _labels.value = _labels.value - id
        writeLabels(_labels.value)
        if (id in _disabled.value) {
            _disabled.value = _disabled.value - id
            prefs.edit { putString(KEY_DISABLED, JSONArray(_disabled.value.toList()).toString()) }
        }
    }

    private enum class Kind(val tag: String) { LABEL("L"), DISABLED("D") }

    private class Check(val id: String, val kind: Kind, val command: LabelCommand) {
        val key = "${kind.tag}:$id"
    }

    private fun checksOf(s: GlacierShortcut): List<Check> = listOfNotNull(
        s.labelCommand?.takeIf { it.command.isNotBlank() }?.let { Check(s.id, Kind.LABEL, it) },
        s.disabledWhen?.takeIf { it.command.isNotBlank() }?.let { Check(s.id, Kind.DISABLED, it) },
    )

    /**
     * Runs the checks in one shell per kind (root / not), so opening the app asks for root
     * once. Each output follows a marker line; each command has its own timeout.
     * Returns [Check.key] → output (for a disable condition, its exit code).
     */
    private fun run(checks: List<Check>): Map<String, String> {
        val result = HashMap<String, String>()
        checks.groupBy { it.command.root }.forEach { (root, list) ->
            val commands = list.flatMap { c ->
                listOf(
                    "printf '\\n%s\\n' ${RootShell.quote(MARKER + c.key)}",
                    if (c.kind == Kind.LABEL) wrap(c.command.command) else exitCode(c.command.command),
                )
            }
            val r = exec(root, commands)
            var current: String? = null
            val text = StringBuilder()
            fun flush() {
                current?.let { result[it] = text.toString() }
                text.clear()
            }
            r.stdout.lineSequence().forEach { line ->
                if (line.startsWith(MARKER)) {
                    flush()
                    current = line.removePrefix(MARKER).trim()
                } else if (current != null) {
                    text.appendLine(line)
                }
            }
            flush()
        }
        return result
    }

    private fun exec(root: Boolean, commands: List<String>) =
        if (root) RootShell.run(commands, TOTAL_TIMEOUT) else RootShell.runUnprivileged(commands, TOTAL_TIMEOUT)

    /** One command in its own shell, with a timeout, errors discarded and no input. */
    private fun wrap(command: String) =
        "timeout $COMMAND_TIMEOUT sh -c ${RootShell.quote(command)} 2>/dev/null </dev/null"

    /** Like [wrap], but prints only the exit code. */
    private fun exitCode(command: String) = "${wrap(command)} >/dev/null; echo \$?"

    private fun readLabels(): Map<String, String> = runCatching {
        val o = JSONObject(prefs.getString(KEY, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun readDisabled(): Set<String> = runCatching {
        val a = JSONArray(prefs.getString(KEY_DISABLED, null) ?: return emptySet())
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    private fun writeLabels(map: Map<String, String>) {
        prefs.edit { putString(KEY, JSONObject(map as Map<*, *>).toString()) }
    }

    private companion object {
        const val KEY = "labels"
        const val KEY_DISABLED = "disabled"
        const val MARKER = "__GLACIER_LABEL__:"
        const val COMMAND_TIMEOUT = 10
        /** What `timeout` exits with when the command ran out of time. */
        const val TIMEOUT_EXIT = 124
        const val TOTAL_TIMEOUT = 60L
        const val MAX_LENGTH = 200
        const val ROOT_FAILED = "Root 権限で実行できませんでした"
    }
}
