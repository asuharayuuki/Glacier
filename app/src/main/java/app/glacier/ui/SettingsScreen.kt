package app.glacier.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ColorLens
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.data.Backup
import app.glacier.data.BadgePosition
import app.glacier.data.FreezeMode
import app.glacier.data.Settings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsDialog { Mode, IconPack, UnfreezeAll, BadgePosition }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, snackbar: SnackbarHostState, onBack: () -> Unit) {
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

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("設定") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                SectionHeader("状態")
                ListItem(
                    leadingContent = {
                        Icon(if (root == false) Icons.Outlined.GppBad else Icons.Outlined.VerifiedUser, null)
                    },
                    headlineContent = { Text("Root 権限") },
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
                )

                SectionHeader("凍結")
                ListItem(
                    modifier = Modifier.clickable { dialog = SettingsDialog.Mode },
                    leadingContent = { Icon(Icons.Filled.AcUnit, null) },
                    headlineContent = { Text("凍結方式") },
                    supportingContent = { Text(modeLabel(settings.freezeMode)) },
                )
                ListItem(
                    modifier = Modifier.clickable(enabled = !busy) { dialog = SettingsDialog.UnfreezeAll },
                    leadingContent = { Icon(Icons.Outlined.LockOpen, null) },
                    headlineContent = { Text("すべて解凍") },
                    supportingContent = { Text("凍結リストのアプリと、このアプリで凍結したアプリをすべて解凍します") },
                )

                SectionHeader("外観")
                ListItem(
                    modifier = Modifier.clickable {
                        vm.loadIconPacks()
                        dialog = SettingsDialog.IconPack
                    },
                    leadingContent = { Icon(Icons.Outlined.Style, null) },
                    headlineContent = { Text("アイコンパック") },
                    supportingContent = {
                        Text(
                            settings.iconPack?.let { p -> packs.firstOrNull { it.packageName == p }?.label ?: p }
                                ?: "システムのアイコン",
                        )
                    },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SwitchItem(
                        icon = Icons.Outlined.ColorLens,
                        title = "ダイナミックカラー",
                        summary = "壁紙の色をテーマに使用します",
                        checked = settings.dynamicColor,
                        onChange = vm::setDynamicColor,
                    )
                }
                SliderItem(
                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                    title = "アイコンのサイズ",
                    value = settings.iconSize,
                    range = Settings.ICON_SIZE_RANGE,
                    step = Settings.ICON_SIZE_STEP,
                    label = { if (it == Settings.DEFAULT_ICON_SIZE) "$it dp（標準）" else "$it dp" },
                    onChange = vm::setIconSize,
                )
                SliderItem(
                    icon = Icons.Outlined.GridView,
                    title = "1列あたりの個数",
                    value = settings.gridColumns,
                    range = Settings.GRID_COLUMNS_RANGE,
                    step = 1,
                    label = { if (it == Settings.DEFAULT_GRID_COLUMNS) "横に $it 個（標準）" else "横に $it 個" },
                    onChange = vm::setGridColumns,
                )
                ListItem(
                    modifier = Modifier.clickable { dialog = SettingsDialog.BadgePosition },
                    leadingContent = { Icon(Icons.Filled.AcUnit, null) },
                    headlineContent = { Text("凍結マークの位置") },
                    supportingContent = { Text(badgeLabel(settings.badgePosition)) },
                )
                SwitchItem(
                    icon = Icons.AutoMirrored.Outlined.WrapText,
                    title = "アプリ名を2行で表示",
                    summary = "長いアプリ名を省略せず、2行まで表示します",
                    checked = settings.twoLineLabels,
                    onChange = vm::setTwoLineLabels,
                )
                SliderItem(
                    icon = Icons.Outlined.Height,
                    title = "アプリ同士の縦の間隔",
                    value = settings.rowSpacing,
                    range = Settings.ROW_SPACING_RANGE,
                    step = Settings.ROW_SPACING_STEP,
                    label = { if (it == Settings.DEFAULT_ROW_SPACING) "$it dp（標準）" else "$it dp" },
                    onChange = vm::setRowSpacing,
                )
                SliderItem(
                    icon = Icons.Outlined.HorizontalRule,
                    title = "区切り線の上の余白",
                    value = settings.sectionSpacing,
                    range = Settings.SECTION_SPACING_RANGE,
                    step = Settings.SECTION_SPACING_STEP,
                    label = { if (it == Settings.DEFAULT_SECTION_SPACING) "$it dp（標準）" else "$it dp" },
                    onChange = vm::setSectionSpacing,
                )

                SectionHeader("動作")
                SwitchItem(
                    icon = Icons.Outlined.PowerSettingsNew,
                    title = "バックグラウンドでプロセスを終了",
                    summary = "通知が表示されていないときは、画面を閉じるとプロセスを完全に終了します",
                    checked = settings.exitInBackground,
                    onChange = vm::setExitInBackground,
                )

                SectionHeader("バックアップ")
                ListItem(
                    modifier = Modifier.clickable {
                        val date = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                        exportLauncher.launch("glacier-backup-$date.json")
                    },
                    leadingContent = { Icon(Icons.Outlined.Backup, null) },
                    headlineContent = { Text("バックアップ") },
                    supportingContent = { Text("タブ・ショートカット・設定をファイルに保存します") },
                )
                ListItem(
                    modifier = Modifier.clickable {
                        importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/*"))
                    },
                    leadingContent = { Icon(Icons.Outlined.Restore, null) },
                    headlineContent = { Text("復元") },
                    supportingContent = { Text("バックアップファイルを読み込み、今のタブ・ショートカット・設定を置き換えます") },
                )

                SectionHeader("情報")
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Info, null) },
                    headlineContent = { Text("Glacier") },
                    supportingContent = { Text("バージョン $version") },
                )
            }
        }
    }

    pendingRestore?.let { backup ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            icon = { Icon(Icons.Outlined.Restore, null) },
            title = { Text("バックアップから復元") },
            text = {
                Text(
                    "タブ ${backup.tabs.size} 件・ショートカット ${backup.shortcuts.size} 件と設定で、" +
                        "今の内容を置き換えます。アプリの凍結状態は変わりません。",
                )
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

private fun modeLabel(mode: FreezeMode) = when (mode) {
    FreezeMode.DISABLE -> "無効化（pm disable-user）: ランチャーから消え、完全に停止します"
    FreezeMode.SUSPEND -> "一時停止（pm suspend）: アイコンは残り、起動できなくなります"
}

private fun badgeLabel(pos: BadgePosition) = when (pos) {
    BadgePosition.ICON -> "アイコンの右下"
    BadgePosition.LABEL -> "アプリ名の左側"
}

@Composable
private fun SectionHeader(text: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun SwitchItem(
    icon: ImageVector,
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

/** A setting chosen with a stepped slider; saved when the finger is lifted. */
@Composable
private fun SliderItem(
    icon: ImageVector,
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    label: (Int) -> String,
    onChange: (Int) -> Unit,
) {
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val shown = current.roundToInt()
    ListItem(
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                Text(label(shown))
                Slider(
                    value = current,
                    onValueChange = { current = it },
                    onValueChangeFinished = { if (shown != value) onChange(shown) },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    steps = (range.last - range.first) / step - 1,
                )
            }
        },
    )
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
                        headlineContent = { Text(label) },
                    )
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
