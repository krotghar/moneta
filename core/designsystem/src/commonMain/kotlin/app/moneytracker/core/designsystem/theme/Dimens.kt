package app.moneytracker.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** 4dp grid. Screen side padding is [space4]. */
object Spacing {
    val space1 = 4.dp
    val space2 = 8.dp
    val space3 = 12.dp
    val space4 = 16.dp
    val space6 = 24.dp
    val space8 = 32.dp
}

object Radius {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 28.dp
}

/** Corner shapes by token: chip [sm], card and key [md], FAB [lg], bottom sheet [xl], buttons and avatars [full]. */
object MtShapes {
    val xs = RoundedCornerShape(Radius.xs)
    val sm = RoundedCornerShape(Radius.sm)
    val md = RoundedCornerShape(Radius.md)
    val lg = RoundedCornerShape(Radius.lg)
    val xl = RoundedCornerShape(Radius.xl)
    val sheet = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
    val full = CircleShape
}

/** Shadows exist only on the FAB and the bottom sheet (`elevation-3`); cards are separated by tone. */
object Elevation {
    val level1 = 1.dp
    val level3 = 6.dp
}

internal val M3Shapes = Shapes(
    extraSmall = MtShapes.xs,
    small = MtShapes.sm,
    medium = MtShapes.md,
    large = MtShapes.lg,
    extraLarge = MtShapes.xl,
)
