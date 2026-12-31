package app.glacier.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.glacier.GlacierApp
import app.glacier.data.AppEntry
import app.glacier.R

/**
 * The status notification shown after launching an app: lists the apps of the freeze lists
 * that are not frozen, with an action to freeze them all.
 * It is a plain notification (no foreground service), so no process has to stay alive for it.
 */
object FreezeNotifier {

    private const val CHANNEL_ID = "status"
    private const val NOTIFICATION_ID = 1
    private const val MAX_LINES = 7

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_status),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_status_desc)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun isShowing(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)
            .activeNotifications.any { it.id == NOTIFICATION_ID }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    /**
     * The apps of the freeze lists that are not frozen, in list order. [known]: states the caller
     * has just read, so they are not read a second time. Must be called off the main thread.
     */
    fun unfrozenApps(context: Context, known: Map<String, AppEntry?>? = null): List<AppEntry> {
        val app = GlacierApp.get(context)
        return app.store.allListedPackages()
            .mapNotNull { pkg -> if (known != null && pkg in known) known[pkg] else app.apps.load(pkg) }
            .filterNot { it.frozen }
    }

    /**
     * Refreshes the notification. Only posts a new one when [createIfMissing] (after a launch
     * or an unfreeze);
     * otherwise it only updates an existing one, and removes it when nothing is unfrozen.
     * Must be called off the main thread.
     */
    fun update(context: Context, createIfMissing: Boolean = false, known: Map<String, AppEntry?>? = null) {
        if (!createIfMissing && !isShowing(context)) return
        val unfrozen = unfrozenApps(context, known)
        if (unfrozen.isEmpty()) {
            cancel(context)
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33
        ) return

        val title = context.getString(R.string.notif_title, unfrozen.size)
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        unfrozen.take(MAX_LINES).forEach { style.addLine(it.label) }
        if (unfrozen.size > MAX_LINES) {
            style.setSummaryText(context.getString(R.string.notif_more, unfrozen.size - MAX_LINES))
        }

        // Tapping the notification opens a dialog listing these apps, each with a freeze button.
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, UnfrozenAppsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ac_unit)
            .setContentTitle(title)
            .setContentText(unfrozen.joinToString("、") { it.label })
            .setStyle(style)
            .setContentIntent(open)
            .setDeleteIntent(NotificationActionReceiver.pendingIntent(context, NotificationActionReceiver.ACTION_DISMISSED))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(
                R.drawable.ic_done_all,
                context.getString(R.string.notif_freeze_all),
                NotificationActionReceiver.pendingIntent(context, NotificationActionReceiver.ACTION_FREEZE_ALL),
            )
            .addAction(
                R.drawable.ic_close,
                context.getString(R.string.notif_close),
                NotificationActionReceiver.pendingIntent(context, NotificationActionReceiver.ACTION_CLOSE),
            )
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}
