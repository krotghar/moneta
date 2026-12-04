package app.moneta.core.model.account

import app.moneta.core.model.common.DomainException
import kotlin.test.Test
import kotlin.test.assertFailsWith

class AccountPlanningTest {

    @Test
    fun `WHEN goal amount is zero EXPECT invalid input`() {
        // Prepare, Do, Check
        assertFailsWith<DomainException.InvalidInput> { AccountGoal(0, null) }
    }

    @Test
    fun `WHEN goal amount is negative EXPECT invalid input`() {
        // Prepare, Do, Check
        assertFailsWith<DomainException.InvalidInput> { AccountGoal(-1, null) }
    }

    @Test
    fun `WHEN loan amount is zero EXPECT invalid input`() {
        // Prepare, Do, Check
        assertFailsWith<DomainException.InvalidInput> { LoanPlan(0, LoanPaymentKind.ANNUITY, null) }
    }

    @Test
    fun `WHEN manual payment is negative EXPECT invalid input`() {
        // Prepare, Do, Check
        assertFailsWith<DomainException.InvalidInput> { LoanPlan(100, LoanPaymentKind.ANNUITY, -5) }
    }
}
