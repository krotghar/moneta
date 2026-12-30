package app.moneta.feature.accounts.schedule

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.plan.LoanSchedule
import app.moneta.core.model.account.plan.nextIndex
import app.moneta.core.model.account.plan.schedule
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.card.CardPlanMapper
import app.moneta.feature.accounts.card.LoanRowState
import app.moneta.feature.accounts.logic.approx
import app.moneta.feature.accounts.logic.approxPlain
import app.moneta.feature.accounts.logic.loanPlanOf
import kotlinx.datetime.LocalDate

data class LoanFullRowUi(
    val date: String,
    val payment: String,
    val interest: String,
    val principal: String,
    val remaining: String,
    val state: LoanRowState,
)

/** The payments still ahead: [payment] is the nearest one, [left] counts it too; [even] — all of them but the last are equal. */
data class LoanAheadUi(val payment: Money, val day: Int, val left: Int, val even: Boolean)

/** [rows] are the whole schedule, [firstVisible] the row to scroll to; without rows [note] says why. */
data class LoanScheduleUi(
    val title: String,
    val summary: String,
    val rows: List<LoanFullRowUi>,
    val firstVisible: Int,
    val note: String?,
    /** `null` when everything is paid or there is no schedule. */
    val ahead: LoanAheadUi? = null,
)

internal object LoanScheduleMapper {
    private const val ROWS_BEFORE_NEXT = 2

    fun map(account: Account, today: LocalDate): LoanScheduleUi {
        val title = "${account.name} · график платежей"
        val terms = account.loanTerms
        val plan = loanPlanOf(account)
        if (terms == null) return LoanScheduleUi(title, "справочно", emptyList(), 0, CardPlanMapper.NO_TERM_NOTE)
        if (plan == null) return LoanScheduleUi(title, "справочно", emptyList(), 0, CardPlanMapper.NO_PLAN_NOTE)
        val kind = when {
            plan.kind == LoanPaymentKind.DIFFERENTIATED && plan.manualPaymentMinor != null -> "платёж вручную"
            plan.kind == LoanPaymentKind.DIFFERENTIATED -> "дифференцированный"
            else -> "аннуитет"
        }
        val rate = terms.interestRatePercent.toPlainString().replace('.', ',')
        val summary = "$rate\u00A0% · $kind · справочно"
        return when (val built = schedule(terms, plan)) {
            LoanSchedule.NoTerm -> LoanScheduleUi(title, summary, emptyList(), 0, CardPlanMapper.NO_TERM_NOTE)
            LoanSchedule.PaymentBelowInterest -> LoanScheduleUi(title, summary, emptyList(), 0, CardPlanMapper.BELOW_INTEREST_NOTE)
            is LoanSchedule.Rows -> {
                val next = built.rows.nextIndex(today)
                val rows = built.rows.mapIndexed { index, row ->
                    LoanFullRowUi(
                        date = "${RuDates.dayMonthShort(row.date)} ${row.date.year}",
                        payment = approxPlain(row.paymentMinor, account.currency),
                        interest = approxPlain(row.interestMinor, account.currency),
                        principal = approxPlain(row.principalMinor, account.currency),
                        remaining = approxPlain(row.remainingMinor, account.currency),
                        state = when {
                            next == null || index < next -> LoanRowState.Paid
                            index == next -> LoanRowState.Next
                            else -> LoanRowState.Future
                        },
                    )
                }
                LoanScheduleUi(title, summary, rows, maxOf(0, (next ?: rows.size) - ROWS_BEFORE_NEXT), null, ahead = next?.let { index ->
                    LoanAheadUi(
                        payment = approx(built.rows[index].paymentMinor, account.currency),
                        day = terms.startDate.day,
                        left = built.rows.size - index,
                        even = plan.kind == LoanPaymentKind.ANNUITY || plan.manualPaymentMinor != null,
                    )
                })
            }
        }
    }
}
