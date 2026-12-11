package app.glacier.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.GlacierApp
import app.glacier.ui.theme.GlacierTheme

private enum class Screen { Home, AddApps, Settings, EditShortcut }

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            GlacierTheme(dynamicColor = settings.dynamicColor) {
                var screen by rememberSaveable { mutableStateOf(Screen.Home) }
                var addTarget by rememberSaveable { mutableStateOf<String?>(null) }
                val snackbar = remember { SnackbarHostState() }
                LaunchedEffect(Unit) {
                    vm.messages.collect { snackbar.showSnackbar(it) }
                }
                LaunchedEffect(Unit) {
                    vm.exitRequests.collect {
                        (application as GlacierApp).requestExit()
                        finishAndRemoveTask()
                    }
                }
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        val forward = targetState.ordinal > initialState.ordinal || initialState == Screen.Home
                        val dir = if (forward) 1 else -1
                        (slideInHorizontally { it / 4 * dir } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 4 * dir } + fadeOut())
                    },
                    label = "screen",
                ) { s ->
                    when (s) {
                        Screen.Home -> HomeScreen(
                            vm = vm,
                            snackbar = snackbar,
                            onAddApps = { tabId ->
                                vm.selectTab(tabId)
                                addTarget = tabId
                                screen = Screen.AddApps
                            },
                            onSettings = { screen = Screen.Settings },
                            onNewShortcut = {
                                vm.startNewShortcut()
                                screen = Screen.EditShortcut
                            },
                            onEditShortcut = { id ->
                                vm.startEditShortcut(id)
                                screen = Screen.EditShortcut
                            },
                        )
                        Screen.AddApps -> AddAppsScreen(vm, addTarget, onBack = { screen = Screen.Home })
                        Screen.Settings -> SettingsScreen(vm, snackbar, onBack = { screen = Screen.Home })
                        Screen.EditShortcut -> ShortcutEditScreen(vm, onBack = { screen = Screen.Home })
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
