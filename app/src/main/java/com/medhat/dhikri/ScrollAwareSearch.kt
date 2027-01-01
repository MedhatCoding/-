package com.medhat.dhikri

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Keeps search visible until the user reverses scroll direction. */
@Composable
internal fun rememberShowSearchOnDownScroll(listState: LazyListState): Boolean {
    var visible by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState) {
        var previous = listState.firstVisibleItemIndex.toLong() * 1_000_000L +
            listState.firstVisibleItemScrollOffset.toLong()
        snapshotFlow {
            listState.firstVisibleItemIndex.toLong() * 1_000_000L +
                listState.firstVisibleItemScrollOffset.toLong()
        }.distinctUntilChanged().collect { current ->
            val delta = current - previous
            if (delta < -1L) visible = true
            else if (delta > 1L) visible = false
            previous = current
        }
    }
    return visible
}
