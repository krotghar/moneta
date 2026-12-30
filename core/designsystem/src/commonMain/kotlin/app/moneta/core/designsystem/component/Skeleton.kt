package app.moneta.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.theme.MonetaTheme
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The shape of the screen a skeleton stands for. */
enum class SkeletonKind { Rows, Cards, Envelopes, Charts, Table }

/**
 * Grey bars in the shape of a screen while its data is on the way, with a glint running over them; none when the system
 * asks for less motion. Appears only after a while: data that comes within it does not flash them.
 */
@Composable
fun MtSkeleton(kind: SkeletonKind, modifier: Modifier = Modifier) = SkeletonScreen(kind, modifier, rememberReducedMotion())

@Composable
internal expect fun rememberReducedMotion(): Boolean

@Composable
internal fun SkeletonScreen(kind: SkeletonKind, modifier: Modifier, still: Boolean) {
    if (!rememberSkeletonShown()) return
    SkeletonPaintProvider(still) {
        val wide = isWideLayout()
        Box(modifier.fillMaxSize().clipToBounds().clearAndSetSemantics { contentDescription = SKELETON_LABEL }) {
            // The bars keep their sizes: what does not fit is cut off.
            Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)) {
                when (kind) {
                    SkeletonKind.Rows -> Days()
                    SkeletonKind.Cards -> if (wide) WideCards() else Cards()
                    SkeletonKind.Envelopes -> if (wide) WideEnvelopes() else Envelopes()
                    SkeletonKind.Charts -> if (wide) WideCharts() else Charts()
                    SkeletonKind.Table -> TableRows(18)
                }
            }
        }
    }
}

internal const val SKELETON_LABEL = "Загрузка"

private const val SKELETON_DELAY_MILLIS = 300L

@Composable
internal fun rememberSkeletonShown(): Boolean {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SKELETON_DELAY_MILLIS)
        shown = true
    }
    return shown
}

/** [glint] — laid over the window, one for all the bars; `null` — there is none. */
private class SkeletonPaint(val base: Color, val glint: State<Brush>?)

private val LocalSkeletonPaint = staticCompositionLocalOf<SkeletonPaint> { error("No skeleton") }

private const val GLINT_TILE = 1400f
private const val GLINT_MILLIS = 1600
private const val GLINT_ANGLE = 10 * PI / 180

/** What [SkeletonBar] is painted with. */
@Composable
internal fun SkeletonPaintProvider(still: Boolean, content: @Composable () -> Unit) {
    val colors = MonetaTheme.colors
    val dark = colors.surface.luminance() < 0.5f
    val shift = if (still) {
        null
    } else {
        rememberInfiniteTransition().animateFloat(
            -GLINT_TILE / 2,
            GLINT_TILE / 2,
            infiniteRepeatable(tween(GLINT_MILLIS, easing = LinearEasing)),
        )
    }
    val light = Color.White.copy(alpha = if (dark) 0.14f else 0.69f)
    val density = LocalDensity.current
    val glint = shift?.let { remember(it, light, density) { derivedStateOf { glint(light, it.value, density) } } }
    val paint = SkeletonPaint(colors.surfaceContainerHighest, glint)
    CompositionLocalProvider(LocalSkeletonPaint provides paint, content = content)
}

private fun glint(light: Color, shift: Float, density: Density): Brush = with(density) {
    val axis = Offset(cos(GLINT_ANGLE).toFloat(), sin(GLINT_ANGLE).toFloat())
    val start = Offset(shift.dp.toPx(), 0f)
    val clear = light.copy(alpha = 0f)
    Brush.linearGradient(
        0.35f to clear,
        0.5f to light,
        0.65f to clear,
        start = start,
        // So that the tile repeats after its width along the screen.
        end = start + axis * (GLINT_TILE.dp.toPx() * axis.x),
        tileMode = TileMode.Repeated,
    )
}

/** One grey bar; the glint is seen through it where it stands in the window. */
@Composable
internal fun SkeletonBar(modifier: Modifier, shape: Shape = RoundedCornerShape(6.dp)) {
    val paint = LocalSkeletonPaint.current
    var place by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.onGloballyPositioned { place = it.positionInWindow() }.clip(shape).drawBehind {
            drawRect(paint.base)
            val glint = paint.glint?.value ?: return@drawBehind
            translate(-place.x, -place.y) { drawRect(glint, place, size) }
        },
    )
}

@Composable
internal fun SkeletonBar(width: Int, height: Int, top: Int = 0, bottom: Int = 0) =
    SkeletonBar(Modifier.padding(top = top.dp, bottom = bottom.dp).size(width.dp, height.dp))

@Composable
internal fun SkeletonShare(share: Float, height: Int, top: Int = 0) =
    SkeletonBar(Modifier.padding(top = top.dp).fillMaxWidth(share).height(height.dp))

@Composable
internal fun SkeletonCircle(size: Dp) = SkeletonBar(Modifier.size(size), CircleShape)

/** The sign, two lines and what stands on the right. */
@Composable
internal fun SkeletonRow(avatar: Dp, title: Int, sub: Int, end: Int, height: Dp, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(height).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkeletonCircle(avatar)
        Column {
            SkeletonBar(title, 14)
            SkeletonBar(sub, 10, top = 8)
        }
        Spacer(Modifier.weight(1f))
        SkeletonBar(end, 14)
    }
}

/** A row of the budget: the second line goes under the amount too. */
@Composable
internal fun SkeletonEnvelopeRow(title: Int, sub: Int, height: Dp, start: Dp, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(height).padding(start = start, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkeletonCircle(32.dp)
        Column(Modifier.weight(1f)) {
            Row {
                SkeletonBar(title, 14)
                Spacer(Modifier.weight(1f))
                SkeletonBar(76, 16)
            }
            SkeletonBar(sub, 10, top = 6)
        }
    }
}

/** The card of a figure over a list. */
@Composable
private fun LowCard(modifier: Modifier = Modifier, radius: Dp = 16.dp, content: @Composable () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(radius)).background(MonetaTheme.colors.surfaceContainerLow).padding(16.dp)) { content() }
}

private val PhoneCard = Modifier.fillMaxWidth().padding(horizontal = 16.dp)

/** The heading of a group with its total. */
@Composable
internal fun SkeletonHeading(width: Int, height: Int, total: Int, totalHeight: Int, side: Dp, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = side), horizontalArrangement = Arrangement.SpaceBetween) {
        SkeletonBar(width, height, top = 14, bottom = 10)
        SkeletonBar(total, totalHeight, top = 16)
    }
}

@Composable
private fun Days() {
    var row = 0
    Spacer(Modifier.height(8.dp))
    listOf(3, 2, 3, 1).forEach { rows ->
        SkeletonHeading(140, 14, 60, 10, 16.dp)
        repeat(rows) {
            row++
            SkeletonRow(40.dp, 90 + row * 37 % 80, 120 + row * 53 % 90, 72, 64.dp)
        }
    }
}

@Composable
private fun Cards() {
    LowCard(PhoneCard) {
        SkeletonBar(110, 12)
        SkeletonBar(170, 26, top = 10)
        SkeletonShare(0.86f, 10, top = 12)
        SkeletonShare(0.62f, 10, top = 8)
    }
    listOf(3, 2).forEachIndexed { group, rows ->
        SkeletonHeading(if (group == 0) 110 else 150, 14, 64, 12, 16.dp, Modifier.padding(top = 10.dp))
        repeat(rows) { SkeletonRow(40.dp, 90 + (it + group) * 37 % 70, 80 + (it + group) * 53 % 50, 84, 64.dp) }
    }
}

@Composable
private fun Envelopes() {
    LowCard(PhoneCard) {
        SkeletonBar(150, 12)
        SkeletonBar(170, 26, top = 10)
        SkeletonBar(Modifier.padding(top = 12.dp).size(130.dp, 40.dp), RoundedCornerShape(20.dp))
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        listOf(84, 72, 72).forEach {
            Column {
                SkeletonBar(it * 4 / 5, 10)
                SkeletonBar(it, 14, top = 8)
            }
        }
    }
    listOf(3, 4, 2).forEachIndexed { group, rows ->
        repeat(rows) {
            SkeletonEnvelopeRow(80 + (it + group) * 37 % 60, 130 + (it + group) * 29 % 40, 56.dp, if (it == 0) 16.dp else 58.dp)
        }
    }
}

/** A card of a report: its name, the figure, what [extra] adds and a bar of [height]. */
@Composable
internal fun SkeletonReport(height: Int, extra: @Composable () -> Unit = {}) {
    SkeletonBar(130, 14)
    SkeletonBar(170, 24, top = 12)
    extra()
    SkeletonShare(1f, height, top = 14)
}

@Composable
internal fun SkeletonShares() {
    listOf(0.92f, 0.7f, 0.52f, 0.34f).forEach { SkeletonShare(it, 8, top = 18) }
}

@Composable
private fun Charts() {
    val card = PhoneCard.padding(top = 12.dp)
    LowCard(card) { SkeletonReport(6) }
    LowCard(card) { SkeletonReport(8) { SkeletonShares() } }
    LowCard(card) { SkeletonReport(150) }
}

@Composable
private fun WideRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun WideCharts() {
    WideRow(Modifier.padding(bottom = 12.dp)) {
        repeat(4) {
            LowCard(Modifier.weight(1f), 12.dp) {
                SkeletonBar(110, 10)
                SkeletonBar(130, 20, top = 10)
                SkeletonBar(90, 10, top = 10)
            }
        }
    }
    WideRow(Modifier.padding(bottom = 12.dp)) {
        repeat(2) { LowCard(Modifier.weight(1f), 12.dp) { SkeletonReport(190) } }
    }
    WideRow {
        repeat(2) { LowCard(Modifier.weight(1f), 12.dp) { SkeletonReport(8) { SkeletonShares() } } }
    }
}

@Composable
private fun WideCards() {
    Row(
        Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        listOf(130, 110, 110, 90).forEach {
            Column {
                SkeletonBar(72, 10)
                SkeletonBar(it, 18, top = 8)
            }
        }
    }
    TableRows(12)
}

@Composable
private fun WideEnvelopes() {
    Column(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(12.dp)).background(MonetaTheme.colors.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        SkeletonBar(150, 10)
        SkeletonBar(170, 22, top = 8)
    }
    TableRows(18)
}

@Composable
private fun TableRows(rows: Int) {
    repeat(rows) { row ->
        Row(
            Modifier.fillMaxWidth().height(35.dp).padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1.2f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                SkeletonCircle(24.dp)
                Box(Modifier.weight(1f)) { SkeletonShare((40 + row * 37 % 45) / 100f, 12) }
            }
            Box(Modifier.weight(1f)) { SkeletonShare((40 + row * 53 % 50) / 100f, 12) }
            SkeletonBar(90, 12)
            SkeletonBar(100, 12)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MonetaTheme.colors.surfaceContainerHighest))
    }
}
