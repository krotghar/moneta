package app.moneta.connector.analytics

import app.moneta.connector.tool.ConnectorTool

/** Отчёты, долги и курсы (A5). */
internal val analyticsTools: List<ConnectorTool> = listOf(getReport, listDebts, getRates)
