package app.glacier

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import app.glacier.data.AppRepository
import app.glacier.data.FreezeStore
import app.glacier.freeze.FreezeManager
import app.glacier.notify.FreezeNotifier
import app.glacier.shortcut.ShortcutLabels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope

class GlacierApp : Application() {

    lateinit var store: FreezeStore
        private set
    lateinit var apps: AppRepository
        private set
    lateinit var freezer: FreezeManager
        private set
    lateinit var labels: ShortcutLabels
        private set

    /** For work that outlives a screen (e.g. after a pinned shortcut's activity closed). */
    val scope: CoroutineScope = MainScope()

    private val handler = Handler(Looper.getMainLooper())
    private var startedActivities = 0
    private var pendingWork = 0

    override fun onCreate() {
        super.onCreate()
        store = FreezeStore(this)
        apps = AppRepository(this)
        freezer = FreezeManager(this, store, apps)
        labels = ShortcutLabels(this, store)
        FreezeNotifier.createChannel(this)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                exitRequested = false
                handler.removeCallbacks(exitRunnable)
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities--
                if (!activity.isChangingConfigurations) maybeExit()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Marks background work (e.g. a notification action) so the process is not ended under it. */
    fun beginWork() = handler.post { pendingWork++; handler.removeCallbacks(exitRunnable) }

    fun endWork() = handler.post { pendingWork--; maybeExit() }

    /**
     * No background process is kept while nothing is shown: when no activity is visible,
     * no work is running and the status notification is not displayed, the process ends itself.
     */
    fun maybeExit() {
        handler.removeCallbacks(exitRunnable)
        handler.postDelayed(exitRunnable, 1500)
    }

    /** Set by an explicit "close the app" request; ends the process even if the setting is off. */
    @Volatile
    private var exitRequested = false

    fun requestExit() {
        exitRequested = true
        maybeExit()
    }

    private val exitRunnable = Runnable {
        if ((store.settings.value.exitInBackground || exitRequested) &&
            startedActivities <= 0 &&
            pendingWork <= 0 &&
            !FreezeNotifier.isShowing(this)
        ) {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    companion object {
        fun get(context: Context): GlacierApp = context.applicationContext as GlacierApp
    }
}
