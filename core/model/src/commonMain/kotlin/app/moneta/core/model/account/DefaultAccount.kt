package app.moneta.core.model.account

/** Which account a new operation starts from (6.10). */
object DefaultAccount {
    private val byName = compareBy<Account>({ it.name.lowercase() }, { it.name })

    /** The [chosen] account if it is not archived, else the first budget account in the order of «Счета», else the first one. */
    fun of(accounts: List<Account>, chosen: AccountId?): Account? {
        val active = accounts.filter { !it.archived }.sortedWith(byName)
        return active.firstOrNull { it.id == chosen }
            ?: active.firstOrNull { it.inBudget }
            ?: active.firstOrNull()
    }
}
