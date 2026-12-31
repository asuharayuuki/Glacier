@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.glacier.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Height
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.data.Backup
import app.glacier.data.BackupCommand
import app.glacier.data.BadgePosition
import app.glacier.data.FreezeMode
import app.glacier.data.Settings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsDialog { Mode, IconPack, UnfreezeAll, BadgePosition }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, snackbar: SnackbarHostState, onTiles: () -> Unit, onBack: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val root by vm.root.collectAsStateWithLifecycle()
    val packs by vm.iconPacks.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    var pendingRestore by remember { mutableStateOf<Backup?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportBackup(uri) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                vm.readBackup(uri).fold(
                    onSuccess = { pendingRestore = it },
                    onFailure = { snackbar.showSnackbar("バックアップを読み込めませんでした（${it.message}）") },
                )
            }
        }
    }

    val reportNoPicker = { scope.launch { snackbar.showSnackbar(NO_FILE_PICKER) } }

    val backupName = {
        val date = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        "glacier-backup-$date.json"
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = screenBackground,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("設定") },
                navigationIcon = { NavButton(onBack) },
                colors = opaqueBarColors(),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding())) {
            item {
                Box(Modifier.fillMaxWidth().height(4.dp)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
            }
            item {
                SegmentedGroup("状態", first = true) {
                    row { shapes ->
                        SegmentedListItem(
                            shapes = shapes,
                            colors = groupItemColors(),
                            leadingContent = {
                                Icon(if (root == false) Icons.Outlined.GppBad else Icons.Outlined.VerifiedUser, null)
                            },
                            supportingContent = {
                                Text(
                                    when (root) {
                                        true -> "利用できます"
                                        false -> "利用できません（Magisk / KernelSU などで許可してください）"
                                        null -> "確認中…"
                                    },
                                )
                            },
                            trailingContent = { TextButton(onClick = { vm.checkRoot() }) { Text("再確認") } },
                        ) { Text("Root 権限") }
                    }
                }
            }
            item {
                SegmentedGroup("凍結") {
                    row { shapes ->
                        ClickItem(shapes, Icons.Filled.AcUnit, "凍結方式", modeLabel(settings.freezeMode)) {
                            dialog = SettingsDialog.Mode
                        }
                    }
                    row { shapes ->
                        ClickItem(
                            shapes,
                            Icons.Outlined.LockOpen,
                            "すべて解凍",
                            "凍結リストのアプリと、このアプリで凍結したアプリをすべて解凍します",
                            enabled = !busy,
                        ) { dialog = SettingsDialog.UnfreezeAll }
                    }
                }
            }
            item {
                SegmentedGroup("外観") {
                    row { shapes ->
                        ClickItem(
                            shapes,
                            Icons.Outlined.Style,
                            "アイコンパック",
                            settings.iconPack?.let { p -> packs.firstOrNull { it.packageName == p }?.label ?: p }
                                ?: "システムのアイコン",
                        ) {
                            vm.loadIconPacks()
                            dialog = SettingsDialog.IconPack
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        row { shapes ->
                            SwitchItem(
                                shapes = shapes,
                                icon = Icons.Outlined.ColorLens,
                                title = "ダイナミックカラー",
                                summary = "壁紙の色をテーマに使用します",
                                checked = settings.dynamicColor,
                                onChange = vm::setDynamicColor,
                            )
                        }
                    }
                    row { shapes ->
                        SliderItem(
                            shapes = shapes,
                            icon = Icons.Outlined.PhotoSizeSelectLarge,
                            title = "アイコンのサイズ",
                            value = settings.iconSize,
                            range = Settings.ICON_SIZE_RANGE,
                            step = Settings.ICON_SIZE_STEP,
                            label = { if (it == Settings.DEFAULT_ICON_SIZE) "$it dp（標準）" else "$it dp" },
                            onChange = vm::setIconSize,
                        )
                    }
                    row { shapes ->
                        SliderItem(
                            shapes = shapes,
                            icon = Icons.Outlined.GridView,
                            title = "1列あたりの個数",
                            value = settings.gridColumns,
                            range = Settings.GRID_COLUMNS_RANGE,
                            step = 1,
                            label = { if (it == Settings.DEFAULT_GRID_COLUMNS) "横に $it 個（標準）" else "横に $it 個" },
                            onChange = vm::setGridColumns,
                        )
                    }
                    row { shapes ->
                        ClickItem(shapes, Icons.Filled.AcUnit, "凍結マークの位置", badgeLabel(settings.badgePosition)) {
                            dialog = SettingsDialog.BadgePosition
                        }
                    }
                    row { shapes ->
                        SwitchItem(
                            shapes = shapes,
                            icon = Icons.AutoMirrored.Outlined.WrapText,
                            title = "アプリ名を2行で表示",
                            summary = "長いアプリ名を省略せず、2行まで表示します",
                            checked = settings.twoLineLabels,
                            onChange = vm::setTwoLineLabels,
                        )
                    }
                    row { shapes ->
                        SliderItem(
                            shapes = shapes,
                            icon = Icons.Outlined.Height,
                            title = "アプリ同士の縦の間隔",
                            value = settings.rowSpacing,
                            range = Settings.ROW_SPACING_RANGE,
                            step = Settings.ROW_SPACING_STEP,
                            label = { if (it == Settings.DEFAULT_ROW_SPACING) "$it dp（標準）" else "$it dp" },
                            onChange = vm::setRowSpacing,
                        )
                    }
                    row { shapes ->
                        SliderItem(
                            shapes = shapes,
                            icon = Icons.Outlined.HorizontalRule,
                            title = "区切り線の上の余白",
                            value = settings.sectionSpacing,
                            range = Settings.SECTION_SPACING_RANGE,
                            step = Settings.SECTION_SPACING_STEP,
                            label = { if (it == Settings.DEFAULT_SECTION_SPACING) "$it dp（標準）" else "$it dp" },
                            onChange = vm::setSectionSpacing,
                        )
                    }
                }
            }
            item {
                SegmentedGroup("動作") {
                    row { shapes ->
                        ClickItem(
                            shapes,
                            Icons.Outlined.DashboardCustomize,
                            "クイック設定タイル",
                            "機能・テキスト・アイコンを選んでタイルを作ります",
                            onClick = onTiles,
                        )
                    }
                    row { shapes ->
                        SwitchItem(
                            shapes = shapes,
                            icon = Icons.Outlined.PowerSettingsNew,
                            title = "バックグラウンドでプロセスを終了",
                            summary = "通知が表示されていないときは、画面を閉じるとプロセスを完全に終了します",
                            checked = settings.exitInBackground,
                            onChange = vm::setExitInBackground,
                        )
                    }
                }
            }
            item {
                SegmentedGroup("バックアップ") {
                    row { shapes ->
                        ClickItem(shapes, Icons.Outlined.Backup, "バックアップ", "タブ・ショートカット・タイル・設定をファイルに保存します") {
                            if (!exportLauncher.tryLaunch(backupName())) reportNoPicker()
                        }
                    }
                    row { shapes ->
                        ClickItem(
                            shapes,
                            Icons.Outlined.Restore,
                            "復元",
                            "バックアップファイルを読み込み、今のタブ・ショートカット・タイル・設定を置き換えます",
                        ) {
                            val types = arrayOf("application/json", "application/octet-stream", "text/*")
                            if (!importLauncher.tryLaunch(types)) reportNoPicker()
                        }
                    }
                }
            }
            item {
                SegmentedGroup("情報") {
                    row { shapes ->
                        SegmentedListItem(
                            shapes = shapes,
                            colors = groupItemColors(),
                            leadingContent = { Icon(Icons.Outlined.Info, null) },
                            supportingContent = { Text("バージョン $version") },
                        ) { Text("Glacier") }
                    }
                }
            }
            item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
        }
    }

    pendingRestore?.let { backup ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            icon = { Icon(Icons.Outlined.Restore, null) },
            title = { Text("バックアップから復元") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "タブ ${backup.tabs.size} 件・ショートカット ${backup.shortcuts.size} 件" +
                            backup.tiles?.let { "・タイル ${it.size} 件" }.orEmpty() + "と設定で、" +
                            "今の内容を置き換えます。アプリの凍結状態は変わりません。",
                    )
                    BackupCommands(remember(backup) { backup.commands })
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.restoreBackup(backup); pendingRestore = null }) { Text("復元") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("キャンセル") } },
        )
    }

    when (dialog) {
        SettingsDialog.Mode -> ChoiceDialog(
            title = "凍結方式",
            options = FreezeMode.entries.map { it to modeLabel(it) },
            selected = settings.freezeMode,
            onSelect = { vm.setFreezeMode(it); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingsDialog.IconPack -> ChoiceDialog(
            title = "アイコンパック",
            options = listOf<Pair<String?, String>>(null to "システムのアイコン") +
                packs.map { it.packageName to it.label },
            selected = settings.iconPack,
            onSelect = { vm.setIconPack(it); dialog = null },
            onDismiss = { dialog = null },
            footer = if (packs.isEmpty()) "対応するアイコンパック（ADW / Nova 形式）がインストールされていません" else null,
        )
        SettingsDialog.BadgePosition -> ChoiceDialog(
            title = "凍結マークの位置",
            options = BadgePosition.entries.map { it to badgeLabel(it) },
            selected = settings.badgePosition,
            onSelect = { vm.setBadgePosition(it); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingsDialog.UnfreezeAll -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Outlined.LockOpen, null) },
            title = { Text("すべて解凍") },
            text = { Text("凍結リストのアプリと、このアプリで凍結したアプリをすべて解凍しますか？") },
            confirmButton = {
                TextButton(onClick = { vm.unfreezeAll(); dialog = null }) { Text("解凍") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("キャンセル") } },
        )
        null -> Unit
    }
}

/**
 * The shell commands a backup contains. Names and disable conditions run right after restoring,
 * possibly as root, so they are shown in full before the user agrees to it.
 */
@Composable
private fun BackupCommands(commands: List<BackupCommand>) {
    if (commands.isEmpty()) return
    val automatic = commands.count { it.kind != BackupCommand.Kind.RUN }
    Text(
        "シェルコマンドが ${commands.size} 件含まれています（うち Root で実行: ${commands.count { it.root }} 件）。" +
            (if (automatic > 0) "そのうち $automatic 件は、復元した直後と、アプリを開くたびに自動で実行されます。" else "") +
            "内容を確認し、信頼できるバックアップだけを復元してください。",
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 12.dp),
    )
    commands.forEach { c ->
        val kind = when (c.kind) {
            BackupCommand.Kind.LABEL -> "名前（自動で実行）"
            BackupCommand.Kind.DISABLED -> "無効にする条件（自動で実行）"
            BackupCommand.Kind.RUN -> "タップしたときに実行"
        }
        Text(
            "${c.shortcutName.ifBlank { "名前なし" }} ・ $kind" + if (c.root) " ・ Root" else "",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(c.command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}

private fun modeLabel(mode: FreezeMode) = when (mode) {
    FreezeMode.DISABLE -> "無効化（pm disable-user）: ランチャーから消え、完全に停止します"
    FreezeMode.SUSPEND -> "一時停止（pm suspend）: アイコンは残り、起動できなくなります"
}

private fun badgeLabel(pos: BadgePosition) = when (pos) {
    BadgePosition.ICON -> "アイコンの右下"
    BadgePosition.LABEL -> "アプリ名の左側"
}

@Composable
private fun ClickItem(
    shapes: ListItemShapes,
    icon: ImageVector,
    title: String,
    summary: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        enabled = enabled,
        colors = groupItemColors(),
        leadingContent = { Icon(icon, null) },
        supportingContent = { Text(summary) },
    ) { Text(title) }
}

@Composable
private fun SwitchItem(
    shapes: ListItemShapes,
    icon: ImageVector,
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onChange,
        shapes = shapes,
        colors = groupItemColors(),
        leadingContent = { Icon(icon, null) },
        supportingContent = { Text(summary) },
        trailingContent = { IconSwitch(checked, onCheckedChange = null) },
    ) { Text(title) }
}

/** A setting chosen with a stepped slider; saved when the finger is lifted. */
@Composable
private fun SliderItem(
    shapes: ListItemShapes,
    icon: ImageVector,
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    label: (Int) -> String,
    onChange: (Int) -> Unit,
) {
    val state = remember(value, range, step) {
        SliderState(value.toFloat(), (range.last - range.first) / step - 1, range.first.toFloat()..range.last.toFloat())
    }
    val shown = state.value.roundToInt()
    SegmentedListItem(
        shapes = shapes,
        colors = groupItemColors(),
        leadingContent = { Icon(icon, null) },
        supportingContent = {
            Column {
                Text(label(shown))
                Slider(
                    state = state,
                    onValueChange = { state.value = it },
                    // Saved when the finger is lifted, not on every step. Read from the state: a tap
                    // changes the value and finishes before [shown] is recomposed.
                    onValueChangeFinished = {
                        val picked = state.value.roundToInt()
                        if (picked != value) onChange(picked)
                    },
                )
            }
        },
    ) { Text(title) }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    footer: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                items(options) { (value, label) ->
                    ListItem(
                        modifier = Modifier.selectable(
                            selected = value == selected,
                            role = Role.RadioButton,
                            onClick = { onSelect(value) },
                        ),
                        leadingContent = { RadioButton(selected = value == selected, onClick = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    ) { Text(label) }
                }
                if (footer != null) {
                    item {
                        Text(
                            footer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
    )
}
