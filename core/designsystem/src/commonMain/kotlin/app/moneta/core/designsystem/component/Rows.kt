package app.moneta.core.designsystem.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.TagColor
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.Money

/** Left avatar of an [OperationRow]. */
sealed interface OperationAvatar {
    data class Category(val icon: String, val color: CategoryColor) : OperationAvatar

    /** Transfer between own accounts: `currency_exchange` on `surface-container-highest`. */
    data object Transfer : OperationAvatar
}

/** The icon of the avatar alone, for [PlannedOperationRow]. */
val OperationAvatar.iconName: String
    get() = when (this) {
        is OperationAvatar.Category -> icon
        OperationAvatar.Transfer -> MtIcons.TRANSFER
    }

/** A tag shown under the operation subtitle. */
data class TagLabel(val name: String, val color: TagColor)

/**
 * Feed row: avatar 40 · title and subtitle · amount on the right, from 64 high. Title — category («Категория /
 * подкатегория»), subtitle — payee · account · comment. [secondaryAmount] — the second grey line: conversion
 * to the main currency (`≈`) or the credited side of a transfer between currencies ([secondaryPrefix] `→`).
 * [dense] — 56 high with 4 dp padding, for the rows of a breakdown.
 * [subtitleIcon] — a small icon before the subtitle (`undo` for a refund, `event_repeat` for a posted recurring).
 * [reconciled] — a `check_circle` after the subtitle: the operation is reconciled with a bank statement.
 * [alert] — a small `budgetOver` line under the amount («конверт −3 200 ֏»).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OperationRow(
    title: String,
    subtitle: String,
    avatar: OperationAvatar,
    amount: Money,
    amountKind: AmountKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryAmount: Money? = null,
    secondaryPrefix: String = "≈",
    subtitleIcon: String? = null,
    tags: List<TagLabel> = emptyList(),
    onLongClick: (() -> Unit)? = null,
    dense: Boolean = false,
    reconciled: Boolean = false,
    alert: String? = null,
    todo: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (dense) 56.dp else 64.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = Spacing.space4, vertical = if (dense) Spacing.space1 else Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (avatar) {
            is OperationAvatar.Category -> CategoryAvatar(avatar.icon, avatar.color)
            OperationAvatar.Transfer -> Box(
                Modifier.size(40.dp).clip(MtShapes.full).background(MonetaTheme.colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { MtIcon(MtIcons.TRANSFER, tint = MonetaTheme.colors.onSurfaceVariant) }
        }
        Column(Modifier.weight(1f)) {
            RowTitle(title)
            RowSubtitle {
                if (todo != null) TodoBadge(todo)
                if (subtitleIcon != null) MtIcon(subtitleIcon, size = 14.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                SubtitleText(subtitle, Modifier.weight(1f, fill = false))
                if (reconciled) {
                    MtIcon(
                        "check_circle", size = 14.dp, tint = MonetaTheme.extendedColors.amountIncome,
                        contentDescription = "Сверено с выпиской",
                    )
                }
            }
            if (tags.isNotEmpty()) {
                ChipRow(Modifier.padding(top = Spacing.space1)) {
                    tags.forEach { MtTagChip(it.name, it.color) }
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Amount(amount, amountKind, style = MonetaTheme.amountTypography.medium.copy(lineHeight = 20.sp))
            if (secondaryAmount != null) {
                AmountText(
                    text = secondaryAmountText(secondaryAmount, secondaryPrefix),
                    style = MonetaTheme.amountTypography.small.copy(lineHeight = 16.sp),
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
            if (alert != null) {
                AmountText(
                    text = alert,
                    style = MonetaTheme.amountTypography.small.copy(lineHeight = 16.sp),
                    color = MonetaTheme.extendedColors.budgetOver,
                )
            }
        }
    }
}

/** «разнести»: a small `budget-warn` outlined badge in front of the subtitle of an operation that waits for something. */
@Composable
private fun TodoBadge(text: String) {
    val warn = MonetaTheme.extendedColors.budgetWarn
    Box(
        Modifier.clip(MtShapes.xs).border(1.dp, warn, MtShapes.xs).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MonetaTheme.typography.labelSmall, color = warn, maxLines = 1)
    }
}

/**
 * Not yet posted operation: dashed `planned` frame, dashed avatar, badge «по плану · дата», amount in `planned`,
 * actions «Пропустить» and «Провести», each when given. Without [onClick] the row is not clickable. Until posted it does not touch balances or envelopes.
 * [secondaryAmount] — the grey `≈` line under the amount (in the main currency); [badgeLate] — the badge of an overdue
 * occurrence, on `errorContainer`.
 */
@Composable
fun PlannedOperationRow(
    title: String,
    subtitle: String,
    icon: String,
    badge: String,
    amount: Money,
    onClick: (() -> Unit)?,
    onSkip: (() -> Unit)?,
    onPost: (() -> Unit)?,
    modifier: Modifier = Modifier,
    amountKind: AmountKind = AmountKind.Expense,
    skipLabel: String = "Пропустить",
    postLabel: String = "Провести",
    secondaryAmount: Money? = null,
    badgeLate: Boolean = false,
) {
    val planned = MonetaTheme.extendedColors.planned
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space2, vertical = Spacing.space1)
            .clip(MtShapes.md)
            .dashedBorder(1.5.dp, planned, MtShapes.md)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.space2, vertical = Spacing.space2),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).dashedBorder(1.5.dp, planned, MtShapes.full),
                contentAlignment = Alignment.Center,
            ) { MtIcon(icon, tint = planned) }
            Column(Modifier.weight(1f)) {
                RowTitle(title)
                RowSubtitle {
                    PlannedBadge(badge, late = badgeLate)
                    SubtitleText(subtitle)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Amount(amount, amountKind, color = planned)
                if (secondaryAmount != null) SecondaryAmount(secondaryAmount)
            }
        }
        if (onSkip != null || onPost != null) {
            Row(
                Modifier.fillMaxWidth().padding(top = Spacing.space1),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onSkip != null) MtButton(skipLabel, onSkip, variant = ButtonVariant.Text)
                if (onPost != null) MtButton(postLabel, onPost, variant = ButtonVariant.Planned, icon = "check")
            }
        }
    }
}

/**
 * Header of a list section: a day in the feed («Сегодня, 30 ноября»), an account group («В бюджете»).
 * [trailing] — an optional total on the right. [planned] — the «Запланировано» block: text in `planned` with ↻.
 */
@Composable
fun ListHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    iconTint: Color = Color.Unspecified,
    trailing: String? = null,
    planned: Boolean = false,
    /** With a large text: the title is whole and [trailing] stands under it. */
    stacked: Boolean = false,
    /** The title takes the lines it needs, [trailing] keeps its place: for a narrow column. */
    wraps: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val accent = if (planned) MonetaTheme.extendedColors.planned else colors.onSurface
    val leadingIcon = icon ?: if (planned) MtIcons.PLANNED else null
    val titleRow = @Composable { place: Modifier ->
        Row(place, horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            if (leadingIcon != null) {
                MtIcon(leadingIcon, size = 18.dp, tint = if (iconTint != Color.Unspecified) iconTint else accent)
            }
            Text(title, style = MonetaTheme.typography.titleSmall, color = accent, maxLines = if (stacked || wraps) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val total = @Composable {
        if (trailing != null) {
            Text(
                withCurrencyGlyphs(trailing),
                style = MonetaTheme.amountTypography.small.copy(lineHeight = MonetaTheme.typography.titleSmall.lineHeight),
                color = if (planned) accent else colors.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
    val place = modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4, bottom = Spacing.space1)
    if (stacked) {
        Column(place) {
            titleRow(Modifier)
            total()
        }
    } else {
        Row(place, horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
            titleRow(Modifier.weight(1f))
            total()
        }
    }
}

/**
 * Account row: type icon, name, «тип · валюта», balance in the account currency and, for a foreign currency,
 * `≈` in the main one. A negative balance is `error` with `−`. [budgetLabel] — «вне бюджета» before the subtitle.
 * [goal] — a second line under the title and the amount, from the second column ([AccountGoalStrip]).
 * [neutralBalance] — the balance in `onSurface` even below zero: a loan is owed by design, not overspent.
 */
@Composable
fun AccountRow(
    name: String,
    subtitle: String,
    icon: String,
    balance: Money,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    convertedBalance: Money? = null,
    budgetLabel: String? = null,
    goal: (@Composable () -> Unit)? = null,
    neutralBalance: Boolean = false,
) {
    val colors = MonetaTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.CenterVertically),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(MtShapes.full).background(colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { MtIcon(icon, tint = colors.onSurfaceVariant) }
            Column(Modifier.weight(1f)) {
                RowTitle(name)
                RowSubtitle {
                    if (budgetLabel != null) BudgetLabel(budgetLabel)
                    SubtitleText(subtitle)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Amount(balance, AmountKind.Balance, color = if (neutralBalance) colors.onSurface else Color.Unspecified)
                if (convertedBalance != null) SecondaryAmount(convertedBalance)
            }
        }
        if (goal != null) Box(Modifier.padding(start = 52.dp)) { goal() }
    }
}

/**
 * Goal progress under an account row: `flag` 14 dp, a 4 dp bar and a 12 sp [caption] with tabular digits.
 * [fraction] is 0..1.
 */
@Composable
fun AccountGoalStrip(fraction: Float, caption: String, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        MtIcon("flag", size = 14.dp, tint = colors.primary)
        Box(Modifier.weight(1f).height(4.dp).clip(MtShapes.full).background(colors.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(MtShapes.full).background(colors.primary))
        }
        Text(
            withCurrencyGlyphs(caption),
            style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Icon of an account by its type: cash `payments`, card `credit_card`, deposit `savings`, loan `credit_score`. */
fun AccountType.iconName(): String = when (this) {
    AccountType.CASH -> "payments"
    AccountType.CARD -> "credit_card"
    AccountType.BANK_ACCOUNT -> "account_balance"
    AccountType.DEPOSIT -> "savings"
    AccountType.LOAN -> "credit_score"
}

@Composable
private fun RowTitle(text: String) {
    Text(
        text,
        style = MonetaTheme.typography.bodyLarge,
        color = MonetaTheme.colors.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowSubtitle(content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun SubtitleText(text: String, modifier: Modifier = Modifier) {
    Text(
        withCurrencyGlyphs(text),
        modifier = modifier,
        style = MonetaTheme.typography.bodySmall,
        color = MonetaTheme.colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
