package app.moneytracker.core.model.rate

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** Banks of Armenia whose rates the app can load; [rateAmSlug] is the bank's key on rate.am. */
enum class Bank(val rateAmSlug: String) {
    ACBA("acba-bank"),
    AMERIABANK("ameriabank"),
    ARARATBANK("araratbank"),
    ARDSHINBANK("ardshinbank"),
    ARMSWISSBANK("armsvisbank"),
    ARTSAKHBANK("arcakhbank"),
    BIBLOS("biblos-bank-armenia"),
    CONVERSE("konvers-bank"),
    EVOCABANK("evocabank"),
    FAST_BANK("fast-bank"),
    HAYBUSINESSBANK("haybiznesbank"),
    ARMECONOMBANK("hayekonombank"),
    IDBANK("aydi-bank"),
    INECOBANK("inekobank"),
    MELLAT("mellat-bank"),
    UNIBANK("yunibank"),
    VTB_ARMENIA("vtbhayastan-bank"),
}

/** CASH — exchange office; NONCASH — conversion between accounts in the bank; CARD — card operations. */
enum class BankRateType { CASH, NONCASH, CARD }

/**
 * The bank's rate of one day for one unit of [currency] in AMD. Banks publish only the current rate, so the app keeps
 * its own daily snapshots; [fetchedAt] is when the snapshot was taken. A side the bank did not publish, or that failed
 * the sanity check against the official rate, is `null`.
 */
data class BankRate(
    val date: LocalDate,
    val bank: Bank,
    val type: BankRateType,
    val currency: CurrencyCode,
    val buy: FixedDecimal?,
    val sell: FixedDecimal?,
    val fetchedAt: Instant,
)
