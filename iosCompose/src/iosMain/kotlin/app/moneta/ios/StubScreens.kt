package app.moneta.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

@OptIn(ExperimentalComposeUiApi::class)
fun stubFeed(link: ScrollLink): UIViewController = ComposeUIViewController(configure = { opaque = false }) {
    val keys = remember { List(5000) { it } }
    LinkedList(link, keys, { 52f }) {
        items(keys, key = { it }) { index ->
            var taps by remember { mutableIntStateOf(0) }
            var shift by remember { mutableFloatStateOf(0f) }
            Row(
                Modifier.fillMaxWidth().height(if (index % 7 == 0) 72.dp else 52.dp).offset { IntOffset(shift.toInt(), 0) }
                    .draggable(rememberDraggableState { shift += it }, Orientation.Horizontal)
                    .clickable { taps++ }
                    .background(if (index % 2 == 0) Color.White else Color(0xFFE9E9EF)).padding(16.dp),
            ) { BasicText("Строка $index · касаний $taps") }
        }
    }
}
