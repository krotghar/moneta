package app.moneta.connector.tool

import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.serialization.json.JsonObject

/** Один инструмент `/mcp`. Создаётся через [readTool] или [writeTool]. */
internal interface ConnectorTool {
    val definition: Tool
    val writes: Boolean
    suspend fun run(context: ToolContext, args: Args): JsonObject
}

internal const val REQUEST_ID = "request_id"

/** Инструмент чтения: перед [run] реплика подтягивает свежие данные, ничего не отправляется. */
internal fun readTool(
    name: String,
    title: String,
    description: String,
    input: InputBuilder.() -> Unit = {},
    run: suspend ToolContext.(Args) -> JsonObject,
): ConnectorTool = object : ConnectorTool {
    override val definition = tool(
        name, title, description, InputBuilder().apply(input),
        ToolAnnotations(title = title, readOnlyHint = true, openWorldHint = false),
    )
    override val writes = false
    override suspend fun run(context: ToolContext, args: Args): JsonObject = context.run(args)
}

/**
 * Изменяющий инструмент: [run] пишет в локальную базу, успех возвращается только после того, как сервер принял
 * запись. Параметр `request_id` добавляется сам. [destructive] — правка или удаление уже существующего.
 */
internal fun writeTool(
    name: String,
    title: String,
    description: String,
    destructive: Boolean,
    input: InputBuilder.() -> Unit,
    run: suspend WriteContext.(Args) -> JsonObject,
): ConnectorTool = object : ConnectorTool {
    override val definition = tool(
        name, title, description,
        InputBuilder().apply(input).apply {
            text(
                REQUEST_ID,
                "8–64 символа A-Z a-z 0-9 _ -: уникален для каждого действия; при повторе того же действия передай тот же",
                required = true,
            )
        },
        ToolAnnotations(title = title, readOnlyHint = false, destructiveHint = destructive, idempotentHint = true, openWorldHint = false),
    )
    override val writes = true
    override suspend fun run(context: ToolContext, args: Args): JsonObject = (context as WriteContext).run(args)
}

private fun tool(name: String, title: String, description: String, input: InputBuilder, annotations: ToolAnnotations) =
    Tool(name = name, inputSchema = input.build(), description = description, title = title, annotations = annotations)
