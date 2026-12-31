@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.glacier.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.R
import app.glacier.data.QuickTile
import app.glacier.data.TileAction
import app.glacier.data.TileJson
import app.glacier.tile.QuickTiles
import org.json.JSONObject

/** Keeps the tile being edited when Glacier's process ends in the background (e.g. while picking an image). */
private val TileSaver = Saver<QuickTile?, String>(
    save = { it?.let { t -> TileJson.toJson(t).toString() }.orEmpty() },
    restore = { if (it.isEmpty()) null else TileJson.fromJson(JSONObject(it)) },
)

/** Lists the quick settings tiles and edits them. */
@Composable
fun TilesScreen(vm: MainViewModel, snackbar: SnackbarHostState, onBack: () -> Unit) {
    var editing by rememberSaveable(stateSaver = TileSaver) { mutableStateOf<QuickTile?>(null) }
    val tile = editing
    if (tile == null) {
        TileList(vm, snackbar, onEdit = { editing = it }, onBack = onBack)
    } else {
        TileEditor(vm, tile, onChange = { editing = it }, onClose = { editing = null })
    }
}

@Composable
private fun TileList(vm: MainViewModel, snackbar: SnackbarHostState, onEdit: (QuickTile) -> Unit, onBack: () -> Unit) {
    val tiles by vm.tiles.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = screenBackground,
        topBar = {
            TopAppBar(
                navigationIcon = { NavButton(onBack) },
                title = { Text("クイック設定タイル") },
                colors = opaqueBarColors(),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            SegmentedGroup("いつでも使えるタイル", first = true) {
                row { shapes ->
                    SegmentedListItem(
                        shapes = shapes,
                        colors = groupItemColors(),
                        leadingContent = {
                            TileCircle(40.dp) {
                                Icon(
                                    painterResource(R.drawable.ic_ac_unit), null,
                                    Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        },
                        supportingContent = { Text("メイン画面を開きます") },
                        trailingContent = { AddToPanelButton { vm.addTileToPanel(null) } },
                    ) { Text(stringResource(R.string.tile_open)) }
                }
            }
            SegmentedGroup("カスタムタイル", summary = "${QuickTile.MAX_TILES} 個まで作れます。") {
                tiles.forEach { t ->
                    row { shapes ->
                        val look = rememberTileLook(vm, t)
                        SegmentedListItem(
                            onClick = { onEdit(t) },
                            shapes = shapes,
                            colors = groupItemColors(),
                            leadingContent = { TileIcon(look?.second, 40.dp) },
                            supportingContent = { Text(actionText(vm, t.action), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { AddToPanelButton { vm.addTileToPanel(t) } },
                        ) { Text(look?.first.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                if (tiles.size < QuickTile.MAX_TILES) {
                    row { shapes ->
                        SegmentedListItem(
                            onClick = { vm.newTile()?.let(onEdit) },
                            shapes = shapes,
                            colors = groupItemColors(),
                            leadingContent = { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.primary) },
                        ) { Text("タイルを作る", color = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
            Text(
                (if (QuickTiles.canRequestAdd) "右のボタンか、" else "") +
                    "クイック設定パネルの編集画面から、パネルに追加できます。\n" +
                    "タイルが動くのは、押したときと設定を変えたときだけです。バックグラウンドには常駐しません。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun AddToPanelButton(onClick: () -> Unit) {
    if (!QuickTiles.canRequestAdd) return
    IconButton(onClick = onClick) {
        Icon(Icons.Outlined.AddCircleOutline, contentDescription = "クイック設定パネルに追加")
    }
}

private enum class TilePicker { Icon, App, Shortcut }

@Composable
private fun TileEditor(vm: MainViewModel, tile: QuickTile, onChange: (QuickTile) -> Unit, onClose: () -> Unit) {
    val tiles by vm.tiles.collectAsStateWithLifecycle()
    val shortcuts by vm.shortcuts.collectAsStateWithLifecycle()
    val labels by vm.labels.collectAsStateWithLifecycle()
    val saved = tiles.firstOrNull { it.slot == tile.slot }
    var picker by rememberSaveable { mutableStateOf<TilePicker?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val discard = { onClose(); vm.discardTile(); Unit }
    val back = { if (tile != (saved ?: QuickTile(tile.slot))) confirmDiscard = true else discard() }
    val look = rememberTileLook(vm, tile)
    val target = targetText(vm, tile.action) ?: SHORTCUT_GONE
    BackHandler(onBack = back)

    Scaffold(
        containerColor = screenBackground,
        topBar = {
            TopAppBar(
                navigationIcon = { NavButton(back) },
                title = { Text(if (saved == null) "新しいタイル" else "タイルを編集") },
                actions = {
                    if (saved != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, contentDescription = "削除") }
                    }
                    Button(
                        onClick = {
                            vm.saveTile(tile.copy(label = tile.label.trim(), subtitle = tile.subtitle.trim()))
                            onClose()
                        },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(start = 4.dp, end = 8.dp),
                    ) { Text("保存") }
                },
                colors = opaqueBarColors(),
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
        ) {
            SegmentedGroup("機能", first = true) {
                actionRow("すべて凍結", "凍結リストのアプリをすべて凍結します", tile.action == TileAction.FreezeAll) {
                    onChange(tile.copy(action = TileAction.FreezeAll))
                }
                actionRow("すべて解凍", "凍結リストのアプリをすべて解凍します", tile.action == TileAction.UnfreezeAll) {
                    onChange(tile.copy(action = TileAction.UnfreezeAll))
                }
                actionRow(
                    "アプリを開く",
                    if (tile.action is TileAction.App) target else "凍結中なら解凍してから開きます",
                    tile.action is TileAction.App,
                ) { picker = TilePicker.App }
                actionRow(
                    "ショートカットを実行",
                    if (tile.action is TileAction.Shortcut) target else "Glacier のショートカットを実行します",
                    tile.action is TileAction.Shortcut,
                ) { picker = TilePicker.Shortcut }
            }
            Box(Modifier.padding(horizontal = 16.dp)) { GroupTitle("表示") }
            GroupCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.clip(CircleShape).clickable { picker = TilePicker.Icon }) { TileIcon(look?.second, 56.dp) }
                        TextButton(onClick = { picker = TilePicker.Icon }) { Text("変更") }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = tile.label,
                            onValueChange = { onChange(tile.copy(label = it)) },
                            label = { Text("テキスト") },
                            placeholder = { if (tile.label.isEmpty()) Text(look?.first.orEmpty(), maxLines = 1) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = tile.subtitle,
                            onValueChange = { onChange(tile.copy(subtitle = it)) },
                            label = { Text("2行目（任意）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Text(
                    "クイック設定のアイコンは単色で表示されます。色の付いた画像は、目立つ部分だけを残して単色にします。" +
                        "2行目は Android 10 以降で、対応するパネルに表示されます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    when (picker) {
        TilePicker.Icon -> IconPickerDialog(
            vm = vm,
            autoLabel = "機能に合わせたアイコンにします",
            fallbackPackage = (tile.action as? TileAction.App)?.packageName,
            onDismiss = { picker = null },
            onPick = { onChange(tile.copy(icon = it)); picker = null },
            symbols = true,
        )
        TilePicker.App -> AppPickerDialog(
            vm = vm,
            title = "開くアプリ",
            multiSelect = false,
            initial = emptyList(),
            onDismiss = { picker = null },
            onConfirm = { onChange(tile.copy(action = TileAction.App(it.first()))); picker = null },
        )
        TilePicker.Shortcut -> AlertDialog(
            onDismissRequest = { picker = null },
            title = { Text("実行するショートカット") },
            text = {
                if (shortcuts.isEmpty()) {
                    Text("ショートカットがありません。先にメイン画面の右上のメニューから作ってください。")
                } else {
                    LazyColumn {
                        items(shortcuts, key = { it.id }) { s ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    onChange(tile.copy(action = TileAction.Shortcut(s.id)))
                                    picker = null
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            ) { Text(vm.shortcutName(s, labels), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = null }) { Text("閉じる") } },
        )
        null -> Unit
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("タイルを削除") },
            text = { Text("クイック設定パネルからもなくなります。") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onClose(); vm.deleteTile(tile.slot) }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("キャンセル") } },
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("変更を破棄しますか？") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; discard() }) { Text("破棄") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("編集を続ける") } },
        )
    }
}

private fun SegmentedGroupScope.actionRow(title: String, summary: String, selected: Boolean, onClick: () -> Unit) =
    row { shapes ->
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            colors = groupItemColors(),
            leadingContent = { RadioButton(selected = selected, onClick = null) },
            supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        ) { Text(title) }
    }

@Composable
private fun actionText(vm: MainViewModel, action: TileAction): String = when (action) {
    TileAction.FreezeAll -> "リストのアプリをすべて凍結"
    TileAction.UnfreezeAll -> "リストのアプリをすべて解凍"
    is TileAction.App -> "アプリを開く: ${targetText(vm, action)}"
    is TileAction.Shortcut -> targetText(vm, action)?.let { "ショートカットを実行: $it" } ?: SHORTCUT_GONE
}

/** The name of the app or shortcut [action] is about; null if there is none (any more). */
@Composable
private fun targetText(vm: MainViewModel, action: TileAction): String? {
    val shortcuts by vm.shortcuts.collectAsStateWithLifecycle()
    val labels by vm.labels.collectAsStateWithLifecycle()
    return when (action) {
        is TileAction.App -> key(action) {
            produceState("") { value = vm.appLabel(action.packageName) }.value
        }
        is TileAction.Shortcut -> shortcuts.firstOrNull { it.id == action.id }?.let { vm.shortcutName(it, labels) }
        else -> null
    }
}

private const val SHORTCUT_GONE = "ショートカットが削除されています"

/** The name and icon [tile] has in the panel; null until first loaded. */
@Composable
private fun rememberTileLook(vm: MainViewModel, tile: QuickTile): Pair<String, ImageBitmap>? {
    var look by remember(tile.slot) { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    LaunchedEffect(tile) { look = vm.tileLook(tile).let { (label, icon) -> label to icon.asImageBitmap() } }
    return look
}

@Composable
private fun TileCircle(size: Dp, content: @Composable () -> Unit) {
    Box(
        Modifier.size(size).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A tile's icon as the panel shows it: in one color. */
@Composable
private fun TileIcon(icon: ImageBitmap?, size: Dp) = TileCircle(size) {
    if (icon != null) {
        Image(
            icon,
            contentDescription = null,
            modifier = Modifier.size(size * 0.55f),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSecondaryContainer),
        )
    }
}
