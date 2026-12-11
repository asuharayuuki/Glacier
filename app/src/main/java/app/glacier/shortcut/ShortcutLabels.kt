package app.glacier.shortcut

import android.content.Context
import androidx.core.content.edit
import app.glacier.data.FreezeStore
import app.glacier.data.GlacierShortcut
import app.glacier.data.LabelCommand
import app.glacier.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Names of shortcuts that show a shell command's output ([GlacierShortcut.labelCommand]).
 *
 * The last outputs are kept on disk, so names show up immediately; the commands run only
 * when asked ([refresh]: on opening the app, after the shortcut ran, on pull-to-refresh),
 * in the background, never holding up the home screen.
 */
class ShortcutLabels(private val context: Context, private val store: FreezeStore) {

    private val prefs = context.getSharedPreferences("glacier_labels", Context.MODE_PRIVATE)

    private val _labels = MutableStateFlow(read())
    /** Shortcut id → last output of its label command. */
    val labels: StateFlow<Map<String, String>> = _labels.asStateFlow()

    /** Only one full refresh at a time (opening the app repeatedly does not pile them up). */
    private val fullRefresh = Mutex()

    /** The name to show for [shortcut]: its command's output, or its own name. */
    fun displayName(shortcut: GlacierShortcut, labels: Map<String, String> = _labels.value): String =
        shortcut.labelCommand?.let { labels[shortcut.id]?.takeIf(String::isNotBlank) } ?: shortcut.name

    /** Runs the label commands of [ids] (every shortcut with one when null). */
    suspend fun refresh(ids: Collection<String>? = null) {
        if (ids == null && !fullRefresh.tryLock()) return
        try {
            val targets = store.shortcuts.value.filter {
                it.labelCommand?.command?.isNotBlank() == true && (ids == null || it.id in ids)
            }
            if (targets.isEmpty()) return
            val out = withContext(Dispatchers.IO) { run(targets) }
            if (out.isEmpty()) return
            val old = _labels.value
            val new = old + out
            _labels.value = new
            write(new)
            // Pinned copies on the launcher follow the new name.
            val changed = targets.filter { old[it.id] != new[it.id] }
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
            }
        } finally {
            if (ids == null) fullRefresh.unlock()
        }
    }

    /** Runs one command for the editor's preview; returns its output or why it failed. */
    suspend fun test(command: LabelCommand): String = withContext(Dispatchers.IO) {
        val cmd = listOf(wrap(command.command))
        val r = if (command.root) RootShell.run(cmd, TOTAL_TIMEOUT) else RootShell.runUnprivileged(cmd, TOTAL_TIMEOUT)
        when {
            command.root && r.exitCode == -1 && r.stderr != "timeout" -> "Root 権限で実行できませんでした"
            r.stdout.isNotBlank() -> r.stdout.trim().take(MAX_LENGTH)
            else -> "（出力なし: 名前がそのまま表示されます）"
        }
    }

    fun forget(id: String) {
        _labels.value = _labels.value - id
        write(_labels.value)
    }

    /**
     * Runs the commands in one shell per kind (root / not), so opening the app asks for root
     * once. Each output follows a marker line; each command has its own timeout.
     */
    private fun run(targets: List<GlacierShortcut>): Map<String, String> {
        val result = HashMap<String, String>()
        targets.groupBy { it.labelCommand!!.root }.forEach { (root, list) ->
            val commands = list.flatMap { s ->
                listOf("printf '\\n%s\\n' ${RootShell.quote(MARKER + s.id)}", wrap(s.labelCommand!!.command))
            }
            val r = if (root) RootShell.run(commands, TOTAL_TIMEOUT) else RootShell.runUnprivileged(commands, TOTAL_TIMEOUT)
            var current: String? = null
            val text = StringBuilder()
            fun flush() {
                current?.let { result[it] = text.toString().trim().take(MAX_LENGTH) }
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

    /** One command in its own shell, with a timeout, errors discarded and no input. */
    private fun wrap(command: String) =
        "timeout $COMMAND_TIMEOUT sh -c ${RootShell.quote(command)} 2>/dev/null </dev/null"

    private fun read(): Map<String, String> = runCatching {
        val o = JSONObject(prefs.getString(KEY, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun write(map: Map<String, String>) {
        prefs.edit { putString(KEY, JSONObject(map as Map<*, *>).toString()) }
    }

    private companion object {
        const val KEY = "labels"
        const val MARKER = "__GLACIER_LABEL__:"
        const val COMMAND_TIMEOUT = 10
        const val TOTAL_TIMEOUT = 60L
        const val MAX_LENGTH = 200
    }
}
