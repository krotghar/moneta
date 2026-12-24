package app.moneta.connector

import app.moneta.connector.tool.REQUEST_ID
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectorToolsTest {
    @Test
    fun `WHEN the tools are collected EXPECT unique names`() {
        // Prepare
        val expected = connectorTools.map { it.definition.name }.distinct()

        // Do
        val actual = connectorTools.map { it.definition.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tools are collected EXPECT every one annotated according to what it does`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        val actual = connectorTools.filterNot { tool ->
            val annotations = tool.definition.annotations ?: return@filterNot false
            annotations.openWorldHint == false && annotations.readOnlyHint == !tool.writes &&
                (!tool.writes || annotations.destructiveHint != null && REQUEST_ID in tool.definition.inputSchema.required.orEmpty())
        }.map { it.definition.name }

        // Check
        assertEquals(expected, actual)
    }
}
