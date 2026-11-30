package app.moneytracker.feature.operations.feed

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal val AMD = CurrencyCode("AMD")
internal val USD = CurrencyCode("USD")
internal val today = LocalDate(2026, 11, 30)

internal val meta = RecordMeta(
    createdAt = Instant.fromEpochSeconds(0),
    updatedAt = Instant.fromEpochSeconds(0),
    deletedAt = null,
    authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000ff")),
)

internal val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
internal val usdCardId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a2"))
internal val oldAccountId = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a3"))

internal val card = Account(
    id = cardId,
    name = "Карта Ameria",
    type = AccountType.CARD,
    currency = AMD,
    inBudget = true,
    archived = false,
    startBalance = Money(0, AMD),
    startDate = LocalDate(2026, 1, 1),
    loanTerms = null,
    externalRef = null,
    meta = meta,
)
internal val usdCard = card.copy(id = usdCardId, name = "Карта USD", currency = USD, startBalance = Money(0, USD))
internal val oldAccount = card.copy(id = oldAccountId, name = "Старый счёт", archived = true)

internal val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1"))
internal val cafeId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c2"))
internal val taxiId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c3"))
internal val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c4"))

internal val food = Category(foodId, null, "Еда", CategoryKind.EXPENSE, false, false, 0, "restaurant", null, meta)
internal val cafe = Category(cafeId, foodId, "Кафе", CategoryKind.EXPENSE, false, false, 1, "local_cafe", null, meta)
internal val taxi = Category(taxiId, null, "Такси", CategoryKind.EXPENSE, false, false, null, null, null, meta)
internal val salary = Category(salaryId, null, "Зарплата", CategoryKind.INCOME, false, false, 2, "payments", null, meta)

internal val pizzeriaId = PayeeId(Uuid.parse("00000000-0000-0000-0000-0000000000b1"))
internal val pizzeria = Payee(pizzeriaId, "Пиццерия", null, meta)

internal val homeTagId = TagId(Uuid.parse("00000000-0000-0000-0000-0000000000d1"))
internal val tripTagId = TagId(Uuid.parse("00000000-0000-0000-0000-0000000000d2"))
internal val homeTag = Tag(homeTagId, "для дома", false, null, meta)
internal val tripTag = Tag(tripTagId, "Поездка", false, null, meta)

internal val firstOperationId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000001"))
internal val secondOperationId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000002"))
internal val thirdOperationId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000003"))

internal val recurringId = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-0000000000e1"))
