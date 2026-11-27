package com.example.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ModelsResponse(
    val data: List<ModelInfo> = emptyList()
)

@Serializable
data class ModelInfo(
    val id: String,
    @SerialName("owned_by") val ownedBy: String? = null
)

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessageDto>,
    val tools: List<ToolDefinitionDto>? = null,
    @SerialName("tool_choice") val toolChoice: String? = null,
    val stream: Boolean = true,
    @SerialName("stream_options") val streamOptions: StreamOptionsDto? = null,
    val temperature: Double = 0.2,
    @SerialName("max_tokens") val maxTokens: Int? = null
)

@Serializable
data class StreamOptionsDto(
    @SerialName("include_usage") val includeUsage: Boolean = true
)

@Serializable
data class ChatMessageDto(
    val role: String,
    val content: String? = null,
    val name: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCallDto>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null
)

@Serializable
data class ToolDefinitionDto(
    val type: String = "function",
    val function: FunctionDefinitionDto
)

@Serializable
data class FunctionDefinitionDto(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class ToolCallDto(
    val id: String,
    val type: String = "function",
    val function: FunctionCallDto
)

@Serializable
data class FunctionCallDto(
    val name: String,
    val arguments: String
)

@Serializable
data class ChatStreamChunk(
    val id: String? = null,
    val choices: List<StreamChoice> = emptyList(),
    val usage: UsageDto? = null
)

@Serializable
data class ChatNonStreamResponse(
    val id: String? = null,
    val choices: List<NonStreamChoice> = emptyList(),
    val usage: UsageDto? = null
)

@Serializable
data class NonStreamChoice(
    val index: Int = 0,
    val message: ChatMessageDto? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class StreamChoice(
    val index: Int = 0,
    val delta: StreamDelta = StreamDelta(),
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class StreamDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<StreamToolCallDelta>? = null
)

@Serializable
data class StreamToolCallDelta(
    val index: Int = 0,
    val id: String? = null,
    val type: String? = null,
    val function: StreamFunctionDelta? = null
)

@Serializable
data class StreamFunctionDelta(
    val name: String? = null,
    val arguments: String? = null
)

@Serializable
data class UsageDto(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    @SerialName("total_tokens") val totalTokens: Int = 0
)

@Serializable
data class ApiErrorEnvelope(
    val error: ApiErrorBody? = null,
    val message: String? = null,
    val detail: String? = null
)

@Serializable
data class ApiErrorBody(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null
)

data class ParsedToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val parsedArguments: JsonObject? = null,
    val parseError: String? = null
)

data class ChatCompletionResult(
    val assistantContent: String,
    val toolCalls: List<ParsedToolCall>,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val finishReason: String?
)

sealed class LlmStreamEvent {
    data class ContentDelta(val text: String) : LlmStreamEvent()
    data class ToolCallDelta(
        val index: Int,
        val id: String?,
        val name: String?,
        val argumentsChunk: String
    ) : LlmStreamEvent()
    data class Retrying(
        val attempt: Int,
        val maxRetries: Int,
        val delayMs: Long,
        val reason: String
    ) : LlmStreamEvent()
    data class Completed(val result: ChatCompletionResult) : LlmStreamEvent()
}

sealed class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class UnauthorizedError(message: String) : LlmException(message)
    class RateLimitError(message: String) : LlmException(message)
    class ContextLengthError(message: String) : LlmException(message)
    class TimeoutError(message: String, cause: Throwable? = null) : LlmException(message, cause)
    class NetworkError(message: String, cause: Throwable? = null) : LlmException(message, cause)
    class ApiError(val statusCode: Int, message: String) : LlmException(message)
}
