package com.medhat.dhikri

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Search stays hidden while scrolling forward and returns only on reverse scroll. */
@Composable
internal fun rememberShowSearchOnDownScroll(scrollState: ScrollState): Boolean {
    var visible by remember(scrollState) { mutableStateOf(true) }
    LaunchedEffect(scrollState) {
        var previous = scrollState.value
        snapshotFlow { scrollState.value }.distinctUntilChanged().collect { current ->
            val delta = current - previous
            if (delta > 0) visible = false
            else if (delta < 0) visible = true
            previous = current
        }
    }
    return visible
}

@Composable
internal fun rememberShowSearchOnDownScroll(listState: LazyListState): Boolean {
    var visible by remember(listState) { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var previous = listState.firstVisibleItemIndex.toLong() * 1_000_000L + listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex.toLong() * 1_000_000L + listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged().collect { current ->
                val delta = current - previous
                if (delta > 0L) visible = false
                else if (delta < 0L) visible = true
                previous = current
            }
    }
    return visible
}
