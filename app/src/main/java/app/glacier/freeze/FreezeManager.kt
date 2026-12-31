package app.glacier.freeze

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import app.glacier.data.AppRepository
import app.glacier.data.FreezeMode
import app.glacier.data.FreezeStore
import app.glacier.notify.FreezeNotifier
import app.glacier.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

sealed interface OpResult {
    /**
     * [toast]: text to show as a toast (e.g. a shell command's output).
     * [failure]: set when it worked for [packages] but not for every app: says which ones failed.
     */
    data class Success(
        val packages: List<String>,
        val toast: String? = null,
        val failure: String? = null,
    ) : OpResult {
        val count: Int get() = packages.size
    }
    data object NothingToDo : OpResult
    /** [asToast]: show [message] as a toast instead of on the screen's snackbar. */
    data class Failure(val message: String, val asToast: Boolean = false) : OpResult
}

/** Freezes / unfreezes / launches apps through root `pm` commands. */
class FreezeManager(
    private val context: Context,
    private val store: FreezeStore,
    private val apps: AppRepository,
) {
    private val _changes = MutableSharedFlow<Set<String>>(extraBufferCapacity = 16)

    /**
     * Packages whose frozen state may have changed, from any caller (the UI or a notification
     * action), so open screens can refresh.
     */
    val changes: SharedFlow<Set<String>> = _changes.asSharedFlow()

    private val userId: Int get() = android.os.Process.myUid() / 100_000

    suspend fun freeze(packages: Collection<String>): OpResult = withContext(Dispatchers.IO) {
        val targets = packages.distinct().filter { it != context.packageName && apps.applicationInfo(it) != null && !apps.isFrozen(it) }
        if (targets.isEmpty()) return@withContext OpResult.NothingToDo
        val mode = store.settings.value.freezeMode
        val commands = targets.map { pkg ->
            val p = RootShell.quote(pkg)
            when (mode) {
                FreezeMode.DISABLE -> "pm disable-user --user $userId $p"
                FreezeMode.SUSPEND -> "am force-stop --user $userId $p; pm suspend --user $userId $p"
            }
        }
        val result = RootShell.run(commands)
        val frozen = targets.filter { apps.isFrozen(it) }
        store.updateFrozenByApp(add = frozen)
        _changes.tryEmit(targets.toSet())
        FreezeNotifier.update(context)
        when {
            frozen.isNotEmpty() -> OpResult.Success(frozen, failure = partialFailure("凍結", targets - frozen.toSet(), result))
            else -> OpResult.Failure(rootError(result))
        }
    }

    suspend fun unfreeze(packages: Collection<String>): OpResult = withContext(Dispatchers.IO) {
        val infos = packages.distinct().mapNotNull { apps.applicationInfo(it) }.filter { isFrozen(it) }
        if (infos.isEmpty()) return@withContext OpResult.NothingToDo
        val commands = infos.flatMap { info ->
            val p = RootShell.quote(info.packageName)
            buildList {
                if (!info.enabled) add("pm enable --user $userId $p")
                if ((info.flags and ApplicationInfo.FLAG_SUSPENDED) != 0) add("pm unsuspend --user $userId $p")
            }
        }
        val result = RootShell.run(commands)
        val restored = infos.map { it.packageName }.filterNot { apps.isFrozen(it) }
        store.updateFrozenByApp(remove = restored)
        _changes.tryEmit(infos.map { it.packageName }.toSet())
        if (restored.isNotEmpty()) FreezeNotifier.update(context, createIfMissing = true)
        when {
            restored.isNotEmpty() -> OpResult.Success(
                restored,
                failure = partialFailure("解凍", infos.map { it.packageName } - restored.toSet(), result),
            )
            else -> OpResult.Failure(rootError(result))
        }
    }

    /** Says which apps [failed], or null if none did. */
    private fun partialFailure(verb: String, failed: List<String>, result: RootShell.Result): String? {
        if (failed.isEmpty()) return null
        val names = failed.take(MAX_FAILED_NAMES).joinToString("、") { apps.load(it)?.label ?: it }
        val more = if (failed.size > MAX_FAILED_NAMES) " ほか ${failed.size - MAX_FAILED_NAMES} 件" else ""
        val timeout = if (result.stderr == "timeout") "。Root コマンドがタイムアウトしました" else ""
        return "${failed.size} 件は${verb}できませんでした（$names$more）$timeout"
    }

    private fun rootError(result: RootShell.Result): String = when {
        result.exitCode == -1 && result.stderr.contains("su", ignoreCase = true) ->
            "Root（su）が見つかりません"
        result.stderr.contains("denied", ignoreCase = true) || result.exitCode == 1 && result.stdout.isBlank() ->
            "Root 権限が拒否されました"
        result.stderr == "timeout" -> "Root コマンドがタイムアウトしました"
        else -> "Root 権限で実行できませんでした" +
            result.stderr.lineSequence().firstOrNull { it.isNotBlank() }?.let { "（${it.trim()}）" }.orEmpty()
    }

    suspend fun freezeAllListed(): OpResult = freeze(store.allListedPackages())

    /** Unfreezes every app in the freeze lists plus anything this app froze earlier. */
    suspend fun unfreezeAll(): OpResult = unfreeze(store.allListedPackages() + store.frozenByApp)

    /** Unfreezes the app if needed, starts it, and shows the status notification. */
    suspend fun launch(pkg: String): OpResult {
        if (withContext(Dispatchers.IO) { apps.isFrozen(pkg) }) {
            val r = unfreeze(listOf(pkg))
            if (r is OpResult.Failure) return r
        }
        val intent = withContext(Dispatchers.IO) {
            context.packageManager.getLaunchIntentForPackage(pkg)
                ?: apps.launcherComponent(pkg)?.let {
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(it)
                }
        } ?: return OpResult.Failure("このアプリには起動できる画面がありません")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            withContext(Dispatchers.IO) { FreezeNotifier.update(context, createIfMissing = true) }
            OpResult.Success(listOf(pkg))
        } catch (e: Exception) {
            OpResult.Failure(e.message ?: "起動に失敗しました")
        }
    }

    private fun isFrozen(info: ApplicationInfo) =
        !info.enabled || (info.flags and ApplicationInfo.FLAG_SUSPENDED) != 0

    private companion object {
        const val MAX_FAILED_NAMES = 3
    }
}
