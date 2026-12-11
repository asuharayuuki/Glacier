package app.glacier.shortcut

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.glacier.GlacierApp
import app.glacier.freeze.OpResult
import kotlinx.coroutines.launch

/**
 * Invisible activity that pinned home-screen shortcuts open. It stays in the foreground
 * while it unfreezes apps and starts the target, so the start is not blocked as a
 * background activity launch, then closes itself.
 *
 * Not exported: only Glacier's own pinned shortcuts (started by the launcher on Glacier's
 * behalf) can open it.
 */
class ShortcutActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        val app = GlacierApp.get(this)
        val shortcutId = intent.getStringExtra(LauncherShortcuts.EXTRA_SHORTCUT_ID)
        val pkg = intent.getStringExtra(LauncherShortcuts.EXTRA_PACKAGE)
        lifecycleScope.launch {
            app.beginWork()
            val result = try {
                when {
                    shortcutId != null -> app.store.shortcut(shortcutId)
                        ?.let { ShortcutRunner.run(this@ShortcutActivity, it) }
                        ?: OpResult.Failure("このショートカットは削除されています")
                    pkg != null -> app.freezer.launch(pkg)
                    else -> OpResult.NothingToDo
                }
            } finally {
                app.endWork()
            }
            val toast = when (result) {
                is OpResult.Failure -> result.message
                is OpResult.Success -> result.toast
                else -> null
            }
            if (toast != null) Toast.makeText(app, toast, Toast.LENGTH_LONG).show()
            finish()
            // The shortcut ran: its name or disable condition may come from a command whose result changed.
            if (shortcutId != null && app.store.shortcut(shortcutId)?.hasChecks == true) {
                app.beginWork()
                app.scope.launch {
                    try {
                        app.labels.refresh(listOf(shortcutId))
                    } finally {
                        app.endWork()
                    }
                }
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
