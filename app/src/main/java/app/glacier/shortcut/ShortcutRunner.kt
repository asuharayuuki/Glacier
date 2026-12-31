package app.glacier.shortcut

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import app.glacier.GlacierApp
import app.glacier.data.GlacierShortcut
import app.glacier.data.ShortcutAction
import app.glacier.data.toIntent
import app.glacier.freeze.OpResult
import app.glacier.notify.FreezeNotifier
import app.glacier.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Runs a [GlacierShortcut]: unfreezes its apps, then performs its action. */
object ShortcutRunner {

    private val userId: Int get() = android.os.Process.myUid() / 100_000

    /**
     * [context] starts activities in the non-root case; Glacier must be in the foreground then
     * (the home screen, or the activity a pinned shortcut opened).
     */
    suspend fun run(context: Context, shortcut: GlacierShortcut): OpResult {
        val app = GlacierApp.get(context)
        shortcut.error()?.let { return OpResult.Failure(it) }
        if (shortcut.unfreeze.isNotEmpty()) {
            val r = app.freezer.unfreeze(shortcut.unfreeze)
            if (r is OpResult.Failure) return r
            // The action counts on all of them being unfrozen.
            if (r is OpResult.Success && r.failure != null) {
                return OpResult.Failure("${r.failure}。実行を中止しました")
            }
        }
        val result = when (val a = shortcut.action) {
            ShortcutAction.None -> OpResult.Success(shortcut.unfreeze)
            is ShortcutAction.Activity -> start(context, a.toIntent()!!, a.root)
            is ShortcutAction.Url -> start(context, a.toIntent()!!, a.root)
            is ShortcutAction.Shell -> shell(a)
        }
        // Apps this shortcut unfroze show up in the status notification, ready to freeze again.
        withContext(Dispatchers.IO) { FreezeNotifier.update(context, createIfMissing = true) }
        return result
    }

    private suspend fun start(context: Context, intent: Intent, root: Boolean): OpResult {
        if (root) {
            // As root, `am start` also opens activities that are not exported.
            val r = withContext(Dispatchers.IO) {
                RootShell.run("am start --user $userId ${amArguments(intent)}")
            }
            val error = (r.stdout + "\n" + r.stderr).lineSequence()
                .firstOrNull { it.startsWith("Error") || it.contains("Exception") }
            return when {
                r.exitCode == -1 -> OpResult.Failure("Root 権限で実行できませんでした")
                error != null -> OpResult.Failure("起動できませんでした（${error.trim()}）")
                !r.isSuccess && r.stdout.isBlank() -> OpResult.Failure("Root 権限が拒否されました")
                else -> OpResult.Success(emptyList())
            }
        }
        return try {
            context.startActivity(intent)
            OpResult.Success(emptyList())
        } catch (e: ActivityNotFoundException) {
            OpResult.Failure("開けるアプリが見つかりません")
        } catch (e: SecurityException) {
            OpResult.Failure("このアクティビティは外部から起動できません。「Root で実行」をオンにしてください")
        } catch (e: Exception) {
            OpResult.Failure(e.message ?: "起動に失敗しました")
        }
    }

    /**
     * [intent] as arguments of `am start`. An intent URI cannot say "no action": parsing one without
     * it gives ACTION_VIEW. So an activity without an action is passed as options instead, except
     * with a double extra before Android 13, whose `am` has no option for it.
     */
    internal fun amArguments(intent: Intent): String {
        val component = intent.component
        val extras = intent.extras
        @Suppress("DEPRECATION")
        val values = extras?.keySet().orEmpty().map { it to extras?.get(it) }
        if (component == null || intent.action != null ||
            Build.VERSION.SDK_INT < 33 && values.any { it.second is Double }
        ) return RootShell.quote(intent.toUri(Intent.URI_INTENT_SCHEME))

        val args = mutableListOf("-n", component.flattenToString(), "-f", intent.flags.toString())
        intent.dataString?.let { args += listOf("-d", it) }
        for ((key, value) in values) {
            val option = when (value) {
                is Int -> "--ei"
                is Long -> "--el"
                is Float -> "--ef"
                is Double -> "--ed"
                is Boolean -> "--ez"
                else -> "--es"
            }
            args += listOf(option, key, value.toString())
        }
        return args.joinToString(" ", transform = RootShell::quote)
    }

    /** Runs the command; its output (or error) is reported as a toast. */
    private suspend fun shell(action: ShortcutAction.Shell): OpResult {
        val r = withContext(Dispatchers.IO) {
            if (action.root) RootShell.run(listOf(action.command))
            else RootShell.runUnprivileged(listOf(action.command))
        }
        if (r.isSuccess) {
            val out = r.stdout.trim().ifEmpty { r.stderr.trim() }
            return OpResult.Success(emptyList(), toast = out.ifEmpty { "実行しました（出力なし）" }.shorten())
        }
        val message = when {
            action.root && r.exitCode == -1 && r.stderr != "timeout" -> "Root 権限で実行できませんでした"
            r.stderr == "timeout" -> "コマンドがタイムアウトしました"
            else -> {
                val out = r.stderr.trim().ifEmpty { r.stdout.trim() }
                "コマンドが失敗しました（終了コード ${r.exitCode}）" + if (out.isEmpty()) "" else "\n" + out.shorten()
            }
        }
        return OpResult.Failure(message, asToast = true)
    }

    /** Toasts cannot show much; keep long output readable. */
    private fun String.shorten(max: Int = 300): String = if (length <= max) this else take(max).trimEnd() + "…"
}
