package app.moneta.core.designsystem.content

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.theme.MtShapes

/** How the shared content of a row looks on a platform; [stackedFit] — keeps the words of a stacked title whole. */
@Immutable
data class RowLook(
    val avatar: Dp,
    val avatarIcon: Dp,
    val badgeShape: Shape,
    val todoShape: Shape,
    val tagShape: Shape,
    val tagFilled: Boolean,
    val plannedDashed: Boolean,
    val stackedFit: ((TextUnit) -> TextAutoSize)? = null,
    val envelopeAvatar: Dp = 32.dp,
    val envelopeIcon: Dp = 18.dp,
    /** The size a small control inside a row is pressed on. */
    val touch: Dp = 48.dp,
    /** The arrow of a row that opens something is paler than its other signs. */
    val paleChevron: Boolean = false,
    /** The letter spacing of the lines under the name of an envelope, when it is not the one of the text style. */
    val envelopeTracking: TextUnit = TextUnit.Unspecified,
) {
    companion object {
        val Phone = RowLook(40.dp, 24.dp, MtShapes.xs, MtShapes.xs, MtShapes.xs, tagFilled = false, plannedDashed = true)
        val Wide = Phone.copy(avatar = 28.dp, avatarIcon = 17.dp, envelopeAvatar = 28.dp, envelopeIcon = 17.dp)
        val Ios = RowLook(
            32.dp, 20.dp, RoundedCornerShape(10.dp), RoundedCornerShape(9.dp), RoundedCornerShape(10.dp),
            tagFilled = true, plannedDashed = false, envelopeIcon = 20.dp, touch = 44.dp, paleChevron = true, envelopeTracking = (-0.2).sp,
        )
    }
}

val LocalRowLook = staticCompositionLocalOf<RowLook?> { null }

@Composable
internal fun rowLook(): RowLook = LocalRowLook.current ?: if (isWideLayout()) RowLook.Wide else RowLook.Phone
