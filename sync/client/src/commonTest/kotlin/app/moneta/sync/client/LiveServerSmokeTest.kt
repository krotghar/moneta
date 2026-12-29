package app.moneta.sync.client

import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

/**
 * Two devices against a deployed server (`docker compose`): runs only with
 * `-Pmoneta.live.url=http://127.0.0.1:8080 -Pmoneta.live.secret=…`, otherwise does nothing.
 */
class LiveServerSmokeTest {
    private val url = testSetting("moneta.live.url").orEmpty()
    private val secret = testSetting("moneta.live.secret").orEmpty()

    @Test
    fun `WHEN two devices sync through the deployed server EXPECT same operations and later comment`() = runInRealTime {
        if (url.isEmpty()) return@runInRealTime
        TestClient("live-owner", Clock.System.now().toEpochMilliseconds()).use { owner ->
            TestClient("live-member", Clock.System.now().toEpochMilliseconds()).use { member ->
                // Prepare
                val card = owner.accounts.create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 12, 1), null))
                val op = owner.operations.create(OperationInput(LocalDate(2026, 12, 1), OperationDetails.Expense(card, 1_000, null, null), "lunch", emptySet()))
                owner.engine.createFamily(url, secret, "Live", "Owner", "Desktop A")
                member.engine.join(url, owner.engine.createInvite().code, "Member", "Desktop B")

                // Do
                member.advance(1)
                val current = member.operations.observeOperation(op).first()!!
                member.operations.update(op, OperationInput(current.date, current.details, "dinner", current.tagIds))
                member.engine.sync()
                owner.engine.sync()

                // Check
                assertEquals("dinner", owner.operations.observeOperation(op).first()?.comment)
            }
        }
    }
}
