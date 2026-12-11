package app.moneta.sync.client

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.HiddenRecurringPatternRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.tag.TagInput
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val dec1 = LocalDate(2026, 12, 1)
private val cardGoal = AccountGoal(900_000, LocalDate(2027, 6, 1))
private val cardLoanPlan = LoanPlan(5_000_000, LoanPaymentKind.DIFFERENTIATED, 120_000)

/** Every synced type survives the owner's upload and the member's clean-slate join unchanged (protocol §4). */
class SyncAllTypesTest {
    private val server = TestServer()
    private val owner = TestClient("owner", System.currentTimeMillis())
    private val member = TestClient("member", System.currentTimeMillis())

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    private suspend fun fillOwner() {
        val card = owner.accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 10_000, dec1, null))
        owner.accounts.updatePlanning(card, cardGoal, cardLoanPlan)
        val dollars = owner.accounts.create(AccountInput("Dollars", AccountType.CASH, USD, false, false, 0, dec1, null))
        val food = owner.categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, 0xFF00FF, "food"))
        val cafe = owner.categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val payee = owner.payees.create("Shop")
        val tagA = owner.tags.create(TagInput("a", false))
        val tagB = owner.tags.create(TagInput("b", true))
        owner.operations.create(
            OperationInput(dec1, OperationDetails.Expense(card, 1_500, cafe, payee, Money(5, USD), app.moneta.core.model.operation.ConversionSource.MANUAL), "with tags", setOf(tagA, tagB)),
        )
        val saving = owner.operations.create(OperationInput(dec1, OperationDetails.Transfer(card, 40_000, dollars, 100, null), null, emptySet()))
        val goals = owner.get<SavingsGoalRepository>()
        val trip = goals.create(dollars, SavingsGoalInput("Trip", 50_000, LocalDate(2027, 6, 1)))
        goals.move(dec1, mapOf(trip to 20))
        goals.link(saving, dec1, trip)
        val deleted = owner.operations.create(OperationInput(dec1, OperationDetails.Expense(card, 10, null, null), "gone", emptySet()))
        owner.operations.delete(deleted)
        val recurring = owner.get<RecurringOperationRepository>()
        val rule = recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 2_000, food, null), "weekly",
                RecurrenceRule(dec1, null, PeriodUnit.WEEK, 1, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
            ),
        )
        recurring.skip(rule, LocalDate(2026, 12, 4))
        recurring.post(rule, LocalDate(2026, 12, 7), OperationInput(LocalDate(2026, 12, 7), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()))
        owner.get<BudgetRepository>().setAllocations(listOf(AllocationChange(food, YearMonth(2026, 12), Money(50_000, AMD))))
        owner.get<ExchangeRateRepository>().upsert(ExchangeRateInput(dec1, USD, AMD, FixedDecimal.parse("390.5"), RateSource.MANUAL))
        owner.get<ExchangeRateRepository>().upsert(ExchangeRateInput(LocalDate(2026, 12, 2), USD, AMD, FixedDecimal.parse("391"), RateSource.CBA))
        val settings = owner.get<SettingsRepository>()
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(YearMonth(2026, 11))
        settings.setLastImportAt(Instant.fromEpochMilliseconds(1_000))
        owner.get<HiddenRecurringPatternRepository>().hide(RecurringPatternKey("netflix|1500"))
        // Goals have no repository yet (3.6): a row as the schema stores it.
        owner.database.syncQueries.insertCategoryGoalRow(
            app.moneta.core.database.Category_goal(
                "00000000-0000-0000-0000-0000000000f1", food.value.toString(), "MONTHLY_AMOUNT", 30_000, "AMD", 202612,
                1_000, 1_000, null, "00000000-0000-0000-0000-0000000000aa",
            ),
        )
    }

    @Test
    fun `WHEN owner uploads every type EXPECT member state equals owner state`() = runBlocking {
        // Prepare
        fillOwner()
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")

        // Do
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")

        // Check
        assertEquals(owner.syncedState(), member.syncedState())
    }

    @Test
    fun `WHEN owner uploads every type EXPECT every type present and nothing rejected`() = runBlocking {
        // Prepare
        fillOwner()

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")

        // Check
        val status = owner.engine.status.value as SyncStatus.Connected
        val expected = Triple(EntityType.entries.toSet(), 0L, 0L)
        val actual = Triple(owner.syncedState().map { it.type }.toSet(), status.rejected, status.pending)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN owner uploads account with goal and loan plan EXPECT member has them`() = runBlocking {
        // Prepare
        fillOwner()
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val expected = cardGoal to cardLoanPlan

        // Do
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        val card = member.accounts.observeAccounts().first().single { it.name == "Card" }
        val actual = card.goal to card.loanPlan

        // Check
        assertEquals(expected, actual)
    }
}
