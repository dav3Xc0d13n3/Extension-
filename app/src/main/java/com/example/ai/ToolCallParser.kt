package com.example.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class ToolCallAccumulator(
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private data class MutableSlot(
        var id: String = "",
        val nameBuilder: StringBuilder = StringBuilder(),
        val argsBuilder: StringBuilder = StringBuilder()
    )

    private val slots = sortedMapOf<Int, MutableSlot>()

    fun applyDelta(delta: StreamToolCallDelta) {
        val slot = slots.getOrPut(delta.index) { MutableSlot() }
        if (!delta.id.isNullOrBlank()) {
            slot.id = delta.id
        }
        delta.function?.name?.let { slot.nameBuilder.append(it) }
        delta.function?.arguments?.let { slot.argsBuilder.append(it) }
    }

    fun applyCompleteToolCalls(toolCalls: List<ToolCallDto>) {
        toolCalls.forEachIndexed { idx, call ->
            val slot = slots.getOrPut(idx) { MutableSlot() }
            slot.id = call.id
            slot.nameBuilder.clear().append(call.function.name)
            slot.argsBuilder.clear().append(call.function.arguments)
        }
    }

    fun build(): List<ParsedToolCall> {
        return slots.entries.map { (index, slot) ->
            val callId = slot.id.ifBlank { "call_$index" }
            val name = slot.nameBuilder.toString().trim()
            val rawArgs = slot.argsBuilder.toString().trim().ifEmpty { "{}" }
            parseToolCall(id = callId, name = name, argumentsJson = rawArgs, json = json)
        }
    }

    companion object {
        fun parseToolCall(
            id: String,
            name: String,
            argumentsJson: String,
            json: Json = Json { ignoreUnknownKeys = true }
        ): ParsedToolCall {
            val normalizedJson = argumentsJson.trim().ifEmpty { "{}" }
            if (name.isBlank()) {
                return ParsedToolCall(
                    id = id,
                    name = name,
                    argumentsJson = normalizedJson,
                    parsedArguments = null,
                    parseError = "Missing tool name"
                )
            }
            return try {
                val element = json.parseToJsonElement(normalizedJson)
                if (element is JsonObject) {
                    ParsedToolCall(
                        id = id,
                        name = name,
                        argumentsJson = normalizedJson,
                        parsedArguments = element,
                        parseError = null
                    )
                } else {
                    ParsedToolCall(
                        id = id,
                        name = name,
                        argumentsJson = normalizedJson,
                        parsedArguments = null,
                        parseError = "Tool arguments must be a JSON object"
                    )
                }
            } catch (e: Exception) {
                ParsedToolCall(
                    id = id,
                    name = name,
                    argumentsJson = normalizedJson,
                    parsedArguments = null,
                    parseError = "Invalid JSON arguments: ${e.message ?: "malformed JSON"}"
                )
            }
        }
    }
}
