import MonetaCompose

/// What «Счета» asks of «Операции».
extension Shell {
    func newDebt(person: String? = nil, kind: String? = nil) { message = "Форма долга ещё не готова" }

    func repeatOperation(_ id: String) { open(AccountsIos(moneta: moneta).repeatOf(operationId: id)) }

    func deleteOperation(_ id: String) { editOperation(id) }

    func openOccurrence(rule: String, date: String) { open(AccountsIos(moneta: moneta).posting(ruleId: rule, date: date)) }

    func postOccurrence(rule: String, date: String) { openOccurrence(rule: rule, date: date) }

    func openRule(_ id: String) { show(.recurring) }

    func newLoanRule(account: String) { show(.recurring) }

    func topUp(account: String, goal: String) { newOperation(.transfer, to: account) }
}
