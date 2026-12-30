package app.moneta.feature.budget.state

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum

/** «Расход» of the month over [envelopes], refunds taken off; below zero when more came back than was spent. */
internal fun monthSpent(envelopes: List<EnvelopeUi>, currency: CurrencyCode): Money =
    -envelopes.map { it.activity.total }.sum(currency)
