@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.glacier.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.glacier.data.ExtraType
import app.glacier.data.GlacierShortcut
import app.glacier.data.IntentExtra
import app.glacier.data.LabelCommand
import app.glacier.data.ShortcutAction
import kotlinx.coroutines.launch

private enum class EditPicker { Unfreeze, Icon, ActivityApp, Activity, UrlApp }

private enum class ActionKind(val label: String) {
    None("なし（解凍のみ）"),
    Activity("アクティビティ"),
    Url("URL スキーム"),
    Shell("シェルコマンド"),
}

private val ShortcutAction.kind: ActionKind
    get() = when (this) {
        ShortcutAction.None -> ActionKind.None
        is ShortcutAction.Activity -> ActionKind.Activity
        is ShortcutAction.Url -> ActionKind.Url
        is ShortcutAction.Shell -> ActionKind.Shell
    }

/** Creates or edits the shortcut in [MainViewModel.draft]. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShortcutEditScreen(vm: MainViewModel, onBack: () -> Unit) {
    // Names of the apps to unfreeze and to open come from the full list.
    UsesCatalog(vm)
    val draft by vm.draft.collectAsStateWithLifecycle()
    val d = draft
    if (d == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val apps by vm.apps.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val isNew = remember(d.id) { vm.draftIsNew }
    // From the view model, so it is still the opened state after Glacier's process came back.
    val original = remember(d.id) { vm.draftOriginal ?: d }
    var picker by rememberSaveable { mutableStateOf<EditPicker?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // What was typed for each action kind, so switching kinds back and forth loses nothing.
    val stash = remember(d.id) { mutableStateMapOf(d.action.kind to d.action) }
    val update = { t: (GlacierShortcut) -> GlacierShortcut -> vm.updateDraft(t) }
    val setAction = { a: ShortcutAction -> stash[a.kind] = a; update { it.copy(action = a) } }

    val discard = { vm.discardDraft(); onBack() }
    val back = { if (d != original) confirmDiscard = true else discard() }
    val save = {
        val error = vm.saveDraft()
        if (error != null) scope.launch { snackbar.showSnackbar(error) } else onBack()
    }
    BackHandler(onBack = back)

    /** Unfreezing is needed to open a frozen app: add it to step 1 when it is picked as the target. */
    val addIfFrozen = { pkg: String ->
        if (apps[pkg]?.frozen == true && pkg !in d.unfreeze) update { it.copy(unfreeze = it.unfreeze + pkg) }
    }

    Scaffold(
        containerColor = screenBackground,
        topBar = {
            TopAppBar(
                navigationIcon = { NavButton(back) },
                title = { Text(if (isNew) "新しいショートカット" else "ショートカットを編集") },
                actions = {
                    if (!isNew) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, contentDescription = "削除") }
                    }
                    Button(
                        onClick = { save() },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(start = 4.dp, end = 8.dp),
                    ) { Text("保存") }
                },
                colors = opaqueBarColors(),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            GroupCard(Modifier.padding(top = 8.dp)) {
                IconAndName(
                    icon = d.icon,
                    fallbackPackage = d.iconPackage,
                    iconPack = settings.iconPack,
                    name = d.name,
                    onNameChange = { n -> update { it.copy(name = n) } },
                    onPickIcon = { picker = EditPicker.Icon },
                    namePlaceholder = d.iconPackage?.let { apps[it]?.label },
                )
            }
            Spacer(Modifier.height(12.dp))
            LabelCommandEditor(vm, d.id, d.labelCommand) { lc -> update { it.copy(labelCommand = lc) } }
            Spacer(Modifier.height(12.dp))
            DisableCommandEditor(vm, d.id, d.disabledWhen) { c -> update { it.copy(disabledWhen = c) } }

            SegmentedGroup(
                "1. 解凍するアプリ",
                summary = "実行する前に解凍します。ここのアプリは「すべて凍結」の対象にもなります。",
            ) {
            d.unfreeze.forEach { pkg -> row { shapes ->
                val entry = apps[pkg]
                SegmentedListItem(
                    shapes = shapes,
                    colors = groupItemColors(),
                    leadingContent = { AppIcon(pkg, settings.iconPack, entry?.frozen == true, size = 40.dp) },
                    supportingContent = {
                        val risk = entry?.risk
                        if (risk != null) {
                            // These apps are also frozen by "すべて凍結".
                            Text("凍結注意: $risk", color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text(pkg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    trailingContent = {
                        IconButton(onClick = { update { it.copy(unfreeze = it.unfreeze - pkg) } }) {
                            Icon(Icons.Outlined.Close, contentDescription = "外す")
                        }
                    },
                ) { Text(entry?.label ?: pkg, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } }
            row { shapes ->
                SegmentedListItem(
                    onClick = { picker = EditPicker.Unfreeze },
                    shapes = shapes,
                    colors = groupItemColors(),
                    leadingContent = { Icon(Icons.Outlined.Apps, null, tint = MaterialTheme.colorScheme.primary) },
                ) {
                    Text(
                        if (d.unfreeze.isEmpty()) "アプリを選択" else "アプリを変更（${d.unfreeze.size}）",
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            }

            Box(Modifier.padding(horizontal = 16.dp)) { GroupTitle("2. 実行する内容") }
            GroupCard {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionKind.entries.forEach { kind ->
                    FilterChip(
                        selected = d.action.kind == kind,
                        onClick = {
                            if (d.action.kind != kind) {
                                setAction(
                                    stash[kind] ?: when (kind) {
                                        ActionKind.None -> ShortcutAction.None
                                        ActionKind.Activity -> ShortcutAction.Activity()
                                        ActionKind.Url -> ShortcutAction.Url()
                                        ActionKind.Shell -> ShortcutAction.Shell()
                                    },
                                )
                            }
                        },
                        label = { Text(kind.label) },
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (val a = d.action) {
                    ShortcutAction.None -> Hint("アプリを解凍するだけで、ほかには何もしません。")
                    is ShortcutAction.Activity -> {
                        OutlinedTextField(
                            value = a.packageName,
                            onValueChange = { setAction(a.copy(packageName = it.trim())) },
                            label = { Text("パッケージ名") },
                            supportingText = apps[a.packageName]?.label?.let { { Text(it) } },
                            trailingIcon = {
                                IconButton(onClick = { picker = EditPicker.ActivityApp }) {
                                    Icon(Icons.Outlined.Apps, contentDescription = "アプリを選択")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = a.className,
                            onValueChange = { setAction(a.copy(className = it.trim())) },
                            label = { Text("アクティビティ（クラス名）") },
                            trailingIcon = {
                                IconButton(
                                    onClick = { picker = EditPicker.Activity },
                                    enabled = a.packageName.isNotBlank(),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.List, contentDescription = "一覧から選択")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = a.action,
                            onValueChange = { setAction(a.copy(action = it.trim())) },
                            label = { Text("アクション（任意）") },
                            placeholder = { Text("android.intent.action.VIEW") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = a.data,
                            onValueChange = { setAction(a.copy(data = it)) },
                            label = { Text("データ URI（任意）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ExtrasEditor(a.extras) { setAction(a.copy(extras = it)) }
                        RootSwitch(
                            checked = a.root,
                            summary = "公開されていないアクティビティを開くには必要です（am start を Root で実行）",
                        ) { setAction(a.copy(root = it)) }
                    }
                    is ShortcutAction.Url -> {
                        OutlinedTextField(
                            value = a.url,
                            onValueChange = { setAction(a.copy(url = it)) },
                            label = { Text("URL") },
                            placeholder = { Text("https://… / myapp://…") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = a.packageName,
                            onValueChange = { setAction(a.copy(packageName = it.trim())) },
                            label = { Text("開くアプリ（任意）") },
                            supportingText = {
                                Text(apps[a.packageName]?.label ?: "空欄なら、URL に対応するアプリで開きます")
                            },
                            trailingIcon = {
                                IconButton(onClick = { picker = EditPicker.UrlApp }) {
                                    Icon(Icons.Outlined.Apps, contentDescription = "アプリを選択")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ExtrasEditor(a.extras) { setAction(a.copy(extras = it)) }
                        RootSwitch(checked = a.root, summary = "am start を Root で実行します") {
                            setAction(a.copy(root = it))
                        }
                    }
                    is ShortcutAction.Shell -> {
                        OutlinedTextField(
                            value = a.command,
                            onValueChange = { setAction(a.copy(command = it)) },
                            label = { Text("コマンド") },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        RootSwitch(checked = a.root, summary = "オフにすると、Glacier の権限で実行します") {
                            setAction(a.copy(root = it))
                        }
                    }
                }
            }
            }
        }
    }

    when (picker) {
        EditPicker.Unfreeze -> AppPickerDialog(
            vm = vm,
            title = "解凍するアプリ",
            multiSelect = true,
            initial = d.unfreeze,
            onDismiss = { picker = null },
            onConfirm = { list -> update { it.copy(unfreeze = list) }; picker = null },
        )
        EditPicker.Icon -> IconPickerDialog(
            vm = vm,
            autoLabel = "開くアプリ（なければ最初に解凍するアプリ）のアイコン",
            fallbackPackage = d.iconPackage,
            onDismiss = { picker = null },
            onPick = { icon -> update { it.copy(icon = icon) }; picker = null },
        )
        EditPicker.ActivityApp -> AppPickerDialog(
            vm = vm,
            title = "アプリを選択",
            multiSelect = false,
            initial = emptyList(),
            onDismiss = { picker = null },
            onConfirm = { list ->
                val pkg = list.first()
                val a = d.action as? ShortcutAction.Activity ?: ShortcutAction.Activity()
                setAction(a.copy(packageName = pkg, className = if (pkg == a.packageName) a.className else ""))
                addIfFrozen(pkg)
                picker = EditPicker.Activity
            },
        )
        EditPicker.Activity -> {
            val a = d.action as? ShortcutAction.Activity
            if (a == null || a.packageName.isBlank()) {
                LaunchedEffect(Unit) { picker = null }
            } else {
                ActivityPickerDialog(
                    vm = vm,
                    packageName = a.packageName,
                    onDismiss = { picker = null },
                    onPick = { item ->
                        // A non-exported activity can only be opened as root.
                        setAction(a.copy(className = item.className, root = a.root || !item.exported))
                        picker = null
                    },
                )
            }
        }
        EditPicker.UrlApp -> AppPickerDialog(
            vm = vm,
            title = "開くアプリ",
            multiSelect = false,
            initial = emptyList(),
            onDismiss = { picker = null },
            onConfirm = { list ->
                val a = d.action as? ShortcutAction.Url ?: ShortcutAction.Url()
                setAction(a.copy(packageName = list.first()))
                addIfFrozen(list.first())
                picker = null
            },
        )
        null -> Unit
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("ショートカットを削除") },
            text = { Text("「${original.name}」を削除しますか？ホーム画面に追加したものも使えなくなります。") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteShortcut(d.id); onBack() }) { Text("削除") }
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

/** Optional shell command whose output becomes the shortcut's name. */
@Composable
private fun LabelCommandEditor(
    vm: MainViewModel,
    shortcutId: String,
    value: LabelCommand?,
    onChange: (LabelCommand?) -> Unit,
) = CommandOption(
    shortcutId = shortcutId,
    value = value,
    onChange = onChange,
    title = "名前にコマンドの出力を使う",
    summary = "シェルコマンドの出力を名前として表示します。出力がないときは上の名前を使います",
    fieldLabel = "名前に使うコマンド",
    placeholder = "例: settings get global airplane_mode_on",
    resultPrefix = "出力: ",
    hint = "アプリを開いたとき、このショートカットを実行し終わったとき、下に引っ張って更新したときに、バックグラウンドで実行して名前を更新します。",
    test = vm::testLabelCommand,
)

/** Optional disable condition, as in Honoka: exit code 0 greys the shortcut out in the app. */
@Composable
private fun DisableCommandEditor(
    vm: MainViewModel,
    shortcutId: String,
    value: LabelCommand?,
    onChange: (LabelCommand?) -> Unit,
) = CommandOption(
    shortcutId = shortcutId,
    value = value,
    onChange = onChange,
    title = "無効にする条件",
    summary = "シェルコマンドの終了コードが 0 のとき、アプリ内でアイコンをグレー表示にしてタップできなくします",
    fieldLabel = "条件のコマンド",
    placeholder = "例: [ \"\$(settings get global airplane_mode_on)\" = 1 ]",
    resultPrefix = "結果: ",
    hint = "名前のコマンドと同じく、アプリを開いたとき、このショートカットを実行し終わったとき、下に引っ張って更新したときに、バックグラウンドで実行して状態を更新します。ホーム画面に追加したショートカットからは、条件に関係なく実行できます。",
    test = vm::testDisableCommand,
)

/** A switch that reveals a shell command, its root switch and a test run. */
@Composable
private fun CommandOption(
    shortcutId: String,
    value: LabelCommand?,
    onChange: (LabelCommand?) -> Unit,
    title: String,
    summary: String,
    fieldLabel: String,
    placeholder: String,
    resultPrefix: String,
    hint: String,
    test: suspend (LabelCommand) -> String,
) {
    // What was typed stays when the switch is turned off and on again.
    var last by remember(shortcutId) { mutableStateOf(value ?: LabelCommand()) }
    var preview by remember(shortcutId) { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GroupCard(padding = 0.dp) {
    ListItem(
        modifier = Modifier.clickable { onChange(if (value == null) last else null) },
        supportingContent = { Text(summary) },
        trailingContent = { IconSwitch(checked = value != null, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(title) }
    if (value == null) return@GroupCard
    val set = { c: LabelCommand -> last = c; onChange(c) }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value.command,
            onValueChange = { set(value.copy(command = it)) },
            label = { Text(fieldLabel) },
            placeholder = { Text(placeholder) },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        RootSwitch(checked = value.root, summary = "オフにすると、Glacier の権限で実行します") {
            set(value.copy(root = it))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = {
                    testing = true
                    scope.launch {
                        preview = test(value)
                        testing = false
                    }
                },
                enabled = value.command.isNotBlank() && !testing,
                shapes = ButtonDefaults.shapes(),
            ) { Text("テスト実行") }
            Spacer(Modifier.width(12.dp))
            if (testing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        preview?.let {
            Text(
                resultPrefix + it,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Hint(hint)
    }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RootSwitch(checked: Boolean, summary: String, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clip(MaterialTheme.shapes.large).clickable { onChange(!checked) },
        supportingContent = { Text(summary) },
        trailingContent = { IconSwitch(checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text("Root で実行") }
}

/** Intent extras, like `am start --es key value / --ei key 1 / --ez key true`. */
@Composable
private fun ExtrasEditor(extras: List<IntentExtra>, onChange: (List<IntentExtra>) -> Unit) {
    Text(
        "パラメータ（Intent extras）",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 8.dp),
    )
    extras.forEachIndexed { index, extra ->
        val set = { e: IntentExtra -> onChange(extras.toMutableList().apply { this[index] = e }) }
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = extra.key,
                        onValueChange = { set(extra.copy(key = it.trim())) },
                        label = { Text("キー") },
                        leadingIcon = { Icon(Icons.Outlined.Tag, null) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onChange(extras.toMutableList().apply { removeAt(index) }) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "削除")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypeSelector(extra.type) { type ->
                        val value = if (type == ExtraType.BOOLEAN && extra.value.toBooleanStrictOrNull() == null) "true" else extra.value
                        set(extra.copy(type = type, value = value))
                    }
                    Spacer(Modifier.width(8.dp))
                    if (extra.type == ExtraType.BOOLEAN) {
                        Text(if (extra.value == "true") "true" else "false", Modifier.weight(1f))
                        Switch(
                            checked = extra.value == "true",
                            onCheckedChange = { set(extra.copy(value = it.toString())) },
                        )
                    } else {
                        OutlinedTextField(
                            value = extra.value,
                            onValueChange = { set(extra.copy(value = it)) },
                            label = { Text("値") },
                            isError = extra.parsedValue() == null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = when (extra.type) {
                                    ExtraType.INT, ExtraType.LONG -> KeyboardType.Number
                                    ExtraType.FLOAT, ExtraType.DOUBLE -> KeyboardType.Decimal
                                    else -> KeyboardType.Text
                                },
                            ),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
    TextButton(onClick = { onChange(extras + IntentExtra("", ExtraType.STRING, "")) }) {
        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("パラメータを追加")
    }
}

@Composable
private fun TypeSelector(type: ExtraType, onSelect: (ExtraType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(type.label)
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ExtraType.entries.forEach { t ->
                DropdownMenuItem(text = { Text(t.label) }, onClick = { open = false; onSelect(t) })
            }
        }
    }
}
