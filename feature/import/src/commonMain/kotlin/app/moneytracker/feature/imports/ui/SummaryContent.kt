package app.moneytracker.feature.imports.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.feature.imports.ui.model.NoticeKind
import app.moneytracker.feature.imports.ui.model.SkippedGroup
import app.moneytracker.feature.imports.ui.model.SkippedRow
import app.moneytracker.feature.imports.ui.model.SummaryModel
import app.moneytracker.feature.imports.ui.model.SummaryNotice
import app.moneytracker.feature.imports.ui.model.TransferredRow
import app.moneytracker.feature.imports.ui.text.ImportTexts

@Composable
internal fun SummaryContent(model: SummaryModel, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth()) {
        item { StatusBlock() }
        if (model.transferred.isNotEmpty()) {
            item { ListHeader(ImportTexts.SUMMARY_TRANSFERRED, trailing = ImportTexts.SUMMARY_TRANSFERRED_COLUMN) }
            items(model.transferred) { TransferredLine(it) }
        }
        if (model.skipped.isNotEmpty()) {
            item { ListHeader(ImportTexts.SUMMARY_SKIPPED, trailing = model.skippedTotal) }
            items(model.skipped) { SkippedGroupBlock(it) }
        }
        if (model.notices.isNotEmpty()) {
            item { ListHeader(ImportTexts.SUMMARY_NOTICES) }
            items(model.notices) { NoticeLine(it) }
        }
        item { Spacer(Modifier.height(Spacing.space4)) }
    }
}

@Composable
private fun StatusBlock() {
    val colors = MoneyTrackerTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon("check_circle", size = 40.dp, filled = true, tint = colors.primary)
        Text(ImportTexts.SUMMARY_STATUS, style = MoneyTrackerTheme.typography.titleMedium, color = colors.onSurface)
        Text(
            ImportTexts.SUMMARY_STATUS_NOTE,
            style = MoneyTrackerTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun TransferredLine(row: TransferredRow) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface)
            if (row.details != null) {
                Text(row.details, style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (row.created != null) {
            Text(
                row.created,
                style = MoneyTrackerTheme.amountTypography.small,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
private fun SkippedGroupBlock(group: SkippedGroup) {
    Column(Modifier.fillMaxWidth().padding(top = Spacing.space2)) {
        Text(
            group.title,
            Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space1),
            style = MoneyTrackerTheme.typography.labelLarge,
            color = MoneyTrackerTheme.colors.onSurface,
        )
        group.rows.forEach { SkippedLine(it) }
    }
}

@Composable
private fun SkippedLine(row: SkippedRow) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            row.text,
            Modifier.weight(1f),
            style = MoneyTrackerTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Text(row.count, style = MoneyTrackerTheme.amountTypography.small, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun NoticeLine(notice: SummaryNotice) {
    when (notice.kind) {
        NoticeKind.WARNING -> WarningLine(notice)
        NoticeKind.BALANCE_MISMATCH -> MismatchPlate(notice)
    }
}

@Composable
private fun WarningLine(notice: SummaryNotice) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.Top,
    ) {
        MtIcon(MtIcons.WARNING, size = 18.dp, tint = MoneyTrackerTheme.extendedColors.budgetWarn)
        Text(
            notice.text,
            Modifier.weight(1f),
            style = MoneyTrackerTheme.typography.bodyMedium,
            color = colors.onSurface,
        )
        if (notice.count != null) {
            Text(notice.count, style = MoneyTrackerTheme.amountTypography.small, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}

/** Same plate as the breakdown alert, but with two lines: account name and both balances. */
@Composable
private fun MismatchPlate(notice: SummaryNotice) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space4, vertical = Spacing.space1)
            .clip(MtShapes.md)
            .background(colors.errorContainer)
            .padding(Spacing.space3),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon(MtIcons.ERROR, size = 18.dp, tint = colors.onErrorContainer)
        Column(Modifier.weight(1f)) {
            Text(
                ImportTexts.SUMMARY_BALANCE_MISMATCH,
                style = MoneyTrackerTheme.typography.labelMedium,
                color = colors.onErrorContainer,
            )
            Text(notice.text, style = MoneyTrackerTheme.typography.bodyMedium, color = colors.onErrorContainer)
            if (notice.detail != null) {
                Text(
                    withCurrencyGlyphs(notice.detail),
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = colors.onErrorContainer,
                )
            }
        }
    }
}
