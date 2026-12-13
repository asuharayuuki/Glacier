package app.glacier.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/** One block of a [SectionedReorderableGrid]: a header, then its items (keys unique across sections). */
class GridSection(
    val key: String,
    val items: List<String>,
    val onReorder: (List<String>) -> Unit,
)

/**
 * Grid index of the header of section [key] (each section is a header, then its items,
 * or one placeholder when empty), or -1.
 */
fun List<GridSection>.headerIndexOf(key: String): Int {
    var index = 0
    for (section in this) {
        if (section.key == key) return index
        index += 1 + section.items.size.coerceAtLeast(1)
    }
    return -1
}

/** Key of the section shown at grid index [index] (the last one whose header is at or above it). */
fun List<GridSection>.sectionAt(index: Int): String? {
    var start = 0
    var found: String? = null
    for (section in this) {
        if (start > index) break
        found = section.key
        start += 1 + section.items.size.coerceAtLeast(1)
    }
    return found
}

/** Drag state of a [SectionedReorderableGrid]. Items move only within their own section. */
private class GridDragState(val grid: LazyGridState) {
    /** Section of the dragged item. */
    var sectionKey by mutableStateOf<String?>(null)
    /** The order shown for [sectionKey] while dragging (and until the new order arrives from the store). */
    var override by mutableStateOf<List<String>?>(null)
    var draggingKey by mutableStateOf<String?>(null)
    var dragOffset by mutableStateOf(Offset.Zero)
    private var startOrder: List<String> = emptyList()

    /** Grid index of the first item of each section (headers take an index too). */
    var sectionStarts: Map<String, Int> = emptyMap()

    fun itemsOf(section: GridSection): List<String> =
        if (sectionKey == section.key) override ?: section.items else section.items

    fun start(key: String, section: String, current: List<String>) {
        startOrder = current
        sectionKey = section
        override = current
        draggingKey = key
        dragOffset = Offset.Zero
    }

    fun drag(delta: Offset) {
        dragOffset += delta
        trySwap()
    }

    /** Returns the new order if it changed. */
    fun end(): List<String>? {
        val result = override?.takeIf { it != startOrder }
        draggingKey = null
        dragOffset = Offset.Zero
        if (result == null) override = null
        return result
    }

    fun draggedInfo(): LazyGridItemInfo? {
        val key = draggingKey ?: return null
        return grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    }

    fun trySwap() {
        val key = draggingKey ?: return
        val list = override ?: return
        val dragged = draggedInfo() ?: return
        val start = sectionStarts[sectionKey] ?: return
        // Wait until the layout reflects the previous move.
        if (dragged.index != start + list.indexOf(key)) return
        val cx = dragged.offset.x + dragOffset.x + dragged.size.width / 2f
        val cy = dragged.offset.y + dragOffset.y + dragged.size.height / 2f
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != key && it.key in list &&
                cx >= it.offset.x && cx < it.offset.x + it.size.width &&
                cy >= it.offset.y && cy < it.offset.y + it.size.height
        } ?: return
        val from = list.indexOf(key)
        val to = list.indexOf(target.key as String)
        if (from < 0 || to < 0) return
        // Keep the scroll position when the first visible item takes part in the move.
        if (from == grid.firstVisibleItemIndex || to == grid.firstVisibleItemIndex) {
            grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        }
        override = list.toMutableList().apply { add(to, removeAt(from)) }
        // The dragged item now sits in the target's slot; keep it under the finger.
        dragOffset += Offset(
            (dragged.offset.x - target.offset.x).toFloat(),
            (dragged.offset.y - target.offset.y).toFloat(),
        )
    }
}

/**
 * One vertically scrolling grid made of [sections], each with a full-width header.
 * Tap opens, long-press then drag reorders within the section,
 * long-press without moving calls [onItemLongPress].
 */
@Composable
fun SectionedReorderableGrid(
    sections: List<GridSection>,
    onItemClick: (String) -> Unit,
    onItemLongPress: (String) -> Unit,
    header: @Composable (section: GridSection, index: Int) -> Unit,
    empty: @Composable (section: GridSection) -> Unit,
    modifier: Modifier = Modifier,
    onDraggingChange: (Boolean) -> Unit = {},
    /** Content type of an item, so the grid reuses a tile only for one of the same kind. */
    itemContentType: (key: String) -> Any? = { "item" },
    columns: Int = 4,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    gridState: LazyGridState = rememberLazyGridState(),
    itemContent: @Composable (key: String, dragging: Boolean) -> Unit,
) {
    val state = remember(gridState) { GridDragState(gridState) }
    val haptics = LocalHapticFeedback.current
    val currentSections by rememberUpdatedState(sections)
    val click by rememberUpdatedState(onItemClick)
    val longPress by rememberUpdatedState(onItemLongPress)
    val draggingChange by rememberUpdatedState(onDraggingChange)

    // The store delivered a new list: drop the local order.
    LaunchedEffect(sections.map { it.items }) {
        if (state.draggingKey == null) {
            state.override = null
            state.sectionKey = null
        }
    }

    // Auto-scroll while an item is dragged near the top or bottom edge.
    LaunchedEffect(state.draggingKey) {
        draggingChange(state.draggingKey != null)
        if (state.draggingKey == null) return@LaunchedEffect
        while (state.draggingKey != null) {
            withFrameNanos { }
            val info = state.draggedInfo() ?: continue
            val layout = gridState.layoutInfo
            val top = info.offset.y + state.dragOffset.y
            val bottom = top + info.size.height
            val edge = info.size.height * 0.5f
            val speed = when {
                top < layout.viewportStartOffset + edge -> -12f
                bottom > layout.viewportEndOffset - edge -> 12f
                else -> 0f
            }
            if (speed != 0f) {
                val consumed = gridState.scrollBy(speed)
                if (consumed != 0f) {
                    state.dragOffset += Offset(0f, consumed)
                    state.trySwap()
                }
            }
        }
    }

    val shownSections = sections.map { it to state.itemsOf(it) }
    state.sectionStarts = buildMap {
        var index = 0
        for ((section, list) in shownSections) {
            index++ // header
            put(section.key, index)
            index += list.size.coerceAtLeast(1) // an empty section shows a placeholder
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        shownSections.forEachIndexed { sectionIndex, (section, shown) ->
            item(key = "header:${section.key}", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Box(Modifier.animateItem()) { header(section, sectionIndex) }
            }
            if (shown.isEmpty()) {
                item(key = "empty:${section.key}", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    Box(Modifier.animateItem()) { empty(section) }
                }
            }
            items(shown, key = { it }, contentType = itemContentType) { pkg ->
                val dragging = state.draggingKey == pkg
                val interaction = remember { MutableInteractionSource() }
                val itemModifier = if (dragging) {
                    Modifier
                        .zIndex(1f)
                        .graphicsLayer {
                            translationX = state.dragOffset.x
                            translationY = state.dragOffset.y
                            scaleX = 1.08f
                            scaleY = 1.08f
                        }
                } else {
                    Modifier.animateItem()
                }
                Box(
                    itemModifier
                        .clip(RoundedCornerShape(16.dp))
                        .indication(interaction, ripple())
                        .pointerInput(pkg, section.key) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val press = PressInteraction.Press(down.position)
                                interaction.tryEmit(press)
                                val long = awaitLongPressOrCancellation(down.id)
                                if (long == null) {
                                    val up = currentEvent.changes.firstOrNull { it.id == down.id }
                                    val isTap = up != null && up.changedToUp() &&
                                        (up.position - down.position).getDistance() < viewConfiguration.touchSlop
                                    interaction.tryEmit(if (isTap) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                                    if (isTap) click(pkg)
                                    return@awaitEachGesture
                                }
                                interaction.tryEmit(PressInteraction.Cancel(press))
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val current = currentSections.firstOrNull { it.key == section.key }
                                    ?: return@awaitEachGesture
                                state.start(pkg, section.key, state.itemsOf(current))
                                var total = Offset.Zero
                                var moved = false
                                drag(long.id) { change ->
                                    val delta = change.positionChange()
                                    total += delta
                                    if (!moved && total.getDistance() > viewConfiguration.touchSlop) moved = true
                                    state.drag(delta)
                                    change.consume()
                                }
                                val newOrder = state.end()
                                if (newOrder != null) current.onReorder(newOrder)
                                if (!moved) longPress(pkg)
                            }
                        },
                ) {
                    itemContent(pkg, dragging)
                }
            }
        }
    }
}
