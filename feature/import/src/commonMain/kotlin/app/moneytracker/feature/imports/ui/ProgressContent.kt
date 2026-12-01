package app.moneytracker.feature.imports.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Radius
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.feature.imports.ui.model.ProgressModel
import app.moneytracker.feature.imports.ui.model.ProgressStep
import app.moneytracker.feature.imports.ui.model.StepStatus
import app.moneytracker.feature.imports.ui.text.ImportTexts
import androidx.compose.foundation.shape.RoundedCornerShape

private const val PROGRESS_LABEL = "Прогресс импорта"
private const val STATUS_DONE = "Готово"
private const val STATUS_ACTIVE = "Выполняется"
private const val STATUS_WAITING = "Ожидает"

@Composable
internal fun ProgressContent(model: ProgressModel, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(model.title, Modifier.weight(1f), style = typography.titleMedium, color = colors.onSurface)
                model.percent?.let {
                    Text("$it %", style = MoneyTrackerTheme.amountTypography.medium, color = colors.onSurface)
                }
            }
            ProgressTrack(model.fraction)
            model.counter?.let {
                Text(it, style = typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Column {
            model.steps.forEach { StepRow(it) }
        }
        if (model.showRulesNotice) {
            Row(
                Modifier.fillMaxWidth().background(colors.surfaceContainerLow, MtShapes.md).padding(Spacing.space3),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            ) {
                MtIcon(MtIcons.PLANNED, size = 18.dp, tint = MoneyTrackerTheme.extendedColors.planned)
                Text(ImportTexts.RULES_NOTICE, style = typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** 8 dp track; [fraction] `null` is indeterminate. */
@Composable
private fun ProgressTrack(fraction: Float?) {
    val colors = MoneyTrackerTheme.colors
    val shape = RoundedCornerShape(Radius.xs)
    val fill = MoneyTrackerTheme.extendedColors.budgetOk
    val base = Modifier.fillMaxWidth().height(8.dp).clip(shape).semantics { contentDescription = PROGRESS_LABEL }
    if (fraction == null) {
        LinearProgressIndicator(
            modifier = base,
            color = fill,
            trackColor = colors.surfaceContainerHighest,
            gapSize = 0.dp,
        )
    } else {
        Row(base.background(colors.surfaceContainerHighest)) {
            Row(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(fill)) {}
        }
    }
}

@Composable
private fun StepRow(step: ProgressStep) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.width(32.dp), horizontalArrangement = Arrangement.Start) {
            when (step.status) {
                StepStatus.DONE -> MtIcon("check_circle", contentDescription = STATUS_DONE, filled = true, tint = colors.primary)
                StepStatus.ACTIVE -> MtIcon("progress_activity", contentDescription = STATUS_ACTIVE, tint = colors.primary)
                StepStatus.WAITING -> MtIcon("radio_button_unchecked", contentDescription = STATUS_WAITING, tint = colors.outline)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(step.title, style = typography.bodyLarge, color = colors.onSurface)
            step.note?.let { Text(it, style = typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        step.count?.let {
            Text(it, style = MoneyTrackerTheme.amountTypography.small, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}
