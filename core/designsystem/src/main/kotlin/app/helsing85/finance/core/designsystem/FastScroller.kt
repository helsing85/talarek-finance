package app.helsing85.finance.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A handle on the right edge of a long list, for getting far quickly: it shows while the list moves and fades soon
 * after, and dragging it jumps through the list, with [label] of the row it reaches in a bubble beside the finger (a
 * first letter, a count, a date; null shows none). It is there only for a list several screens long, and only the
 * handle itself takes touches, so the rows' own buttons under the edge keep working while it is hidden.
 *
 * Put it over the list, in the same Box, the same size: `FastScroller(state, Modifier.matchParentSize())`. Only the
 * handle takes touches; the rest of it lets them through to the list.
 */
@Composable
fun FastScroller(state: LazyListState, modifier: Modifier = Modifier, label: (Int) -> String? = { null }) {
    val total by remember { derivedStateOf { state.layoutInfo.totalItemsCount } }
    val visible by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
    if (total == 0 || visible == 0 || total < visible * MIN_SCREENS) return

    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    /** Where the finger has taken the handle, from 0 at the top to 1 at the bottom, while dragging. */
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var shown by remember { mutableStateOf(false) }
    val moving = state.isScrollInProgress
    LaunchedEffect(moving, dragging) {
        if (moving || dragging) {
            shown = true
        } else {
            delay(HIDE_AFTER_MILLIS)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, label = "fast scroller")
    if (alpha == 0f) return

    val listFraction by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val last = (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(1)
            (state.firstVisibleItemIndex.toFloat() / last).coerceIn(0f, 1f)
        }
    }
    val fraction = if (dragging) dragFraction else listFraction
    val density = LocalDensity.current
    val thumbHeight = 56.dp
    BoxWithConstraints(modifier.alpha(alpha)) {
        val travel = with(density) { (maxHeight - thumbHeight).toPx() }.coerceAtLeast(1f)
        val thumbTop = (fraction * travel).roundToInt()
        fun jumpTo(newFraction: Float) {
            dragFraction = newFraction.coerceIn(0f, 1f)
            val target = (dragFraction * (total - 1)).roundToInt()
            scope.launch { state.scrollToItem(target) }
        }
        // The bubble, to the left of the handle, while dragging.
        if (dragging) {
            val text = label((dragFraction * (total - 1)).roundToInt())
            if (text != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(0, thumbTop) }
                        .padding(end = TOUCH_WIDTH + BUBBLE_GAP)
                        .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(28.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        // The handle: a wide, invisible touch area around a slim bar.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbTop) }
                .size(TOUCH_WIDTH, thumbHeight)
                // The handle sits on the screen's edge, where a swipe is otherwise the system's Back gesture.
                .systemGestureExclusion()
                .pointerInput(total, travel) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragFraction = listFraction
                            dragging = true
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            jumpTo(dragFraction + amount / travel)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .width(if (dragging) 8.dp else 6.dp)
                    .height(thumbHeight - 8.dp)
                    .background(
                        if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        CircleShape,
                    ),
            )
        }
    }
}

/** A list shorter than this many screens scrolls well enough by hand. */
private const val MIN_SCREENS = 3
private const val HIDE_AFTER_MILLIS = 1_500L
private val TOUCH_WIDTH = 32.dp
private val BUBBLE_GAP = 8.dp
