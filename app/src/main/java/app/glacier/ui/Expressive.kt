package app.glacier.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// M3 Expressive building blocks shared by the screens: grouped (segmented) list items on a tinted
// background, opaque app bars and tonal navigation buttons, as in Android 16's settings.

private val isDark: Boolean
    @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Screen background behind grouped items (and the top app bar, which must be opaque). */
val screenBackground: Color
    @Composable get() = if (isDark) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer

/** Container of grouped items, cards and the search field: a step lighter than [screenBackground]. */
val groupContainer: Color
    @Composable get() = if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest

/** The home screen's bar once the grid scrolls under it: a step darker, still opaque. */
val scrolledBarColor: Color
    @Composable get() = if (isDark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh

/**
 * App bar colors, opaque in both states: lerping from Color.Transparent (transparent black)
 * darkens the bar while content scrolls under it.
 */
@Composable
fun opaqueBarColors(): TopAppBarColors =
    TopAppBarDefaults.topAppBarColors(containerColor = screenBackground, scrolledContainerColor = screenBackground)

/** Item colors: one container color whatever the row's state, so checked rows are not tinted. */
@Composable
fun groupItemColors(container: Color = groupContainer): ListItemColors {
    val cs = MaterialTheme.colorScheme
    return ListItemDefaults.segmentedColors(
        containerColor = container,
        selectedContainerColor = container,
        selectedContentColor = cs.onSurface,
        selectedLeadingContentColor = cs.onSurfaceVariant,
        selectedTrailingContentColor = cs.onSurfaceVariant,
        selectedSupportingContentColor = cs.onSurfaceVariant,
    )
}

/** Title (and optional explanation) above a group. */
@Composable
fun GroupTitle(title: String, summary: String? = null, first: Boolean = false) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = if (first) 8.dp else 24.dp, bottom = 10.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (summary != null) {
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * A titled group of segmented list items: the first and last items get the large outer corners,
 * the ones in between small corners, with a 2dp gap (M3 Expressive lists).
 */
@Composable
fun SegmentedGroup(
    title: String?,
    modifier: Modifier = Modifier,
    summary: String? = null,
    first: Boolean = false,
    content: SegmentedGroupScope.() -> Unit,
) {
    val items = SegmentedGroupScope().apply(content).items
    Column(modifier.padding(horizontal = 16.dp)) {
        if (title != null) GroupTitle(title, summary, first)
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            items.forEachIndexed { i, item -> item(ListItemDefaults.segmentedShapes(i, items.size)) }
        }
    }
}

class SegmentedGroupScope {
    internal val items = ArrayList<@Composable (ListItemShapes) -> Unit>()

    /** Adds a row; [content] receives the shapes for its position in the group. */
    fun row(content: @Composable (ListItemShapes) -> Unit) {
        items += content
    }
}

/**
 * [items] as one segmented group inside a lazy list. [offset] and [total] place them within a
 * longer group (rows added before or after them).
 */
fun <T> LazyListScope.segmentedItems(
    items: List<T>,
    key: ((T) -> Any)? = null,
    contentType: (T) -> Any? = { null },
    offset: Int = 0,
    total: Int = items.size,
    itemContent: @Composable LazyItemScope.(item: T, shapes: ListItemShapes) -> Unit,
) {
    itemsIndexed(
        items,
        key = key?.let { k -> { _, item -> k(item) } },
        contentType = { _, item -> contentType(item) },
    ) { i, item ->
        val index = offset + i
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(top = if (index == 0) 0.dp else ListItemDefaults.SegmentedGap),
        ) {
            itemContent(item, ListItemDefaults.segmentedShapes(index, total))
        }
    }
}

/** A block of free-form content (fields, buttons) styled like a group of one item. */
@Composable
fun GroupCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = groupContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.padding(horizontal = 16.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** A switch with a check or cross in its thumb. Null [onCheckedChange]: the row handles the toggle. */
@Composable
fun IconSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = {
            Icon(
                if (checked) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

/** Navigation button on a tonal circle, as in Android 16's settings. */
@Composable
fun NavButton(onClick: () -> Unit, icon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack, description: String = "戻る") {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.padding(start = 4.dp)) {
        Icon(icon, contentDescription = description)
    }
}

/** A filled, pill-shaped search field. */
@Composable
fun SearchField(query: String, onChange: (String) -> Unit, placeholder: String) {
    TextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, contentDescription = "クリア") }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = groupContainer,
            unfocusedContainerColor = groupContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** One choice of a few, as connected toggle buttons; the selected one shows a check. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedToggle(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        labels.forEachIndexed { i, label ->
            ToggleButton(
                checked = i == selected,
                onCheckedChange = { if (it) onSelect(i) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
            ) {
                if (i == selected) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(ToggleButtonDefaults.IconSize))
                    Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                }
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
