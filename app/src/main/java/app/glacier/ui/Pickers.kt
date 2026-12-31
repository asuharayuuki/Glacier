@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.glacier.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.data.ActivityItem
import app.glacier.data.AppEntry
import app.glacier.data.IconSpec
import app.glacier.data.ShortcutJson
import app.glacier.shortcut.ShortcutIcons
import app.glacier.tile.TileSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Keeps the full list of installed apps loaded and up to date while the calling screen is shown. */
@Composable
fun UsesCatalog(vm: MainViewModel) {
    DisposableEffect(vm) {
        vm.useCatalog()
        onDispose { vm.releaseCatalog() }
    }
}

/** The bitmap of a shortcut's icon, or null while it loads. */
@Composable
fun rememberShortcutIcon(spec: IconSpec, fallbackPackage: String?, iconPack: String?): ImageBitmap? {
    val context = LocalContext.current
    val cached = remember(spec, fallbackPackage, iconPack) { ShortcutIcons.cached(spec, fallbackPackage, iconPack) }
    // Keyed like [cached] (produceState would keep showing the previous icon when the keys change).
    var bitmap by remember(spec, fallbackPackage, iconPack) { mutableStateOf(cached?.asImageBitmap()) }
    LaunchedEffect(spec, fallbackPackage, iconPack) {
        val loaded = withContext(Dispatchers.IO) { ShortcutIcons.load(context, spec, fallbackPackage, iconPack) }
        // Usually the cached bitmap already shown: no new image, no recomposition while scrolling.
        if (loaded !== cached) bitmap = loaded.asImageBitmap()
    }
    return bitmap
}

/** The icon of a shortcut, from its [IconSpec]. */
@Composable
fun ShortcutIconImage(
    spec: IconSpec,
    fallbackPackage: String?,
    iconPack: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberShortcutIcon(spec, fallbackPackage, iconPack)
    Box(modifier.size(size)) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}

/** A full-screen dialog with a top bar, for the pickers below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullScreenDialog(
    title: String,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = screenBackground) {
            Scaffold(
                containerColor = screenBackground,
                topBar = {
                    TopAppBar(
                        navigationIcon = { NavButton(onDismiss, Icons.Outlined.Close, "閉じる") },
                        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        actions = { actions() },
                        colors = opaqueBarColors(),
                    )
                },
                content = content,
            )
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { content() }
}

/** Lowercased name and package of each app, made once per list so typing does not redo it. */
fun searchKeys(apps: List<AppEntry>): List<String> = apps.map { (it.label + "\n" + it.packageName).lowercase() }

/**
 * [apps] (with their [keys] from [searchKeys]) that match [query] and [keep], recomputed only
 * when one of them changes, not on every recomposition (e.g. each checkbox tap).
 */
@Composable
fun rememberFiltered(apps: List<AppEntry>, keys: List<String>, query: String, keep: (AppEntry) -> Boolean, vararg filterKeys: Any?): List<AppEntry> {
    val q = query.trim().lowercase()
    return remember(apps, keys, q, *filterKeys) {
        apps.filterIndexed { i, e -> keep(e) && (q.isEmpty() || keys[i].contains(q)) }
    }
}

/** Installed apps matching [query], user apps or system apps, by name. */
@Composable
private fun rememberAppList(apps: Map<String, AppEntry>, query: String, system: Boolean?): List<AppEntry> {
    val sorted = remember(apps) { apps.values.sortedWith(compareBy({ it.isSystem }, { it.label.lowercase() })) }
    val keys = remember(sorted) { searchKeys(sorted) }
    return rememberFiltered(sorted, keys, query, { system == null || it.isSystem == system }, system)
}

/**
 * Picks apps from the installed ones: several with [multiSelect] (confirmed with "完了"),
 * otherwise one, picked with a tap.
 */
@Composable
fun AppPickerDialog(
    vm: MainViewModel,
    title: String,
    multiSelect: Boolean,
    initial: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    UsesCatalog(vm)
    val apps by vm.apps.collectAsStateWithLifecycle()
    val catalogReady by vm.catalogReady.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    // Keeps the order apps were picked in.
    var selection by remember { mutableStateOf(initial) }
    val shown = rememberAppList(apps, query, showSystem)

    FullScreenDialog(
        title = title,
        onDismiss = onDismiss,
        actions = {
            if (multiSelect) TextButton(onClick = { onConfirm(selection) }) { Text("完了（${selection.size}）") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(query, { query = it }, "アプリ名・パッケージ名で検索")
            ConnectedToggle(
                labels = listOf("ユーザー", "システム"),
                selected = if (showSystem) 1 else 0,
                onSelect = { showSystem = it == 1 },
            )
            when {
                !catalogReady -> Centered { LoadingIndicator() }
                shown.isEmpty() -> Centered { Text("該当するアプリがありません", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    segmentedItems(shown, key = { it.packageName }) { entry, shapes ->
                        val checked = entry.packageName in selection
                        val toggle = {
                            if (multiSelect) {
                                selection = if (checked) selection - entry.packageName else selection + entry.packageName
                            } else {
                                onConfirm(listOf(entry.packageName))
                            }
                        }
                        SegmentedListItem(
                            onClick = toggle,
                            shapes = shapes,
                            colors = groupItemColors(),
                            leadingContent = { AppIcon(entry.packageName, settings.iconPack, entry.frozen, size = 40.dp) },
                            supportingContent = { Text(entry.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = if (multiSelect) {
                                { Checkbox(checked = checked, onCheckedChange = { toggle() }) }
                            } else {
                                null
                            },
                        ) { Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

/** Lists every activity of [packageName] (exported or not) and picks one. */
@Composable
fun ActivityPickerDialog(
    vm: MainViewModel,
    packageName: String,
    onDismiss: () -> Unit,
    onPick: (ActivityItem) -> Unit,
) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val list by produceState<List<ActivityItem>?>(null, packageName) { value = vm.activities(packageName) }
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim().lowercase()

    FullScreenDialog(title = "アクティビティ: ${apps[packageName]?.label ?: packageName}", onDismiss = onDismiss) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(query, { query = it }, "名前・クラス名で検索")
            val items = list
            when {
                items == null -> Centered { LoadingIndicator() }
                items.isEmpty() -> Centered {
                    Text("アクティビティが見つかりません", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    segmentedItems(
                        items.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.className.lowercase().contains(q) },
                        key = { it.className },
                    ) { a, shapes ->
                        SegmentedListItem(
                            onClick = { onPick(a) },
                            shapes = shapes,
                            colors = groupItemColors(),
                            overlineContent = when {
                                a.launcher -> { { Text("ランチャー", color = MaterialTheme.colorScheme.primary) } }
                                !a.exported -> { { Text("非公開（Root が必要）", color = MaterialTheme.colorScheme.tertiary) } }
                                else -> null
                            },
                            content = { Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    a.className.removePrefix(packageName),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Picks a shortcut icon: automatic (the app it opens), any installed app's icon,
 * any icon of an installed icon pack or an image file; with [symbols] also the single-color ones for tiles.
 */
@Composable
fun IconPickerDialog(
    vm: MainViewModel,
    autoLabel: String,
    fallbackPackage: String?,
    onDismiss: () -> Unit,
    onPick: (IconSpec) -> Unit,
    symbols: Boolean = false,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    FullScreenDialog(title = "アイコンを選択", onDismiss = onDismiss) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val tabs = remember(symbols) { IconTab.entries.filter { symbols || it != IconTab.Symbols } }
            PrimaryTabRow(selectedTabIndex = tab, containerColor = screenBackground) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t.label, maxLines = 1) }) }
            }
            when (tabs[tab]) {
                IconTab.Symbols -> SymbolTab(onPick)
                IconTab.Apps -> AppIconTab(vm, autoLabel, fallbackPackage, settings.iconPack, onPick)
                IconTab.Packs -> IconPackTab(vm, onPick)
                IconTab.Files -> FileIconTab(vm, onPick)
            }
        }
    }
}

private enum class IconTab(val label: String) {
    Symbols("記号"),
    Apps("アプリ"),
    Packs("パック"),
    Files("ファイル"),
}

@Composable
private fun SymbolTab(onPick: (IconSpec) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(64.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp)) {
                SegmentedListItem(
                    onClick = { onPick(IconSpec.Auto) },
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    colors = groupItemColors(),
                    leadingContent = { Icon(Icons.Outlined.AutoAwesome, null) },
                    supportingContent = { Text("機能に合わせたアイコンにします") },
                ) { Text("自動") }
            }
        }
        items(TileSymbols.all, key = { it.name }) { symbol ->
            Box(
                Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable { onPick(IconSpec.Symbol(symbol.name)) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(symbol.drawable), contentDescription = symbol.label, modifier = Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun AppIconTab(
    vm: MainViewModel,
    autoLabel: String,
    fallbackPackage: String?,
    iconPack: String?,
    onPick: (IconSpec) -> Unit,
) {
    UsesCatalog(vm)
    val apps by vm.apps.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val shown = rememberAppList(apps, query, system = null)
    Column {
        SearchField(query, { query = it }, "アプリ名・パッケージ名で検索")
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "auto") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    SegmentedListItem(
                        onClick = { onPick(IconSpec.Auto) },
                        shapes = ListItemDefaults.segmentedShapes(0, shown.size + 1),
                        colors = groupItemColors(),
                        leadingContent = {
                            if (fallbackPackage != null) {
                                ShortcutIconImage(IconSpec.Auto, fallbackPackage, iconPack, 40.dp)
                            } else {
                                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(40.dp).padding(8.dp))
                            }
                        },
                        supportingContent = { Text(autoLabel) },
                    ) { Text("自動") }
                }
            }
            segmentedItems(shown, key = { it.packageName }, offset = 1, total = shown.size + 1) { entry, shapes ->
                SegmentedListItem(
                    onClick = { onPick(IconSpec.App(entry.packageName)) },
                    shapes = shapes,
                    colors = groupItemColors(),
                    leadingContent = { AppIcon(entry.packageName, iconPack, frozen = false, size = 40.dp) },
                    supportingContent = { Text(entry.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                ) { Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

const val NO_FILE_PICKER = "ファイルを選ぶアプリを開けません。「ファイル」アプリを凍結している場合は解凍してください"

/** Launches a system file picker; false if there is none, e.g. because it is frozen. */
fun <I> ActivityResultLauncher<I>.tryLaunch(input: I): Boolean = try {
    launch(input)
    true
} catch (e: ActivityNotFoundException) {
    false
}

/** Picks an image file; Glacier keeps its own copy, so the original may be deleted afterwards. */
@Composable
private fun FileIconTab(vm: MainViewModel, onPick: (IconSpec) -> Unit) {
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    // Shown here: a snackbar of the screen below would be hidden by this full-screen dialog.
    var error by remember { mutableStateOf<String?>(null) }
    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            error = null
            scope.launch {
                val icon = vm.importIcon(uri)
                importing = false
                if (icon != null) onPick(icon) else error = "画像を読み込めませんでした"
            }
        }
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(
            "PNG・JPEG・WebP などの画像ファイルをアイコンにします。Glacier に取り込むので、元のファイルは後で消しても大丈夫です。正方形でない画像は、透明な余白を付けて正方形にします。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilledTonalButton(
            onClick = { error = if (openImage.tryLaunch(arrayOf("image/*"))) null else NO_FILE_PICKER },
            enabled = !importing,
            shapes = ButtonDefaults.shapes(),
        ) {
            Icon(Icons.Outlined.Image, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("画像ファイルを選択")
        }
        if (importing) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun IconPackTab(vm: MainViewModel, onPick: (IconSpec) -> Unit) {
    val packs by vm.iconPacks.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadIconPacks() }
    var selectedPack by rememberSaveable { mutableStateOf<String?>(null) }
    val pack = selectedPack?.takeIf { p -> packs.any { it.packageName == p } } ?: packs.firstOrNull()?.packageName
    if (pack == null) {
        Centered {
            Text(
                "対応するアイコンパック（ADW / Nova 形式）がインストールされていません",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val names by produceState<List<String>?>(null, pack) { value = null; value = vm.iconPackDrawables(pack) }
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim().lowercase()
    Column {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            packs.forEach { p ->
                FilterChip(
                    selected = p.packageName == pack,
                    onClick = { selectedPack = p.packageName },
                    label = { Text(p.label) },
                )
            }
        }
        SearchField(query, { query = it }, "アイコン名で検索")
        val list = names
        when {
            list == null -> Centered { LoadingIndicator() }
            list.isEmpty() -> Centered {
                Text("このアイコンパックからアイコンを読み込めませんでした", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(64.dp),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            ) {
                items(list.filter { q.isEmpty() || it.lowercase().contains(q) }, key = { it }) { name ->
                    PackIconCell(pack, name) { onPick(IconSpec.Pack(pack, name)) }
                }
            }
        }
    }
}

@Composable
private fun PackIconCell(pack: String, name: String, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState(
        initialValue = remember(pack, name) { ShortcutIcons.cachedPackIcon(pack, name)?.asImageBitmap() },
        pack, name,
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { ShortcutIcons.loadPackIcon(context, pack, name) }?.asImageBitmap()
        }
    }
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { Image(it, contentDescription = name, modifier = Modifier.fillMaxSize()) }
    }
}

/** Keeps a picked icon when Glacier's process ends in the background. */
private val IconSpecSaver = Saver<IconSpec, String>(
    save = { ShortcutJson.iconJson(it).toString() },
    restore = { ShortcutJson.iconFrom(JSONObject(it)) },
)

/** Name and icon for pinning an app to the home screen. */
@Composable
fun PinAppDialog(vm: MainViewModel, entry: AppEntry, onDismiss: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(entry.label) }
    var icon by rememberSaveable(stateSaver = IconSpecSaver) { mutableStateOf<IconSpec>(IconSpec.Auto) }
    var picking by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ホーム画面に追加") },
        text = {
            Column {
                Text(
                    "タップすると、凍結中なら解凍してから「${entry.label}」を開きます。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.size(16.dp))
                IconAndName(
                    icon = icon,
                    fallbackPackage = entry.packageName,
                    iconPack = settings.iconPack,
                    name = name,
                    onNameChange = { name = it },
                    onPickIcon = { picking = true },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.pinApp(entry.packageName, name, icon); onDismiss() }) { Text("追加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
    if (picking) {
        IconPickerDialog(
            vm = vm,
            autoLabel = "${entry.label} のアイコン",
            fallbackPackage = entry.packageName,
            onDismiss = { picking = false },
            onPick = { icon = it; picking = false },
        )
    }
}

/** Icon (tap to change) beside a name field; used by the pin dialog and the shortcut editor. */
@Composable
fun IconAndName(
    icon: IconSpec,
    fallbackPackage: String?,
    iconPack: String?,
    name: String,
    onNameChange: (String) -> Unit,
    onPickIcon: () -> Unit,
    namePlaceholder: String? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onPickIcon).padding(6.dp),
            ) {
                ShortcutIconImage(icon, fallbackPackage, iconPack, 56.dp)
            }
            TextButton(onClick = onPickIcon, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("変更") }
        }
        Spacer(Modifier.width(12.dp))
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("名前") },
            placeholder = namePlaceholder?.let { { Text(it) } },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}
