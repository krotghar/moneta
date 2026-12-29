package app.moneta.core.designsystem.ios

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

/** A text that wraps between words only, see [WordFit]. */
@Composable
fun WordsText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    IosText(text, style, color, modifier, maxLines)
