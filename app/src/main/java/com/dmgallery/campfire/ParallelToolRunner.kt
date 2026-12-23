package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ToolCall
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Executes multiple LiteRT-LM tool calls emitted in a single model turn concurrently on
 * [Dispatchers.IO], bypassing LiteRT-LM 0.21.0's sequential automatic tool loop.
 *
 * When a [Conversation] is created with `automaticToolCalling = false`, the model emits
 * `chunk.toolCalls` and pauses. [sendMessageWithParallelTools] runs the entire batch in
 * parallel, preserves result order, and sends a single `Role.TOOL` [Message] back to continue
 * generation.
 */
object ParallelToolRunner {

    const val DEFAULT_MAX_TOOL_ROUNDS = 6

    /**
     * Executes [calls] concurrently on [Dispatchers.IO], returning results in the exact
     * same order as [calls].
     */
    suspend fun <T, R> executeBatchParallel(
        calls: List<T>,
        executor: suspend (T) -> R
    ): List<R> = coroutineScope {
        calls.map { call ->
            async(Dispatchers.IO) {
                executor(call)
            }
        }.awaitAll()
    }

    /**
     * Streams a turn against [conv], dispatching any tool-call batches emitted by the model
     * concurrently via [executeBatchParallel] until the model finishes without tool calls or
     * [maxRounds] tool rounds have been executed.
     */
    suspend fun sendMessageWithParallelTools(
        conv: Conversation,
        initialMessage: Message,
        maxRounds: Int = DEFAULT_MAX_TOOL_ROUNDS,
        onToolBatchStart: (List<ToolCall>) -> Unit = {},
        onToolBatchDone: (List<ToolCall>) -> Unit = {},
        onChunk: suspend (Message) -> Unit
    ) {
        var currentMessage: Message = initialMessage
        var round = 0

        while (true) {
            val roundToolCalls = mutableListOf<ToolCall>()

            conv.sendMessageStream(currentMessage).collect { chunk ->
                if (chunk.toolCalls.isNotEmpty()) {
                    roundToolCalls.addAll(chunk.toolCalls)
                }
                onChunk(chunk)
            }

            if (roundToolCalls.isEmpty() || round >= maxRounds) {
                break
            }

            onToolBatchStart(roundToolCalls)
            val responses = try {
                executeBatchParallel(roundToolCalls) { call ->
                    val resultObj: Any = try {
                        conv.toolManager.execute(call.name, mapToJsonObject(call.arguments))
                    } catch (t: Throwable) {
                        mapOf("error" to (t.message ?: t::class.java.simpleName))
                    }
                    Content.ToolResponse(call.name, resultObj)
                }
            } finally {
                onToolBatchDone(roundToolCalls)
            }

            currentMessage = Message.tool(Contents.of(responses))
            round++
        }
    }

    internal fun mapToJsonObject(map: Map<String, Any?>): JsonObject = JsonObject().apply {
        for ((key, value) in map) {
            add(key, valueToJsonElement(value))
        }
    }

    private fun valueToJsonElement(value: Any?): JsonElement = when (value) {
        null -> JsonNull.INSTANCE
        is JsonElement -> value
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        is Char -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject().apply {
            for ((k, v) in value) {
                if (k != null) add(k.toString(), valueToJsonElement(v))
            }
        }
        is Iterable<*> -> JsonArray().apply {
            for (item in value) {
                add(valueToJsonElement(item))
            }
        }
        is Array<*> -> JsonArray().apply {
            for (item in value) {
                add(valueToJsonElement(item))
            }
        }
        else -> JsonPrimitive(value.toString())
    }
}
