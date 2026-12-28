package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.toDb
import app.moneta.core.database.internal.toDbDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.account.countsInSavingsByDefault
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.repository.AccountRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import app.moneta.core.database.Account as AccountRow

internal class SqlAccountRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : AccountRepository {
    private val queries get() = database.accountQueries

    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows ->
            rows.map { it.toAlive() }.filter { includeArchived || !it.archived }.sortedByName { it.name }
        }
            // The query depends on operations too: most of their writes leave the accounts as they were.
            .distinctUntilChanged()

    override fun observeAccount(id: AccountId): Flow<Account?> =
        queries.selectById(id.value.toString()).asFlow().mapToOneOrNull(dispatcher).map { it?.toAlive() }.distinctUntilChanged()

    override fun observeBalances(asOf: LocalDate?): Flow<List<AccountBalance>> =
        queries.accountBalances(asOf?.toDbDate()) { id, currency, balance ->
            AccountBalance(AccountId(id.toUuid()), Money(balance, CurrencyCode(currency)))
        }.asFlow().mapToList(dispatcher)

    override suspend fun create(input: AccountInput, externalRef: ExternalRef?): AccountId {
        val id = idGenerator.newId()
        writer.write {
            val terms = input.loanTerms
            queries.insert(
                AccountRow(
                    id = id.toString(),
                    name = input.name,
                    type = input.type.name,
                    currency = input.currency.value,
                    in_budget = input.inBudget.toDb(),
                    archived = input.archived.toDb(),
                    start_balance = input.startBalanceMinor,
                    start_date = input.startDate.toDbDate(),
                    terms_interest_rate = terms?.interestRatePercent?.scaled,
                    terms_start_date = terms.termsStartDate(),
                    terms_period_count = terms?.periodCount?.toLong(),
                    terms_period_unit = terms?.periodUnit?.name,
                    terms_capitalization = terms.capitalizationDb(),
                    terms_payoff_step = terms?.payoffStep?.toLong(),
                    terms_payoff_unit = terms?.payoffUnit?.name,
                    external_source = externalRef?.source?.name,
                    external_id = externalRef?.id,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                    rate_bank = null,
                    payment_system = null,
                    count_in_savings = input.type.countsInSavingsByDefault().toDb(),
                    goal_amount = null,
                    goal_date = null,
                    loan_amount = null,
                    loan_payment_kind = null,
                    loan_payment = null,
                ),
            )
            logChange(EntityType.ACCOUNT, id.toString(), ChangeType.CREATE)
        }
        return AccountId(id)
    }

    override suspend fun update(id: AccountId, input: AccountInput) {
        val key = id.value.toString()
        writer.write {
            val current = database.requireAccount(key)
            if (current.currency != input.currency.value && queries.countLiveReferences(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Currency of account $key cannot change: it has live operations")
            }
            val terms = input.loanTerms
            queries.update(
                name = input.name,
                type = input.type.name,
                currency = input.currency.value,
                inBudget = input.inBudget.toDb(),
                archived = input.archived.toDb(),
                startBalance = input.startBalanceMinor,
                startDate = input.startDate.toDbDate(),
                termsInterestRate = terms?.interestRatePercent?.scaled,
                termsStartDate = terms.termsStartDate(),
                termsPeriodCount = terms?.periodCount?.toLong(),
                termsPeriodUnit = terms?.periodUnit?.name,
                termsCapitalization = terms.capitalizationDb(),
                termsPayoffStep = terms?.payoffStep?.toLong(),
                termsPayoffUnit = terms?.payoffUnit?.name,
                updatedAt = now,
                id = key,
            )
            logChange(EntityType.ACCOUNT, key, ChangeType.UPDATE)
        }
    }

    override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?) {
        val key = id.value.toString()
        writer.write {
            database.requireAccount(key)
            queries.updateRateSettings(rateBank?.name, paymentSystem?.name, now, key)
            logChange(EntityType.ACCOUNT, key, ChangeType.UPDATE)
        }
    }

    override suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean) {
        val key = id.value.toString()
        writer.write {
            database.requireAccount(key)
            queries.updateCountInSavings(countInSavings.toDb(), now, key)
            logChange(EntityType.ACCOUNT, key, ChangeType.UPDATE)
        }
    }

    override suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?) {
        val key = id.value.toString()
        writer.write {
            database.requireAccount(key)
            queries.updatePlanning(
                goalAmount = goal?.amountMinor,
                goalDate = goal?.date?.toDbDate(),
                loanAmount = loanPlan?.principalMinor,
                loanPaymentKind = loanPlan?.kind?.name,
                loanPayment = loanPlan?.manualPaymentMinor,
                updatedAt = now,
                id = key,
            )
            logChange(EntityType.ACCOUNT, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: AccountId) {
        val key = id.value.toString()
        writer.write {
            database.requireAccount(key)
            if (queries.countLiveReferences(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Account $key is referenced by live operations")
            }
            queries.softDelete(now, now, key)
            logChange(EntityType.ACCOUNT, key, ChangeType.DELETE)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Account? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }

    private fun AccountRow.toAlive(): Account = copy(deleted_at = null).toDomain()
}
