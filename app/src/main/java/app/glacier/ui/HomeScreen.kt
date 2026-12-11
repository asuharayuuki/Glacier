package app.glacier.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.data.AppEntry
import app.glacier.data.BadgePosition
import app.glacier.data.FreezeTab

private sealed interface TabDialog {
    data object Add : TabDialog
    data class Rename(val tab: FreezeTab) : TabDialog
    data class Delete(val tab: FreezeTab) : TabDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: MainViewModel,
    snackbar: SnackbarHostState,
    onAddApps: (tabId: String) -> Unit,
    onSettings: () -> Unit,
) {
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val selectedId by vm.selectedTab.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val root by vm.root.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val tab = tabs.firstOrNull { it.id == selectedId } ?: tabs.first()
    val tabIndex = tabs.indexOf(tab)
    var dialog by remember { mutableStateOf<TabDialog?>(null) }
    var menuPkg by remember { mutableStateOf<String?>(null) }
    var riskConfirm by remember { mutableStateOf<AppEntry?>(null) }
    var tabMenu by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()
    var reordering by remember { mutableStateOf(false) }
    val pagerState = rememberPagerState(initialPage = tabIndex.coerceAtLeast(0)) { tabs.size }
    val currentTabs by rememberUpdatedState(tabs)

    // Swiping the pager selects the tab.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            currentTabs.getOrNull(page)?.let { vm.selectTab(it.id) }
        }
    }
    // A tab selected elsewhere (new tab, deleted tab) moves the pager.
    // The tab actually on screen; menus and "add apps" act on this one.
    val shownTab = tabs.getOrNull(pagerState.currentPage) ?: tab
    LaunchedEffect(tabIndex, tabs.size) {
        if (tabIndex >= 0 && tabIndex != pagerState.currentPage && !pagerState.isScrollInProgress) {
            withFrameNanos { } // let the pager measure a newly added page first
            pagerState.animateScrollToPage(tabIndex)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Glacier") },
                scrollBehavior = scrollBehavior,
                actions = {
                    Box {
                        IconButton(onClick = { tabMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "メニュー")
                        }
                        DropdownMenu(expanded = tabMenu, onDismissRequest = { tabMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("アプリを追加") },
                                leadingIcon = { Icon(Icons.Filled.Add, null) },
                                onClick = { tabMenu = false; onAddApps(shownTab.id) },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("新しいタブ") },
                                leadingIcon = { Icon(Icons.Outlined.Tab, null) },
                                onClick = { tabMenu = false; dialog = TabDialog.Add },
                            )
                            DropdownMenuItem(
                                text = { Text("タブ名を変更") },
                                leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                                onClick = { tabMenu = false; dialog = TabDialog.Rename(shownTab) },
                            )
                            DropdownMenuItem(
                                text = { Text("タブを削除") },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                onClick = { tabMenu = false; dialog = TabDialog.Delete(shownTab) },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("設定") },
                                leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                                onClick = { tabMenu = false; onSettings() },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (!busy) vm.freezeAllAndExit() },
                icon = { Icon(Icons.Filled.AcUnit, contentDescription = null) },
                text = { Text("すべて凍結") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (root == false) RootWarning(onRetry = { vm.checkRoot() })

            PrimaryScrollableTabRow(
                selectedTabIndex = pagerState.currentPage.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)),
                edgePadding = 8.dp,
            ) {
                tabs.forEachIndexed { index, t ->
                    Tab(
                        selected = index == pagerState.currentPage,
                        onClick = {
                            vm.selectTab(t.id)
                            scope.launch { pagerState.animateScrollToPage(index) }
                        },
                        text = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            // Swipe the list horizontally to switch tabs (disabled while an icon is being dragged).
            HorizontalPager(
                state = pagerState,
                key = { tabs.getOrNull(it)?.id ?: it },
                userScrollEnabled = !reordering,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageTab = tabs.getOrNull(page) ?: return@HorizontalPager
                val packages = pageTab.packages.filter { it in apps }
                // Pull down to re-read the frozen state of every app.
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { vm.pullRefresh() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        packages.isEmpty() -> EmptyTab { onAddApps(pageTab.id) }
                        else -> ReorderableAppGrid(
                            items = packages,
                            onReorder = { vm.reorder(pageTab.id, it) },
                            onItemClick = { if (!busy) vm.launch(it) },
                            onItemLongPress = { menuPkg = it },
                            onDraggingChange = { reordering = it },
                            columns = settings.gridColumns,
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) { pkg, dragging ->
                            val entry = apps[pkg] ?: return@ReorderableAppGrid
                            AppGridItem(
                                entry = entry,
                                iconPack = settings.iconPack,
                                iconSize = settings.iconSize.dp,
                                badgePosition = settings.badgePosition,
                                twoLineLabel = settings.twoLineLabels,
                                dragging = dragging,
                            )
                            AppMenu(
                                entry = entry,
                                expanded = menuPkg == pkg && page == pagerState.currentPage,
                                otherTabs = tabs.filter { it.id != pageTab.id },
                                onDismiss = { menuPkg = null },
                                onLaunch = { vm.launch(pkg) },
                                onToggleFreeze = {
                                    if (!entry.frozen && entry.risk != null) riskConfirm = entry else vm.toggleFreeze(pkg)
                                },
                                onMove = { vm.moveToTab(pageTab.id, it.id, pkg) },
                                onRemove = { vm.removeFromTab(pageTab.id, pkg) },
                                onInfo = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    riskConfirm?.let { entry ->
        RiskDialog(
            apps = listOf(entry),
            message = "このアプリを凍結すると、端末が正常に動作しなくなったり、元に戻せなくなったりする恐れがあります。",
            confirmText = "凍結する",
            dismissText = "キャンセル",
            onConfirm = { riskConfirm = null; vm.toggleFreeze(entry.packageName) },
            onDismiss = { riskConfirm = null },
            onCancel = { riskConfirm = null },
        )
    }

    when (val d = dialog) {
        TabDialog.Add -> NameDialog(
            title = "新しいタブ",
            initial = "",
            onDismiss = { dialog = null },
            onConfirm = { vm.addTab(it); dialog = null },
        )
        is TabDialog.Rename -> NameDialog(
            title = "タブ名を変更",
            initial = d.tab.name,
            onDismiss = { dialog = null },
            onConfirm = { vm.renameTab(d.tab.id, it); dialog = null },
        )
        is TabDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("タブを削除") },
            text = { Text("「${d.tab.name}」を削除しますか？アプリ自体の凍結状態は変わりません。") },
            confirmButton = {
                TextButton(onClick = { vm.deleteTab(d.tab.id); dialog = null }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("キャンセル") } },
        )
        null -> Unit
    }
}

@Composable
private fun AppGridItem(
    entry: AppEntry,
    iconPack: String?,
    iconSize: Dp,
    badgePosition: BadgePosition,
    twoLineLabel: Boolean,
    dragging: Boolean,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (dragging) {
                    Modifier.background(
                        MaterialTheme.colorScheme.surfaceContainerHighest,
                        RoundedCornerShape(16.dp),
                    )
                } else {
                    Modifier
                },
            )
            .padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Never wider than the cell, so a large icon still fits with many columns.
        val size = minOf(iconSize, maxWidth)
        val markOnLabel = entry.frozen && badgePosition == BadgePosition.LABEL
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppIcon(entry.packageName, iconPack, entry.frozen && !markOnLabel, size = size)
            Spacer(Modifier.height(6.dp))
            val lines = if (twoLineLabel) 2 else 1
            if (markOnLabel) {
                // The snowflake is inline text content, so it stays left of the name on either line count.
                Text(
                    text = buildAnnotatedString {
                        appendInlineContent(FROZEN_MARK, "❄")
                        append('\u00A0')
                        append(entry.label)
                    },
                    inlineContent = frozenMarkContent,
                    style = MaterialTheme.typography.labelMedium,
                    minLines = lines,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.labelMedium,
                    minLines = lines,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val FROZEN_MARK = "frozen"

private val frozenMarkContent = mapOf(
    FROZEN_MARK to InlineTextContent(
        Placeholder(width = 1.1.em, height = 1.1.em, placeholderVerticalAlign = PlaceholderVerticalAlign.Center),
    ) {
        Icon(
            Icons.Filled.AcUnit,
            contentDescription = "凍結中",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxSize(),
        )
    },
)

@Composable
private fun AppMenu(
    entry: AppEntry,
    expanded: Boolean,
    otherTabs: List<FreezeTab>,
    onDismiss: () -> Unit,
    onLaunch: () -> Unit,
    onToggleFreeze: () -> Unit,
    onMove: (FreezeTab) -> Unit,
    onRemove: () -> Unit,
    onInfo: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Text(
            entry.label,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("起動") },
            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
            onClick = { onDismiss(); onLaunch() },
        )
        DropdownMenuItem(
            text = { Text(if (entry.frozen) "解凍" else "凍結") },
            leadingIcon = { Icon(if (entry.frozen) Icons.Outlined.LockOpen else Icons.Filled.AcUnit, null) },
            onClick = { onDismiss(); onToggleFreeze() },
        )
        otherTabs.forEach { t ->
            DropdownMenuItem(
                text = { Text("「${t.name}」へ移動", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                onClick = { onDismiss(); onMove(t) },
            )
        }
        DropdownMenuItem(
            text = { Text("このタブから削除") },
            leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, null) },
            onClick = { onDismiss(); onRemove() },
        )
        DropdownMenuItem(
            text = { Text("アプリ情報") },
            leadingIcon = { Icon(Icons.Outlined.Info, null) },
            onClick = { onDismiss(); onInfo() },
        )
    }
}

@Composable
private fun EmptyTab(onAddApps: () -> Unit) {
    Column(
        // Scrollable so the pull-to-refresh gesture also works on an empty tab.
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Outlined.Apps,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(16.dp))
        Text("このタブにはアプリがありません", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "凍結したいアプリを追加してください。長押しでドラッグすると並べ替えられます。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        FilledTonalButton(onClick = onAddApps) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("アプリを追加")
        }
    }
}

@Composable
private fun RootWarning(onRetry: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Warning, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(
                "Root 権限を取得できません。凍結・解凍には Root が必要です。",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) { Text("再確認") }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("タブ名") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}
