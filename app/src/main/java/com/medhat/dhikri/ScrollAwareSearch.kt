package com.medhat.dhikri

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Shows a compact search surface while the user drags the list toward its start.
 * It hides immediately on the opposite direction and after a short idle pause.
 */
@Composable
internal fun rememberShowSearchOnDownScroll(listState: LazyListState): Boolean {
    var visible by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState) {
        var previous = 0L
        snapshotFlow {
            listState.firstVisibleItemIndex.toLong() * 1_000_000L +
                listState.firstVisibleItemScrollOffset.toLong()
        }.distinctUntilChanged().collectLatest { current ->
            val delta = current - previous
            if (delta < -1L) visible = true
            else if (delta > 1L) visible = false
            previous = current
            delay(550)
            visible = false
        }
    }
    return visible
}
