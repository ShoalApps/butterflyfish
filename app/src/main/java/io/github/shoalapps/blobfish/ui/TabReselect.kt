package io.github.shoalapps.blobfish.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Taps on the bottom tab (or rail item) that's already open. */
object TabReselect {
    internal val taps = MutableSharedFlow<String>(extraBufferCapacity = 1)
    fun tapped(route: String) { taps.tryEmit(route) }
}

/** Runs [action] when the open tab is tapped again; only the screen showing hears it. */
@Composable
internal fun OnTabReselected(route: String, action: suspend () -> Unit) {
    val current by rememberUpdatedState(action)
    LaunchedEffect(route) {
        TabReselect.taps.collect { tapped ->
            // In its own job: touching the list cancels a scroll, which mustn't end the listening too.
            if (tapped == route) launch { current() }
        }
    }
}

/** [leading] counts items at the start that may take no space, which the list then skips over. */
internal fun LazyListState.isAtTop(leading: Int = 0) =
    firstVisibleItemIndex <= leading && firstVisibleItemScrollOffset == 0

/**
 * Glides to the top. From far down it starts nearer, rather than racing through every row. False if
 * it was there already, judged by whether anything moved: a list can start with rows that take no
 * space (hidden posts), so being at the top doesn't always mean showing row 0.
 */
internal suspend fun LazyListState.glideToTop(): Boolean {
    val from = firstVisibleItemIndex to firstVisibleItemScrollOffset
    if (firstVisibleItemIndex > 12) scrollToItem(12)
    animateScrollToItem(0)
    return from != (firstVisibleItemIndex to firstVisibleItemScrollOffset)
}
