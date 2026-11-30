package app.moneytracker.core.designsystem.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Dashed outline: the mark of everything planned and of «add» slots. */
fun Modifier.dashedBorder(width: Dp, color: Color, shape: Shape, dash: Dp = 4.dp, gap: Dp = 3.dp): Modifier =
    drawBehind {
        val stroke = width.toPx()
        val outline = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
        translate(stroke / 2, stroke / 2) {
            drawOutline(
                outline = outline,
                color = color,
                style = Stroke(
                    width = stroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), gap.toPx())),
                ),
            )
        }
    }

/** Dotted underline of a budget figure: the figure is a link to its Breakdown. */
fun Modifier.dottedUnderline(color: Color, offset: Dp = 3.dp): Modifier = drawWithContent {
    drawContent()
    val y = size.height - 4.dp.toPx() + offset.toPx() / 2
    drawLine(
        color = color,
        start = Offset(0f, y),
        end = Offset(size.width, y),
        strokeWidth = 1.5.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 2.5.dp.toPx())),
    )
}
