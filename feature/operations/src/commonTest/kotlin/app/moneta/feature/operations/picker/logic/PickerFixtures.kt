package app.moneta.feature.operations.picker.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal val metaEarly = RecordMeta(Instant.fromEpochSeconds(1_000), Instant.fromEpochSeconds(1_000), null, AuthorId(Uuid.fromLongs(0, 99)))
internal val metaLate = RecordMeta(Instant.fromEpochSeconds(2_000), Instant.fromEpochSeconds(2_000), null, AuthorId(Uuid.fromLongs(0, 99)))

internal val foodId = CategoryId(Uuid.fromLongs(1, 1))
internal val cafeId = CategoryId(Uuid.fromLongs(1, 2))
internal val marketId = CategoryId(Uuid.fromLongs(1, 3))
internal val transportId = CategoryId(Uuid.fromLongs(1, 4))
internal val salaryId = CategoryId(Uuid.fromLongs(1, 5))
internal val giftId = CategoryId(Uuid.fromLongs(1, 6))
internal val oldId = CategoryId(Uuid.fromLongs(1, 7))

internal val food = Category(foodId, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, metaEarly)
internal val cafe = Category(cafeId, foodId, "Cafe", CategoryKind.EXPENSE, false, false, null, null, null, metaEarly)
internal val market = Category(marketId, foodId, "market", CategoryKind.EXPENSE, false, false, null, null, null, metaEarly)
internal val transport = Category(transportId, null, "Transport", CategoryKind.EXPENSE, false, false, null, null, null, metaEarly)
internal val salary = Category(salaryId, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, metaEarly)
internal val gift = Category(giftId, null, "Gift", CategoryKind.BOTH, false, false, null, null, null, metaEarly)
internal val oldCategory = Category(oldId, null, "Old", CategoryKind.EXPENSE, true, false, null, null, null, metaEarly)
internal val systemCategory = Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.BOTH, false, true, null, null, null, metaEarly)

internal val pizzaId = PayeeId(Uuid.fromLongs(2, 1))
internal val bakeryId = PayeeId(Uuid.fromLongs(2, 2))
internal val zedId = PayeeId(Uuid.fromLongs(2, 3))
internal val pizza = Payee(pizzaId, "Pizza", null, metaEarly)
internal val bakery = Payee(bakeryId, "bakery", null, metaEarly)
internal val zed = Payee(zedId, "Zed", null, metaEarly)

internal val accountId = AccountId(Uuid.fromLongs(3, 1))
internal val today = LocalDate(2026, 11, 30)

internal val pizzaCafeExpense = Operation(
    OperationId(Uuid.fromLongs(4, 1)), LocalDate(2026, 11, 10),
    OperationDetails.Expense(accountId, 100, cafeId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val pizzaTransportExpenseOlder = Operation(
    OperationId(Uuid.fromLongs(4, 2)), LocalDate(2026, 11, 1),
    OperationDetails.Expense(accountId, 100, transportId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val pizzaSalaryIncomeNewest = Operation(
    OperationId(Uuid.fromLongs(4, 3)), LocalDate(2026, 11, 20),
    OperationDetails.Income(accountId, 100, salaryId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val pizzaGiftIncome = Operation(
    OperationId(Uuid.fromLongs(4, 4)), LocalDate(2026, 11, 20),
    OperationDetails.Income(accountId, 100, giftId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val bakeryExpenseNoCategory = Operation(
    OperationId(Uuid.fromLongs(4, 5)), LocalDate(2026, 11, 29),
    OperationDetails.Expense(accountId, 100, null, bakeryId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val bakeryCafeExpense = Operation(
    OperationId(Uuid.fromLongs(4, 8)), LocalDate(2026, 11, 5),
    OperationDetails.Expense(accountId, 100, cafeId, bakeryId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val pizzaCafeExpenseSecond = Operation(
    OperationId(Uuid.fromLongs(4, 9)), LocalDate(2026, 11, 6),
    OperationDetails.Expense(accountId, 100, cafeId, pizzaId),
    null, emptySet(), null, null, null, metaEarly,
)
internal val bakeryTransportExpenses = List(3) {
    Operation(
        OperationId(Uuid.fromLongs(4, 10L + it)), LocalDate(2026, 11, 7 + it),
        OperationDetails.Expense(accountId, 100, transportId, bakeryId),
        null, emptySet(), null, null, null, metaEarly,
    )
}

internal val holidayTagId = TagId(Uuid.fromLongs(5, 1))
internal val workTagId = TagId(Uuid.fromLongs(5, 2))
internal val hiddenTagId = TagId(Uuid.fromLongs(5, 3))
internal val holidayTag = Tag(holidayTagId, "holiday", false, null, metaEarly)
internal val workTag = Tag(workTagId, "Work", false, null, metaEarly)
internal val hiddenTag = Tag(hiddenTagId, "Hidden", true, null, metaEarly)
internal val taggedTwice = Operation(
    OperationId(Uuid.fromLongs(4, 6)), LocalDate(2026, 11, 2),
    OperationDetails.Expense(accountId, 100, null, null),
    null, setOf(holidayTagId, workTagId), null, null, null, metaEarly,
)
internal val taggedOnce = Operation(
    OperationId(Uuid.fromLongs(4, 7)), LocalDate(2026, 11, 3),
    OperationDetails.Expense(accountId, 100, null, null),
    null, setOf(holidayTagId), null, null, null, metaEarly,
)
