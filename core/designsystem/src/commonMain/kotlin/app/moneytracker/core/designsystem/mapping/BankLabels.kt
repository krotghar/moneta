package app.moneytracker.core.designsystem.mapping

import app.moneytracker.core.model.rate.Bank

/** Banks of the account form's «Банк для курса» sheet, in the order of the canvas. */
val FORM_BANKS: List<Bank> = listOf(Bank.ARDSHINBANK, Bank.IDBANK, Bank.ACBA)

fun bankName(bank: Bank): String = when (bank) {
    Bank.ACBA -> "ACBA"
    Bank.AMERIABANK -> "Америабанк"
    Bank.ARARATBANK -> "Араратбанк"
    Bank.ARDSHINBANK -> "Ардшинбанк"
    Bank.ARMSWISSBANK -> "Армсвисбанк"
    Bank.ARTSAKHBANK -> "Арцахбанк"
    Bank.BIBLOS -> "Библос Банк Армения"
    Bank.CONVERSE -> "Конверс Банк"
    Bank.EVOCABANK -> "Эвокабанк"
    Bank.FAST_BANK -> "Фаст Банк"
    Bank.HAYBUSINESSBANK -> "Айбизнесбанк"
    Bank.ARMECONOMBANK -> "Армэкономбанк"
    Bank.IDBANK -> "IDBank"
    Bank.INECOBANK -> "Инекобанк"
    Bank.MELLAT -> "Меллат Банк"
    Bank.UNIBANK -> "Юнибанк"
    Bank.VTB_ARMENIA -> "ВТБ (Армения)"
}

fun bankNameGenitive(bank: Bank): String = when (bank) {
    Bank.ACBA -> "ACBA"
    Bank.AMERIABANK -> "Америабанка"
    Bank.ARARATBANK -> "Араратбанка"
    Bank.ARDSHINBANK -> "Ардшинбанка"
    Bank.ARMSWISSBANK -> "Армсвисбанка"
    Bank.ARTSAKHBANK -> "Арцахбанка"
    Bank.BIBLOS -> "Библос Банка Армения"
    Bank.CONVERSE -> "Конверс Банка"
    Bank.EVOCABANK -> "Эвокабанка"
    Bank.FAST_BANK -> "Фаст Банка"
    Bank.HAYBUSINESSBANK -> "Айбизнесбанка"
    Bank.ARMECONOMBANK -> "Армэкономбанка"
    Bank.IDBANK -> "IDBank"
    Bank.INECOBANK -> "Инекобанка"
    Bank.MELLAT -> "Меллат Банка"
    Bank.UNIBANK -> "Юнибанка"
    Bank.VTB_ARMENIA -> "ВТБ (Армения)"
}

/** The bank's rates came from rate.am: every bank except those with a source of their own. */
fun usesRateAm(bank: Bank): Boolean = bank !in setOf(Bank.ARDSHINBANK, Bank.ACBA)

/** Second line of the bank's row in the sheets: which rate and where from. */
fun bankSourceLabel(bank: Bank): String = when (bank) {
    Bank.ARDSHINBANK -> "безналичный курс · с сайта банка"
    Bank.ACBA -> "карточный курс · с сайта банка"
    else -> "карточный курс · rate.am"
}
