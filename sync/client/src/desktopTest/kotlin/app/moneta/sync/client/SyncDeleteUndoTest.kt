package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val day = LocalDate(2026, 12, 1)

/** Taking back a deletion of several operations after the other device of the family touched some of them. */
class SyncDeleteUndoTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start)
    private val member = TestClient("member", start)

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    private suspend fun family(vararg comments: String): List<OperationId> {
        val account: AccountId = owner.accounts.create(
            AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), inBudget = true, archived = false, startBalanceMinor = 0, startDate = day, loanTerms = null),
        )
        val ids = comments.map { owner.operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, null), it, emptySet())) }
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        return ids
    }

    private suspend fun TestClient.comment(id: OperationId, comment: String) {
        val current = operations.observeOperation(id).first()!!
        operations.update(id, OperationInput(current.date, current.details, comment, current.tagIds))
    }

    private suspend fun TestClient.shown(): Set<String?> = operations.observeOperations().first().mapTo(mutableSetOf()) { it.comment }

    private suspend fun exchange() {
        owner.engine.sync()
        member.engine.sync()
        owner.engine.sync()
        member.engine.sync()
    }

    @Test
    fun `WHEN the family deleted or changed some of the deleted operations EXPECT the undo to bring back the others only`() = runBlocking {
        // Prepare
        val (untouched, deletedByFamily, changedBefore, changedAfter) = family("untouched", "gone", "before", "after")
        member.advance(1)
        member.comment(changedBefore, "family before")
        owner.advance(2)
        val deleted = owner.operations.deleteAll(setOf(untouched, deletedByFamily, changedBefore, changedAfter))
        member.advance(2)
        member.operations.delete(deletedByFamily)
        member.comment(changedAfter, "family after")
        exchange()

        // Do
        val restored = owner.operations.restoreAll(deleted)
        exchange()

        // Check
        val expected = Triple(setOf(untouched), setOf<String?>("untouched"), setOf<String?>("untouched"))
        val actual = Triple(restored, owner.shown(), member.shown())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family posted the payment again while its operation was deleted EXPECT the undo to bring back the others only`() = runBlocking {
        // Prepare
        val (plain) = family("plain")
        val account = owner.accounts.observeAccounts().first().single().id
        fun rent(comment: String) = OperationInput(day, OperationDetails.Expense(account, 5_000, null, null), comment, emptySet())
        val rules = owner.get<RecurringOperationRepository>()
        val rule = rules.create(RecurringOperationInput(rent("rule").details, null, RecurrenceRule(day, day, PeriodUnit.MONTH, 1), null))
        val posted = rules.post(rule, day, rent("ours"))
        exchange()
        owner.advance(1)
        val deleted = owner.operations.deleteAll(setOf(plain, posted))
        exchange()
        member.advance(2)
        member.get<RecurringOperationRepository>().post(rule, day, rent("theirs"))
        exchange()

        // Do
        val restored = owner.operations.restoreAll(deleted)
        exchange()

        // Check
        val comments = setOf<String?>("plain", "theirs")
        val expected = Triple(setOf(plain), comments, comments)
        val actual = Triple(restored, owner.shown(), member.shown())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing was touched EXPECT the undo after a sync to bring everything back on both`() = runBlocking {
        // Prepare
        val ids = family("first", "second")
        owner.advance(1)
        val deleted = owner.operations.deleteAll(ids.toSet())
        exchange()

        // Do
        owner.advance(1)
        val restored = owner.operations.restoreAll(deleted)
        exchange()

        // Check
        val comments = setOf<String?>("first", "second")
        val expected = Triple(ids.toSet(), comments, comments)
        val actual = Triple(restored, owner.shown(), member.shown())
        assertEquals(expected, actual)
    }
}
