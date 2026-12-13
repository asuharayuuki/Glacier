package app.glacier.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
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
import app.glacier.data.GlacierShortcut

private sealed interface HomeDialog {
    data object AddTab : HomeDialog
    data class RenameTab(val tab: FreezeTab) : HomeDialog
    data class DeleteTab(val tab: FreezeTab) : HomeDialog
    /** "アプリを追加" from the top menu with several tabs: which tab to add to. */
    data object ChooseTab : HomeDialog
    data class PinApp(val pkg: String) : HomeDialog
    data class DeleteShortcut(val shortcut: GlacierShortcut) : HomeDialog
}

/** Section key of the shortcuts block at the top of the home grid. */
private const val SHORTCUTS_SECTION = "__shortcuts__"

/** Grid keys of shortcuts are prefixed so they never clash with package names. */
private const val SC = "sc:"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: MainViewModel,
    snackbar: SnackbarHostState,
    onAddApps: (tabId: String) -> Unit,
    onSettings: () -> Unit,
    onNewShortcut: () -> Unit,
    onEditShortcut: (id: String) -> Unit,
) {
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val shortcuts by vm.shortcuts.collectAsStateWithLifecycle()
    val labels by vm.labels.collectAsStateWithLifecycle()
    val disabledShortcuts by vm.disabledShortcuts.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val root by vm.root.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    var menuKey by remember { mutableStateOf<String?>(null) }
    // The tile whose menu is open or closing: only that tile composes a menu at all
    // (kept after closing so the close animation still plays).
    var menuTile by remember { mutableStateOf<String?>(null) }
    var riskConfirm by remember { mutableStateOf<AppEntry?>(null) }
    var topMenu by remember { mutableStateOf(false) }
    var manageTabs by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val tabOf = remember(tabs) { tabs.flatMap { t -> t.packages.map { it to t } }.toMap() }
    val shortcutById = remember(shortcuts) { shortcuts.associateBy { it.id } }
    // Shortcuts first (like a tab of their own), then every tab, all in one vertical list.
    val sections = remember(shortcuts, tabs, apps) {
        buildList {
        if (shortcuts.isNotEmpty()) {
            add(GridSection(SHORTCUTS_SECTION, shortcuts.map { SC + it.id }) { keys ->
                vm.reorderShortcuts(keys.map { it.removePrefix(SC) })
            })
        }
        tabs.forEach { t ->
            add(GridSection(t.id, t.packages.filter { it in apps }) { vm.reorder(t.id, it) })
        }
        }
    }
    val addApps = {
        if (tabs.size == 1) onAddApps(tabs.first().id) else dialog = HomeDialog.ChooseTab
    }

    // ---- chip bar: one chip per section; tapping scrolls the grid to it ----
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val currentSections by rememberUpdatedState(sections)
    // A tapped chip stays selected even if the grid cannot scroll its section to the top
    // (a short last tab), until the user scrolls by hand.
    var tappedSection by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(gridState) {
        gridState.interactionSource.interactions.collect { if (it is DragInteraction.Start) tappedSection = null }
    }
    // The section in view: the one at the top of the grid, or the last one once the grid is
    // scrolled to its end (short last sections never reach the top, so they would never be
    // selected by scrolling). Read only by the chip bar, so a change recomposes nothing else.
    val selectedSection by remember(gridState) {
        derivedStateOf {
            val list = currentSections
            tappedSection?.takeIf { key -> list.any { it.key == key } }
                ?: if (!gridState.canScrollForward && gridState.canScrollBackward) list.lastOrNull()?.key
                else list.sectionAt(gridState.firstVisibleItemIndex)
        }
    }
    val scrollToSection = { key: String ->
        tappedSection = key
        val index = sections.headerIndexOf(key)
        if (index >= 0) scope.launch { gridState.animateScrollToItem(index) }
    }
    val chips = remember(sections, tabs) {
        sections.map { section ->
            section.key to if (section.key == SHORTCUTS_SECTION) {
                "ショートカット"
            } else {
                tabs.firstOrNull { it.id == section.key }?.name.orEmpty()
            }
        }
    }
    // The bar under the app bar takes the app bar's color, which changes once content scrolls under it.
    // overlappedFraction changes on every scroll frame; reading it directly here would recompose
    // the whole home screen (and every visible tile) each frame. Only the crossing matters.
    val scrolledUnder by remember(scrollBehavior.state) {
        derivedStateOf { scrollBehavior.state.overlappedFraction > 0.01f }
    }
    // Read only while drawing: the color animation then redraws the bar without recomposing
    // the app bar and every chip on each of its frames.
    val barColor = animateColorAsState(
        if (scrolledUnder) MaterialTheme.colorScheme.surfaceContainer
        else MaterialTheme.colorScheme.surface,
        label = "barColor",
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column(Modifier.drawBehind { drawRect(barColor.value) }) {
                TopAppBar(
                    title = { Text("Glacier") },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                    actions = {
                        Box {
                            IconButton(onClick = { topMenu = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "メニュー")
                            }
                            DropdownMenu(expanded = topMenu, onDismissRequest = { topMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("アプリを追加") },
                                    leadingIcon = { Icon(Icons.Filled.Add, null) },
                                    onClick = { topMenu = false; addApps() },
                                )
                                DropdownMenuItem(
                                    text = { Text("新しいショートカット") },
                                    leadingIcon = { Icon(Icons.Outlined.Bolt, null) },
                                    onClick = { topMenu = false; onNewShortcut() },
                                )
                                DropdownMenuItem(
                                    text = { Text("新しいタブ") },
                                    leadingIcon = { Icon(Icons.Outlined.Tab, null) },
                                    onClick = { topMenu = false; dialog = HomeDialog.AddTab },
                                )
                                DropdownMenuItem(
                                    text = { Text("タブを編集") },
                                    leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                                    onClick = { topMenu = false; manageTabs = true },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("設定") },
                                    leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                                    onClick = { topMenu = false; onSettings() },
                                )
                            }
                        }
                    },
                )
                if (chips.size >= 2) {
                    SectionChips(
                        chips = chips,
                        selected = { selectedSection },
                        onSelect = scrollToSection,
                    )
                }
            }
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
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            // Pull down to re-read the frozen state of every app.
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { vm.pullRefresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    return@PullToRefreshBox
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                // Icons are never wider than a cell (8dp content padding each side, 4dp per tile side).
                val cellIcon = remember(maxWidth, settings.gridColumns, settings.iconSize) {
                    minOf(settings.iconSize.dp, (maxWidth - 16.dp) / settings.gridColumns - 8.dp).coerceAtLeast(16.dp)
                }
                SectionedReorderableGrid(
                    sections = sections,
                    onItemClick = { key ->
                        if (!busy) {
                            // A disabled shortcut ignores taps (runShortcut checks again); long press still opens its menu.
                            if (key.startsWith(SC)) vm.runShortcut(key.removePrefix(SC)) else vm.launch(key)
                        }
                    },
                    onItemLongPress = { menuTile = it; menuKey = it },
                    // Dragging may auto-scroll the grid: the chip bar follows the scroll again.
                    onDraggingChange = { if (it) tappedSection = null },
                    // Shortcut and app tiles differ in structure: only reuse a tile for the same kind.
                    itemContentType = { key -> if (key.startsWith(SC)) "shortcut" else "app" },
                    columns = settings.gridColumns,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 96.dp),
                    gridState = gridState,
                    modifier = Modifier.fillMaxSize(),
                    header = { section, index ->
                        val title = if (section.key == SHORTCUTS_SECTION) {
                            "ショートカット"
                        } else {
                            tabs.firstOrNull { it.id == section.key }?.name.orEmpty()
                        }
                        SectionHeader(title, first = index == 0, spacing = settings.sectionSpacing.dp)
                    },
                    empty = { section -> EmptySection(onAddApps = { onAddApps(section.key) }) },
                ) { key, dragging ->
                    if (key.startsWith(SC)) {
                        val shortcut = shortcutById[key.removePrefix(SC)] ?: return@SectionedReorderableGrid
                        val disabled = vm.isShortcutDisabled(shortcut, disabledShortcuts)
                        GridTile(
                            label = vm.shortcutName(shortcut, labels),
                            iconSize = cellIcon,
                            twoLineLabel = settings.twoLineLabels,
                            rowSpacing = settings.rowSpacing.dp,
                            dragging = dragging,
                            frozenMark = false,
                            enabled = !disabled,
                        ) { size ->
                            ShortcutIconImage(shortcut.icon, shortcut.iconPackage, settings.iconPack, size)
                        }
                        if (menuTile == key) ShortcutMenu(
                            title = vm.shortcutName(shortcut, labels),
                            expanded = menuKey == key,
                            canRun = !disabled,
                            onDismiss = { menuKey = null },
                            onRun = { vm.runShortcut(shortcut.id) },
                            onEdit = { onEditShortcut(shortcut.id) },
                            onPin = { vm.pinShortcut(shortcut.id) },
                            onDelete = { dialog = HomeDialog.DeleteShortcut(shortcut) },
                        )
                    } else {
                        val entry = apps[key] ?: return@SectionedReorderableGrid
                        val tab = tabOf[key]
                        AppGridItem(
                            entry = entry,
                            iconPack = settings.iconPack,
                            iconSize = cellIcon,
                            badgePosition = settings.badgePosition,
                            twoLineLabel = settings.twoLineLabels,
                            rowSpacing = settings.rowSpacing.dp,
                            dragging = dragging,
                        )
                        if (menuTile == key) AppMenu(
                            entry = entry,
                            expanded = menuKey == key,
                            otherTabs = tabs.filter { it.id != tab?.id },
                            onDismiss = { menuKey = null },
                            onLaunch = { vm.launch(key) },
                            onToggleFreeze = {
                                if (!entry.frozen && entry.risk != null) riskConfirm = entry else vm.toggleFreeze(key)
                            },
                            onPin = { dialog = HomeDialog.PinApp(key) },
                            onMove = { if (tab != null) vm.moveToTab(tab.id, it.id, key) },
                            onRemove = { if (tab != null) vm.removeFromTab(tab.id, key) },
                            onInfo = {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$key")),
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

    if (manageTabs) {
        ManageTabsDialog(
            tabs = tabs,
            onMove = { tab, delta -> vm.moveTab(tab.id, delta) },
            onRename = { dialog = HomeDialog.RenameTab(it) },
            onDelete = { dialog = HomeDialog.DeleteTab(it) },
            onDismiss = { manageTabs = false },
        )
    }

    when (val d = dialog) {
        HomeDialog.AddTab -> NameDialog(
            title = "新しいタブ",
            initial = "",
            onDismiss = { dialog = null },
            onConfirm = { vm.addTab(it); dialog = null },
        )
        is HomeDialog.RenameTab -> NameDialog(
            title = "タブ名を変更",
            initial = d.tab.name,
            onDismiss = { dialog = null },
            onConfirm = { vm.renameTab(d.tab.id, it); dialog = null },
        )
        is HomeDialog.DeleteTab -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("タブを削除") },
            text = { Text("「${d.tab.name}」を削除しますか？アプリ自体の凍結状態は変わりません。") },
            confirmButton = {
                TextButton(onClick = { vm.deleteTab(d.tab.id); dialog = null }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("キャンセル") } },
        )
        HomeDialog.ChooseTab -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("追加先のタブ") },
            text = {
                LazyColumn {
                    items(tabs, key = { it.id }) { t ->
                        ListItem(
                            modifier = Modifier.clickable { dialog = null; onAddApps(t.id) },
                            leadingContent = { Icon(Icons.Outlined.Tab, null) },
                            headlineContent = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("キャンセル") } },
        )
        is HomeDialog.PinApp -> {
            apps[d.pkg]?.let { PinAppDialog(vm, it, onDismiss = { dialog = null }) }
        }
        is HomeDialog.DeleteShortcut -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("ショートカットを削除") },
            text = { Text("「${vm.shortcutName(d.shortcut, labels)}」を削除しますか？ホーム画面に追加したものも使えなくなります。") },
            confirmButton = {
                TextButton(onClick = { vm.deleteShortcut(d.shortcut.id); dialog = null }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("キャンセル") } },
        )
        null -> Unit
    }
}

/**
 * Title of a block of the home grid (the shortcuts or a tab): the name on the left,
 * with the divider line continuing on the same row. Blocks after the first get [spacing] above
 * (a setting).
 */
@Composable
private fun SectionHeader(title: String, first: Boolean, spacing: Dp) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, top = if (first) 12.dp else spacing, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        HorizontalDivider(Modifier.weight(1f))
    }
}

/** Horizontally scrolling filter chips, one per section of the home grid. */
@Composable
private fun SectionChips(
    chips: List<Pair<String, String>>,
    /** Read here, so a change of section recomposes only this bar. */
    selected: () -> String?,
    onSelect: (String) -> Unit,
) {
    val selectedKey = selected()
    val rowState = rememberLazyListState()
    val selectedIndex = chips.indexOfFirst { it.first == selectedKey }
    // Keep the selected chip in view as the grid scrolls through the sections.
    LaunchedEffect(selectedIndex) {
        if (selectedIndex < 0) return@LaunchedEffect
        val layout = rowState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
        val fullyVisible = item != null &&
            item.offset >= layout.viewportStartOffset &&
            item.offset + item.size <= layout.viewportEndOffset
        if (!fullyVisible) rowState.animateScrollToItem((selectedIndex - 1).coerceAtLeast(0))
    }
    // Chips are 32dp tall; without the 48dp minimum touch height the bar stays compact.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        ) {
            itemsIndexed(chips, key = { _, chip -> chip.first }) { _, (key, label) ->
                FilterChip(
                    selected = key == selectedKey,
                    onClick = { onSelect(key) },
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

/** Rename, reorder and delete tabs (all from the top-right menu). */
@Composable
private fun ManageTabsDialog(
    tabs: List<FreezeTab>,
    onMove: (FreezeTab, Int) -> Unit,
    onRename: (FreezeTab) -> Unit,
    onDelete: (FreezeTab) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("タブを編集") },
        text = {
            LazyColumn {
                items(tabs, key = { it.id }) { t ->
                    val index = tabs.indexOf(t)
                    Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onMove(t, -1) }, enabled = index > 0) {
                            Icon(Icons.Outlined.ArrowUpward, contentDescription = "上へ移動")
                        }
                        IconButton(onClick = { onMove(t, 1) }, enabled = index < tabs.size - 1) {
                            Icon(Icons.Outlined.ArrowDownward, contentDescription = "下へ移動")
                        }
                        IconButton(onClick = { onRename(t) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "名前を変更")
                        }
                        IconButton(onClick = { onDelete(t) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "削除")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
    )
}

@Composable
private fun EmptySection(onAddApps: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "アプリがありません",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAddApps) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("アプリを追加")
        }
    }
}

@Composable
private fun AppGridItem(
    entry: AppEntry,
    iconPack: String?,
    iconSize: Dp,
    badgePosition: BadgePosition,
    twoLineLabel: Boolean,
    rowSpacing: Dp,
    dragging: Boolean,
) {
    val markOnLabel = entry.frozen && badgePosition == BadgePosition.LABEL
    GridTile(entry.label, iconSize, twoLineLabel, rowSpacing, dragging, frozenMark = markOnLabel) { size ->
        AppIcon(entry.packageName, iconPack, entry.frozen && !markOnLabel, size = size)
    }
}

/** An icon with its name below, as on a launcher. [frozenMark] puts the snowflake left of the name. */
@Composable
private fun GridTile(
    label: String,
    iconSize: Dp,
    twoLineLabel: Boolean,
    rowSpacing: Dp,
    dragging: Boolean,
    frozenMark: Boolean,
    /** False: greyed out (a shortcut whose disable condition holds). */
    enabled: Boolean = true,
    icon: @Composable (size: Dp) -> Unit,
) {
    Box(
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
            // Half of the row gap above and below each tile (a setting).
            .padding(vertical = rowSpacing / 2, horizontal = 4.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Already capped to the cell width by the caller.
        val size = iconSize
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = if (enabled) Modifier else Modifier.disabledLook(),
        ) {
            icon(size)
            Spacer(Modifier.height(6.dp))
            val lines = if (twoLineLabel) 2 else 1
            if (frozenMark) {
                // The snowflake is inline text content, so it stays left of the name on either line count.
                Text(
                    text = buildAnnotatedString {
                        appendInlineContent(FROZEN_MARK, "❄")
                        append(' ')
                        append(label)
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
                    text = label,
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

/** Greyscale at the Material disabled opacity; drawing happens on the main thread only. */
private val disabledPaint = Paint().apply {
    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    alpha = 0.38f
}

/** Draws the content in greyscale at the Material disabled opacity. */
private fun Modifier.disabledLook(): Modifier = drawWithContent {
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), disabledPaint)
        drawContent()
        canvas.restore()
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
    onPin: () -> Unit,
    onMove: (FreezeTab) -> Unit,
    onRemove: () -> Unit,
    onInfo: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        MenuTitle(entry.label)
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
        DropdownMenuItem(
            text = { Text("ホーム画面に追加") },
            leadingIcon = { Icon(Icons.Outlined.AddToHomeScreen, null) },
            onClick = { onDismiss(); onPin() },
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
private fun ShortcutMenu(
    title: String,
    expanded: Boolean,
    /** False while its disable condition holds. */
    canRun: Boolean,
    onDismiss: () -> Unit,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        MenuTitle(title)
        DropdownMenuItem(
            text = { Text("実行") },
            leadingIcon = { Icon(Icons.Outlined.PlayArrow, null) },
            onClick = { onDismiss(); onRun() },
            enabled = canRun,
        )
        DropdownMenuItem(
            text = { Text("編集") },
            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
            onClick = { onDismiss(); onEdit() },
        )
        DropdownMenuItem(
            text = { Text("ホーム画面に追加") },
            leadingIcon = { Icon(Icons.Outlined.AddToHomeScreen, null) },
            onClick = { onDismiss(); onPin() },
        )
        DropdownMenuItem(
            text = { Text("削除") },
            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

@Composable
private fun MenuTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    HorizontalDivider()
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
