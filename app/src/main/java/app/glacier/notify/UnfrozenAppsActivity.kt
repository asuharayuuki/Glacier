@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.glacier.notify

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.GlacierApp
import app.glacier.R
import app.glacier.data.AppEntry
import app.glacier.freeze.OpResult
import app.glacier.ui.AppIcon
import app.glacier.ui.MainActivity
import app.glacier.ui.theme.GlacierTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opened by tapping the status notification: a dialog over whatever is on screen that lists
 * the apps of the freeze lists that are not frozen, each with its own "freeze" button.
 * Closes itself when the list becomes empty.
 */
class UnfrozenAppsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = GlacierApp.get(this)
        setContent {
            val settings by app.store.settings.collectAsStateWithLifecycle()
            GlacierTheme(dynamicColor = settings.dynamicColor) {
                UnfrozenAppsDialog(
                    iconPack = settings.iconPack,
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onDismiss = ::finish,
                )
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Composable
    private fun UnfrozenAppsDialog(iconPack: String?, onOpenApp: () -> Unit, onDismiss: () -> Unit) {
        val app = GlacierApp.get(this)
        val scope = rememberCoroutineScope()
        var entries by remember { mutableStateOf<List<AppEntry>?>(null) }
        val freezing = remember { mutableStateListOf<String>() }

        suspend fun reload() {
            val list = withContext(Dispatchers.IO) { FreezeNotifier.unfrozenApps(this@UnfrozenAppsActivity) }
            entries = list
            if (list.isEmpty()) onDismiss()
        }

        LaunchedEffect(Unit) {
            reload()
            // Frozen elsewhere (another button here, the app, a notification action): refresh.
            app.freezer.changes.collect { reload() }
        }

        val list = entries ?: return
        if (list.isEmpty()) return

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(getString(R.string.notif_title, list.size)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.packageName }) { entry ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp).animateItem(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(entry.packageName, iconPack, frozen = false, size = 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                entry.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            val busy = entry.packageName in freezing
                            FilledTonalButton(
                                onClick = {
                                    freezing += entry.packageName
                                    scope.launch {
                                        app.beginWork()
                                        try {
                                            val result = app.freezer.freeze(listOf(entry.packageName))
                                            // Success shows as the row leaving the list.
                                            if (result is OpResult.Failure) {
                                                Toast.makeText(applicationContext, result.message, Toast.LENGTH_LONG).show()
                                            }
                                        } finally {
                                            freezing -= entry.packageName
                                            app.endWork()
                                        }
                                    }
                                },
                                enabled = !busy,
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    // Keeps the button's width while the spinner shows.
                                    Text(getString(R.string.dialog_freeze), color = if (busy) Color.Transparent else Color.Unspecified)
                                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(getString(R.string.notif_close)) } },
            dismissButton = { TextButton(onClick = onOpenApp) { Text(getString(R.string.dialog_open_app)) } },
        )
    }
}
