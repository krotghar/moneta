package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.navigation.ImportRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.analytics.navigation.ReportNav

/** `mt-dayhead` inside the padded report list: title-small with an optional 18 dp icon, no side padding. */
@Composable
internal fun MoneySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    color: Color = Color.Unspecified,
    iconTint: Color = Color.Unspecified,
) {
    val colors = MoneyTrackerTheme.colors
    val textColor = if (color != Color.Unspecified) color else colors.onSurface
    Row(
        modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) MtIcon(icon, size = 18.dp, tint = if (iconTint != Color.Unspecified) iconTint else textColor)
        Text(title, style = MoneyTrackerTheme.typography.titleSmall, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Plate «N сумм не учтено — нет курса». */
@Composable
internal fun MissingRatePlate(count: Int, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier.fillMaxWidth().background(colors.surfaceContainerHigh, MtShapes.md).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("info", size = 18.dp, tint = colors.onSurfaceVariant)
        Text(missingRateText(count), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** The tab has no operations at all. */
@Composable
internal fun NoOperationsNote(nav: ReportNav) {
    CenteredNote(
        icon = "bar_chart",
        title = "Пока нет операций",
        text = "Отчёт появится, когда в бюджете будут операции: добавьте их вручную или импортируйте выписку.",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            MtButton("Импорт", onClick = { nav.open(ImportRoute) }, variant = ButtonVariant.Tonal)
            MtButton("Добавить операцию", onClick = { nav.open(OperationEditorRoute()) })
        }
    }
}

/** Big amount of a report head: label, amount, an optional suffix («в год») and a note. */
@Composable
internal fun MoneyHero(label: String, amount: String, note: String?, modifier: Modifier = Modifier, suffix: String? = null) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = typography.labelMedium, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                withCurrencyGlyphs(amount),
                style = MoneyTrackerTheme.amountTypography.large,
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            if (suffix != null) {
                Text(suffix, style = typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        if (note != null) Text(withCurrencyGlyphs(note), style = typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** A «label | amount» line of a report card. */
@Composable
internal fun MoneyLine(
    label: String,
    amount: String,
    modifier: Modifier = Modifier,
    amountColor: Color = Color.Unspecified,
    bold: Boolean = false,
    small: Boolean = false,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val labelStyle = if (small) typography.bodySmall else typography.bodyMedium
    val labelColor = if (small) colors.onSurfaceVariant else colors.onSurface
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = labelStyle.copy(fontWeight = if (bold) FontWeight.SemiBold else labelStyle.fontWeight),
            color = labelColor,
            modifier = Modifier.weight(1f),
        )
        Text(
            withCurrencyGlyphs(amount),
            style = if (small) typography.bodySmall.copy(fontFeatureSettings = "tnum") else MoneyTrackerTheme.amountTypography.small,
            color = if (amountColor != Color.Unspecified) amountColor else labelColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** `surface-container-low` card with padding 12/16. */
@Composable
internal fun MoneyCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().background(MoneyTrackerTheme.colors.surfaceContainerLow, MtShapes.lg).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/** Small «title … hint» line above a chart. */
@Composable
internal fun ChartTitle(title: String, hint: String?, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
        if (hint != null) Text(hint, style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
