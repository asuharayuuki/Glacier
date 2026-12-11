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

/** Drag state of a [ReorderableAppGrid]. */
private class GridDragState(val grid: LazyGridState) {
    /** The order shown while dragging (and until the new order arrives from the store). */
    var override by mutableStateOf<List<String>?>(null)
    var draggingKey by mutableStateOf<String?>(null)
    var dragOffset by mutableStateOf(Offset.Zero)
    private var startOrder: List<String> = emptyList()

    fun start(key: String, current: List<String>) {
        startOrder = current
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
        // Wait until the layout reflects the previous move.
        if (dragged.index != list.indexOf(key)) return
        val cx = dragged.offset.x + dragOffset.x + dragged.size.width / 2f
        val cy = dragged.offset.y + dragOffset.y + dragged.size.height / 2f
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != key &&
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
 * A grid of packages with [columns] columns. Tap opens, long-press then drag reorders,
 * long-press without moving calls [onItemLongPress].
 */
@Composable
fun ReorderableAppGrid(
    items: List<String>,
    onReorder: (List<String>) -> Unit,
    onItemClick: (String) -> Unit,
    onItemLongPress: (String) -> Unit,
    onDraggingChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    columns: Int = 4,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    itemContent: @Composable (pkg: String, dragging: Boolean) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val state = remember(gridState) { GridDragState(gridState) }
    val haptics = LocalHapticFeedback.current
    val currentItems by rememberUpdatedState(items)
    val reorder by rememberUpdatedState(onReorder)
    val click by rememberUpdatedState(onItemClick)
    val longPress by rememberUpdatedState(onItemLongPress)
    val draggingChange by rememberUpdatedState(onDraggingChange)

    // The store delivered a new list: drop the local order.
    LaunchedEffect(items) {
        if (state.draggingKey == null) state.override = null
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

    val shown = state.override ?: items
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        items(shown, key = { it }) { pkg ->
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
                    .pointerInput(pkg) {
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
                            state.start(pkg, state.override ?: currentItems)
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
                            if (newOrder != null) reorder(newOrder)
                            if (!moved) longPress(pkg)
                        }
                    },
            ) {
                itemContent(pkg, dragging)
            }
        }
    }
}
