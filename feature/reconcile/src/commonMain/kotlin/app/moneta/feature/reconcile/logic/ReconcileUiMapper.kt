package app.moneta.feature.reconcile.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.formatRate
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.categoryPath
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.hasBankStatement
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.imports.statement.model.Statement
import app.moneta.imports.statement.model.StatementRow
import app.moneta.imports.statement.reconcile.MissingOperation
import app.moneta.imports.statement.reconcile.MissingRow
import app.moneta.imports.statement.reconcile.Reconciliation
import kotlinx.datetime.LocalDate
import kotlin.math.abs

private const val NO_CATEGORY = Words.NO_CATEGORY
private const val MATCHED_PREVIEW = 5

/** What the mapper needs to name things: accounts, categories, people and the current day. */
internal class ReconcileLookups(
    accounts: List<Account>,
    categories: List<Category>,
    payees: List<Payee>,
    val today: LocalDate,
) {
    val accounts: List<Account> = accounts
    val accountsById: Map<AccountId, Account> = accounts.associateBy { it.id }
    val categoriesById: Map<CategoryId, Category> = categories.associateBy { it.id }
    val payeesById: Map<PayeeId, Payee> = payees.associateBy { it.id }
}

/** Pure mapping of the statement, the app's operations and the user's choices to the models of the screens. */
internal object ReconcileUiMapper {

    fun chips(accounts: List<Account>): List<AccountChipUi> = accounts
        .filter { !it.archived && it.type.hasBankStatement() }
        .map { AccountChipUi(it.id, it.name, it.type.iconName()) }

    fun file(file: FileState, accountCurrency: CurrencyCode?): FileUi = when (file) {
        FileState.Empty -> FileUi.Empty
        FileState.Loading -> FileUi.Loading
        is FileState.Failed -> when (file.error) {
            FileError.NoTable -> FileUi.Error(ReconcileTexts.ERROR_NO_TABLE_TITLE, ReconcileTexts.ERROR_NO_TABLE_TEXT)
            FileError.Unreadable -> FileUi.Error(ReconcileTexts.ERROR_UNREADABLE_TITLE, ReconcileTexts.ERROR_UNREADABLE_TEXT)
        }
        is FileState.Loaded -> {
            val statement = file.statement
            if (accountCurrency != null && accountCurrency != statement.currency) {
                FileUi.Error(ReconcileTexts.errorCurrency(statement.currency.value, accountCurrency.value), null)
            } else {
                FileUi.Loaded(
                    fileName = statement.fileName,
                    subtitle = ReconcileTexts.cardAndCount(statement.cardLast4, statement.rows.size),
                    lines = listOf(
                        FileLine(ReconcileTexts.PERIOD, periodText(statement.period, withYear = true), FileLineKind.Text),
                        FileLine(ReconcileTexts.OPENING, formatAmount(statement.opening, AmountSign.Auto), FileLineKind.Amount),
                        FileLine(ReconcileTexts.INFLOW, formatAmount(statement.inflow, AmountSign.Plus), FileLineKind.Income),
                        FileLine(ReconcileTexts.OUTFLOW, formatAmount(statement.outflow, AmountSign.Minus), FileLineKind.Amount),
                        FileLine(ReconcileTexts.CLOSING, formatAmount(statement.closing, AmountSign.Auto), FileLineKind.Amount),
                    ),
                )
            }
        }
    }

    /** `1 – 30 ноября` or `28 октября – 30 ноября`; [withYear] appends the year of the end. */
    fun periodText(period: ClosedRange<LocalDate>, withYear: Boolean): String {
        val from = period.start
        val to = period.endInclusive
        val sameMonth = from.year == to.year && from.month == to.month
        val years = from.year != to.year
        val head = when {
            sameMonth -> "${from.day} – ${RuDates.dayMonth(to)}"
            years -> "${RuDates.dayMonth(from)} ${from.year} – ${RuDates.dayMonth(to)}"
            else -> "${RuDates.dayMonth(from)} – ${RuDates.dayMonth(to)}"
        }
        return if (withYear) "$head ${to.year}" else head
    }

    fun result(
        statement: Statement,
        account: Account,
        reconciliation: Reconciliation,
        appBalance: Money?,
        lookups: ReconcileLookups,
        tab: ReconcileTab,
        showAllMatched: Boolean,
    ): ResultUi {
        val currency = account.currency
        val ctx = Context(account, lookups)
        val missingApp = reconciliation.missingInApp
        val missingStatement = reconciliation.missingInStatement
        val matched = reconciliation.matched
        val matchedRows = matched.map { pair ->
            val parts = listOfNotNull(
                ctx.date(pair.operation.date),
                ctx.place(pair.operation),
                pair.row.takeIf { it.postingDate != it.operationDate }?.let { ReconcileTexts.posted(ctx.date(it.postingDate)) },
                fxLine(pair.row),
            )
            ctx.operation(pair.operation, parts.joinToString(" · "))
        }
        val pending = matched.filter { !it.operation.reconciled }.mapTo(mutableSetOf()) { it.operation.id }
        val shown = if (showAllMatched) matchedRows else matchedRows.take(MATCHED_PREVIEW)
        return ResultUi(
            toolbarSubtitle = "${account.name} · ${periodText(statement.period, withYear = false)}",
            summary = summary(statement, currency, appBalance, ctx),
            tabLabels = listOf(
                ReconcileTexts.tabMissingApp(missingApp.size),
                ReconcileTexts.tabMissingStatement(missingStatement.size),
                ReconcileTexts.tabMatched(matched.size),
            ),
            tab = tab,
            missingApp = MissingAppTab(
                header = ReconcileTexts.MISSING_APP_HEADER + " · " + formatAmount(reconciliation.missingInAppTotal, AmountSign.Explicit),
                rows = missingApp.map { missingAppRow(it, ctx) },
            ),
            missingStatement = MissingStatementTab(
                header = ReconcileTexts.MISSING_STATEMENT_HEADER + " · " +
                    formatAmount(reconciliation.missingInStatementTotal, AmountSign.Explicit),
                rows = missingStatement.map { item -> ctx.operation(item.operation, missingStatementSubtitle(item, ctx)) },
            ),
            matched = MatchedTab(
                header = ReconcileTexts.MATCHED_HEADER +
                    if (matched.isNotEmpty() && pending.isEmpty()) ReconcileTexts.MATCHED_MARKED else "",
                rows = shown,
                hiddenCount = matchedRows.size - shown.size,
                pendingIds = pending,
            ),
        )
    }

    fun missingAppSheet(
        missing: MissingRow,
        statement: Statement,
        account: Account,
        lookups: ReconcileLookups,
    ): SheetUi.MissingApp {
        val ctx = Context(account, lookups)
        val row = missing.row
        val magnitude = Money(abs(row.amount.amountMinor), row.amount.currency)
        val candidate = missing.suggestion?.let { ctx.operation(it, "${ctx.date(it.date)} · ${account.name}") }
        return SheetUi.MissingApp(
            index = row.index,
            name = row.displayName,
            total = formatAmount(row.amount, AmountSign.Explicit),
            dateText = ctx.date(row.operationDate),
            dateNote = row.takeIf { it.postingDate != it.operationDate }?.let { ReconcileTexts.posted(ctx.date(it.postingDate)) },
            amountText = formatAmount(row.original ?: magnitude, AmountSign.None),
            details = listOfNotNull(
                statement.cardLast4?.let { "карта ····$it" },
                row.displayDetails.ifEmpty { null },
            ).joinToString(" · "),
            candidate = candidate,
            linkText = candidate?.let { ReconcileTexts.linkAndFix(formatAmount(magnitude, AmountSign.None)) },
        )
    }

    fun missingStatementSheet(
        missing: MissingOperation,
        account: Account,
        lookups: ReconcileLookups,
    ): SheetUi.MissingStatement {
        val ctx = Context(account, lookups)
        val operation = missing.operation
        val subtitle = listOfNotNull(ctx.date(operation.date), ctx.place(operation), account.name).joinToString(" · ")
        val notes = listOfNotNull(
            missing.suggestedRow?.let {
                ReconcileTexts.noteSimilarRow(it.displayName, formatAmount(it.amount, AmountSign.Explicit), ctx.date(it.operationDate))
            },
            ReconcileTexts.NOTE_END_OF_PERIOD.takeIf { missing.endOfPeriod },
        )
        return SheetUi.MissingStatement(ctx.operation(operation, subtitle), notes, moveTargets(operation, account, lookups))
    }

    /** Where the side of [account] may go: live accounts of its currency, not the other side of a transfer. */
    fun moveTargets(operation: Operation, account: Account, lookups: ReconcileLookups): List<AccountChipUi> {
        val otherSide = (operation.details as? OperationDetails.Transfer)?.let {
            if (it.fromAccountId == account.id) it.toAccountId else it.fromAccountId
        }
        return lookups.accounts
            .filter { !it.archived && it.id != account.id && it.id != otherSide && it.currency == account.currency }
            .map { AccountChipUi(it.id, it.name, it.type.iconName()) }
    }

    fun summary(statement: Statement, currency: CurrencyCode, appBalance: Money?, ctx: Context): SummaryUi {
        val app = appBalance ?: Money(0, currency)
        val difference = statement.closing.amountMinor - app.amountMinor
        val date = ctx.date(statement.period.endInclusive)
        val magnitude = formatAmount(Money(abs(difference), currency), AmountSign.None)
        val balanced = difference == 0L
        return SummaryUi(
            statementLabel = ReconcileTexts.statementBalance(date),
            statementAmount = formatAmount(statement.closing, AmountSign.Auto),
            appLabel = ReconcileTexts.appBalance(date),
            appAmount = formatAmount(app, AmountSign.Auto),
            differenceLabel = if (balanced) ReconcileTexts.BALANCED else ReconcileTexts.DIFFERENCE,
            differenceAmount = magnitude,
            balanced = balanced,
            caption = if (balanced) {
                null
            } else {
                val direction = if (difference > 0) ReconcileTexts.moreInStatement(magnitude) else ReconcileTexts.moreInApp(magnitude)
                "$direction. ${ReconcileTexts.DIFFERENCE_HINT}"
            },
        )
    }

    private fun missingAppRow(missing: MissingRow, ctx: Context): MissingAppRowUi {
        val row = missing.row
        val subtitle = when {
            row.isBankFee -> "${ctx.date(row.operationDate)} · ${ReconcileTexts.BANK_FEE}"
            row.postingDate != row.operationDate ->
                "${ctx.date(row.operationDate)} · ${ReconcileTexts.posted(ctx.date(row.postingDate))}"
            else -> ctx.date(row.operationDate)
        }
        return MissingAppRowUi(
            index = row.index,
            title = row.displayName,
            subtitle = subtitle,
            amount = formatAmount(row.amount, AmountSign.Explicit),
            icon = if (row.isBankFee) "account_balance" else "receipt_long",
            hint = missing.suggestion?.let { operation ->
                val shown = ctx.operation(operation, "")
                ReconcileTexts.similarHint(ctx.categoryName(operation), shown.signedAmount, ctx.date(operation.date))
            },
        )
    }

    private fun missingStatementSubtitle(item: MissingOperation, ctx: Context): String {
        val note = when {
            item.suggestedRow != null -> ReconcileTexts.AMOUNT_DIFFERS
            item.endOfPeriod -> ReconcileTexts.NOT_POSTED_YET
            else -> null
        }
        return listOfNotNull(ctx.date(item.operation.date), ctx.place(item.operation), note).joinToString(" · ")
    }

    fun fxLine(row: StatementRow): String? {
        val original = row.original ?: return null
        val rate = row.rate ?: return null
        return ReconcileTexts.fxLine(formatAmount(original, AmountSign.None), formatRate(rate))
    }

    /** Naming of one account's operations. */
    class Context(val account: Account, val lookups: ReconcileLookups) {
        fun date(date: LocalDate): String = RuDates.dayMonthShort(date, lookups.today)

        fun place(operation: Operation): String? {
            val payeeId = when (val details = operation.details) {
                is OperationDetails.Expense -> details.payeeId
                is OperationDetails.Income -> details.payeeId
                else -> null
            }
            return payeeId?.let { lookups.payeesById[it]?.name }
        }

        fun categoryName(operation: Operation): String {
            val details = operation.details
            return when (details) {
                is OperationDetails.Transfer -> "Перевод"
                is OperationDetails.Debt -> lookups.payeesById[details.counterpartyId]?.name ?: "Долг"
                is OperationDetails.Expense -> categoryNameOf(details.categoryId)
                is OperationDetails.Income -> categoryNameOf(details.categoryId)
            }
        }

        private fun categoryNameOf(id: CategoryId?): String = id?.let { lookups.categoriesById[it]?.name } ?: NO_CATEGORY

        fun operation(operation: Operation, subtitle: String): OperationUi {
            val details = operation.details
            val currency = account.currency
            val signed: Long
            val kind: AmountKind
            val title: String
            val avatar: OperationAvatar
            when (details) {
                is OperationDetails.Expense -> {
                    signed = -details.amountMinor
                    kind = AmountKind.Expense
                    title = categoryTitle(details.categoryId)
                    avatar = categoryAvatar(details.categoryId)
                }
                is OperationDetails.Income -> {
                    signed = details.amountMinor
                    kind = AmountKind.Income
                    title = categoryTitle(details.categoryId)
                    avatar = categoryAvatar(details.categoryId)
                }
                is OperationDetails.Transfer -> {
                    signed = if (details.fromAccountId == account.id) -details.fromAmountMinor else details.toAmountMinor
                    kind = AmountKind.Transfer
                    title = "Перевод"
                    avatar = OperationAvatar.Transfer
                }
                is OperationDetails.Debt -> {
                    val given = details.direction == DebtDirection.GIVEN
                    signed = if (given) -details.amountMinor else details.amountMinor
                    kind = if (given) AmountKind.Expense else AmountKind.Income
                    title = lookups.payeesById[details.counterpartyId]?.name ?: "Долг"
                    avatar = OperationAvatar.Category(MtIcons.DEBT, CategoryColor.Graphite)
                }
            }
            return OperationUi(
                id = operation.id,
                title = title,
                subtitle = subtitle,
                avatar = avatar,
                amount = Money(abs(signed), currency),
                amountKind = kind,
                signedAmount = formatAmount(Money(signed, currency), AmountSign.Explicit),
                reconciled = operation.reconciled,
            )
        }

        private fun categoryTitle(id: CategoryId?): String =
            id?.let { lookups.categoriesById[it] }?.let { categoryPath(it, lookups.categoriesById) } ?: NO_CATEGORY

        private fun categoryAvatar(id: CategoryId?): OperationAvatar {
            val category = id?.let { lookups.categoriesById[it] }
                ?: return OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite)
            return categoryVisualOf(category, lookups.categoriesById).let { OperationAvatar.Category(it.icon, it.color) }
        }
    }
}
