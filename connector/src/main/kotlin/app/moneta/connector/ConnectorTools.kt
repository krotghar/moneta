package app.moneta.connector

import app.moneta.connector.accounts.accountTools
import app.moneta.connector.analytics.analyticsTools
import app.moneta.connector.budget.budgetTools
import app.moneta.connector.categories.categoryListTools
import app.moneta.connector.categories.categoryTools
import app.moneta.connector.goals.goalTools
import app.moneta.connector.operations.operationTools
import app.moneta.connector.recurring.recurringTools
import app.moneta.connector.tool.ConnectorTool
import io.modelcontextprotocol.kotlin.sdk.types.Tool

/** Все инструменты `/mcp`. Каждый пакет ведёт свой список; здесь только сложение. */
internal val connectorTools: List<ConnectorTool> =
    accountTools + categoryListTools + operationTools + budgetTools + categoryTools + goalTools + recurringTools + analyticsTools

/** Как инструмент видит [principal]: отличается только пометка пишущих, см. [ConnectorPrincipal.confirmWrites]. */
internal fun ConnectorTool.definitionFor(principal: ConnectorPrincipal): Tool =
    if (writes && principal.confirmWrites) {
        definition.copy(annotations = definition.annotations?.copy(destructiveHint = true))
    } else {
        definition
    }
