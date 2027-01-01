package com.medhat.dhikri

import androidx.compose.foundation.ScrollState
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
