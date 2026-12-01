package app.moneytracker.feature.categories.logic

import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal val meta = RecordMeta(Instant.fromEpochSeconds(1_000), Instant.fromEpochSeconds(1_000), null, AuthorId(Uuid.fromLongs(0, 99)))

internal val foodId = CategoryId(Uuid.fromLongs(1, 1))
internal val cafeId = CategoryId(Uuid.fromLongs(1, 2))
internal val transportId = CategoryId(Uuid.fromLongs(1, 3))
internal val salaryId = CategoryId(Uuid.fromLongs(1, 4))
internal val giftId = CategoryId(Uuid.fromLongs(1, 5))
internal val oldId = CategoryId(Uuid.fromLongs(1, 6))

internal val food = Category(foodId, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta)
internal val cafe = Category(cafeId, foodId, "Cafe", CategoryKind.EXPENSE, false, false, null, null, null, meta)
internal val transport = Category(transportId, null, "Transport", CategoryKind.EXPENSE, false, false, null, null, null, meta)
internal val salary = Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta)
internal val gift = Category(giftId, null, "Gift", CategoryKind.BOTH, false, false, null, null, null, meta)
internal val oldCategory = Category(oldId, null, "Old", CategoryKind.EXPENSE, true, false, null, null, null, meta)
internal val systemCategory = Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.BOTH, false, true, null, null, null, meta)

private val accountId = AccountId(Uuid.fromLongs(3, 1))
private val day = LocalDate(2026, 11, 1)

internal val cafeExpenseOne = Operation(
    OperationId(Uuid.fromLongs(4, 1)), day, OperationDetails.Expense(accountId, 10, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
internal val cafeExpenseTwo = Operation(
    OperationId(Uuid.fromLongs(4, 2)), day, OperationDetails.Expense(accountId, 10, cafeId, null),
    null, emptySet(), null, null, null, meta,
)
internal val foodExpense = Operation(
    OperationId(Uuid.fromLongs(4, 3)), day, OperationDetails.Expense(accountId, 10, foodId, null),
    null, emptySet(), null, null, null, meta,
)
internal val transportTransfer = Operation(
    OperationId(Uuid.fromLongs(4, 4)), day,
    OperationDetails.Transfer(accountId, 10, AccountId(Uuid.fromLongs(3, 2)), 10, transportId),
    null, emptySet(), null, null, null, meta,
)
internal val oldExpense = Operation(
    OperationId(Uuid.fromLongs(4, 5)), day, OperationDetails.Expense(accountId, 10, oldId, null),
    null, emptySet(), null, null, null, meta,
)
