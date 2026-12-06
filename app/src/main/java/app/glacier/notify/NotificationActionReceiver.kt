package app.glacier.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import app.glacier.GlacierApp
import app.glacier.R
import app.glacier.freeze.OpResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Handles the notification actions. Runs only for the duration of each broadcast. */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = GlacierApp.get(context)
        val pending = goAsync()
        app.beginWork()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_FREEZE_ALL -> report(context, app.freezer.freezeAllListed())
                    ACTION_CLOSE -> FreezeNotifier.cancel(context)
                    ACTION_DISMISSED -> Unit
                }
            } finally {
                pending.finish()
                app.endWork()
            }
        }
    }

    private suspend fun report(context: Context, result: OpResult) {
        val app = GlacierApp.get(context)
        val text = when (result) {
            is OpResult.Success -> {
                val label = result.packages.singleOrNull()?.let { app.apps.load(it)?.label }
                if (label != null) context.getString(R.string.toast_frozen, label)
                else context.getString(R.string.toast_frozen_count, result.count)
            }
            OpResult.NothingToDo -> context.getString(R.string.toast_nothing)
            is OpResult.Failure -> context.getString(R.string.toast_root_failed)
        }
        withContext(Dispatchers.Main) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        const val ACTION_FREEZE_ALL = "app.glacier.action.FREEZE_ALL"
        const val ACTION_CLOSE = "app.glacier.action.CLOSE"
        const val ACTION_DISMISSED = "app.glacier.action.DISMISSED"

        fun pendingIntent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            Intent(context, NotificationActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
