@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.glacier.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import app.glacier.data.AppEntry
import app.glacier.data.AppSort
import java.text.DateFormat
import java.util.Date
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Keeps the checked apps when Glacier's process ends in the background. */
private val SelectionSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAppsScreen(vm: MainViewModel, targetTabId: String?, onBack: () -> Unit) {
    UsesCatalog(vm)
    val apps by vm.apps.collectAsStateWithLifecycle()
    val tabs by vm.tabs.collectAsStateWithLifecycle()
    val selectedId by vm.selectedTab.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val catalogReady by vm.catalogReady.collectAsStateWithLifecycle()
    val tab = tabs.firstOrNull { it.id == targetTabId } ?: tabs.firstOrNull { it.id == selectedId } ?: tabs.first()

    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    // Saveable, so the selection is still there after returning from another app.
    var selection by rememberSaveable(tab.id, stateSaver = SelectionSaver) { mutableStateOf(tab.packages.toSet()) }

    // Risky apps being newly added need confirmation before saving.
    var riskyToConfirm by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    val commit = { packages: Set<String> ->
        vm.applySelection(tab.id, packages)
        onBack()
    }
    val save = {
        val risky = (selection - tab.packages.toSet()).mapNotNull { apps[it] }.filter { it.risk != null }
        if (risky.isEmpty()) commit(selection) else riskyToConfirm = risky
    }
    BackHandler(onBack = onBack)

    var sortMenu by remember { mutableStateOf(false) }
    val sort = settings.addSort
    val all = remember(apps, sort) {
        val byName = compareBy<AppEntry> { it.label.lowercase() }
        apps.values.sortedWith(
            when (sort) {
                AppSort.NAME -> byName
                AppSort.INSTALL_TIME -> compareByDescending<AppEntry> { it.installTime }.then(byName)
            },
        )
    }
    // Which other tab each app is registered in (an app belongs to one tab only).
    val otherTabOf = remember(tabs, tab.id) {
        buildMap { tabs.filter { it.id != tab.id }.forEach { t -> t.packages.forEach { putIfAbsent(it, t.name) } } }
    }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val userCount = remember(all) { all.count { !it.isSystem } }
    val keys = remember(all) { searchKeys(all) }
    val shown = rememberFiltered(all, keys, query, { it.isSystem == showSystem }, showSystem)

    Scaffold(
        containerColor = screenBackground,
        topBar = {
            TopAppBar(
                colors = opaqueBarColors(),
                navigationIcon = { NavButton(onBack) },
                title = {
                    Column {
                        Text("アプリを追加")
                        Text(
                            "追加先: ${tab.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "並べ替え")
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            listOf(
                                Triple(AppSort.NAME, "名前順", Icons.Outlined.SortByAlpha),
                                Triple(AppSort.INSTALL_TIME, "インストール日時順（新しい順）", Icons.Outlined.Schedule),
                            ).forEach { (value, label, icon) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    leadingIcon = { Icon(icon, null) },
                                    trailingIcon = { RadioButton(selected = sort == value, onClick = null) },
                                    onClick = { vm.setAddSort(value); sortMenu = false },
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = save,
                icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                text = { Text("保存（${selection.size}）") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(query, { query = it }, "アプリ名・パッケージ名で検索")
            ConnectedToggle(
                labels = listOf("ユーザー（$userCount）", "システム（${all.size - userCount}）"),
                selected = if (showSystem) 1 else 0,
                onSelect = { showSystem = it == 1 },
            )

            when {
                !catalogReady -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
                shown.isEmpty() -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Outlined.SearchOff,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.outline,
                    )
                    Text("該当するアプリがありません", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)) {
                    segmentedItems(shown, key = { it.packageName }) { entry, shapes ->
                        val checked = entry.packageName in selection
                        val toggle = {
                            selection = if (checked) selection - entry.packageName else selection + entry.packageName
                        }
                        SegmentedListItem(
                            onClick = toggle,
                            shapes = shapes,
                            leadingContent = {
                                AppIcon(entry.packageName, settings.iconPack, entry.frozen, size = 42.dp)
                            },
                            overlineContent = run {
                                val otherTab = otherTabOf[entry.packageName]
                                if (!entry.frozen && otherTab == null) return@run null
                                {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (entry.frozen) {
                                            Tag(Icons.Filled.AcUnit, "凍結中", MaterialTheme.colorScheme.primary)
                                        }
                                        if (entry.frozen && otherTab != null) Spacer(Modifier.width(12.dp))
                                        if (otherTab != null) {
                                            Tag(
                                                Icons.Outlined.Tab,
                                                if (checked) "「$otherTab」から移動" else "「$otherTab」に登録済み",
                                                MaterialTheme.colorScheme.tertiary,
                                            )
                                        }
                                    }
                                }
                            },
                            supportingContent = { Column {
                                if (entry.risk != null) {
                                    Tag(Icons.Outlined.Warning, "凍結注意: ${entry.risk}", MaterialTheme.colorScheme.error)
                                }
                                val text = if (sort == AppSort.INSTALL_TIME && entry.installTime > 0) {
                                    dateFormat.format(Date(entry.installTime)) + " ・ " + entry.packageName
                                } else {
                                    entry.packageName
                                }
                                Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } },
                            trailingContent = { Checkbox(checked = checked, onCheckedChange = { toggle() }) },
                            // Frozen apps sit a step back from the others.
                            colors = groupItemColors(
                                if (entry.frozen) MaterialTheme.colorScheme.surfaceContainerLow else groupContainer,
                            ),
                        ) { Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }

    if (riskyToConfirm.isNotEmpty()) {
        RiskDialog(
            apps = riskyToConfirm,
            message = "次のアプリを凍結すると、端末が正常に動作しなくなったり、元に戻せなくなったりする恐れがあります。",
            confirmText = "このまま追加",
            dismissText = "これらを除いて追加",
            onConfirm = { riskyToConfirm = emptyList(); commit(selection) },
            onDismiss = {
                val excluded = riskyToConfirm.map { it.packageName }.toSet()
                riskyToConfirm = emptyList()
                commit(selection - excluded)
            },
            onCancel = { riskyToConfirm = emptyList() },
        )
    }
}

@Composable
private fun Tag(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(text, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Confirmation for freezing / adding apps that can break the device. */
@Composable
fun RiskDialog(
    apps: List<AppEntry>,
    message: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("凍結に注意が必要なアプリ") },
        text = {
            Column {
                Text(message)
                Spacer(Modifier.size(12.dp))
                LazyColumn {
                    items(apps, key = { it.packageName }) { app ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(app.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                app.risk.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissText) } },
    )
}
