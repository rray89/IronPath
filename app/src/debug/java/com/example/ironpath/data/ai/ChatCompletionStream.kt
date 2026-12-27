package com.example.ironpath.data.ai

import com.example.ironpath.domain.planner.PlanningProgress
import com.example.ironpath.domain.planner.RemoteFailureKind
import com.example.ironpath.domain.planner.RemotePlanningTransportResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Collects a streamed chat completion into one plan. The plan is parsed only after the provider
 * reports a normal finish and then ends the stream. Anything less is discarded.
 */
internal suspend fun streamChatCompletion(
    events: Flow<String>,
    onProgress: (PlanningProgress) -> Unit,
): RemotePlanningTransportResult = remotePlanResult {
    onProgress(PlanningProgress.Waiting)
    val completion = ChatCompletionStream()
    // Stopping at the end marker also closes the connection.
    events.firstOrNull { data ->
        val ended = readingResponse { completion.accept(data) }
        if (!ended) onProgress(PlanningProgress.Receiving(completion.completedWorkouts))
        ended
    } ?: throw RemotePlanFailure(RemoteFailureKind.NETWORK)
    readingResponse { completion.toResult() }
}

private class ChatCompletionStream {
    private val content = StringBuilder()
    private val workoutCounter = WorkoutCounter()
    private var finishReason: String? = null
    private var usage: JsonObject? = null

    val completedWorkouts
        get() = workoutCounter.completed

    /** Returns true at the end marker. */
    fun accept(data: String): Boolean {
        if (data == END_MARKER) return true
        val chunk = Json.parseToJsonElement(data).jsonObject
        if (chunk["error"].isPresent()) throw RemotePlanFailure(RemoteFailureKind.SERVICE)
        (chunk["usage"] as? JsonObject)?.let { usage = it }
        val choices = chunk.getValue("choices").jsonArray
        check(choices.size <= 1)
        val choice = choices.firstOrNull()?.jsonObject ?: return false
        (choice["delta"] as? JsonObject)?.let(::append)
        choice["finish_reason"]
            ?.takeIf { it.isPresent() }
            ?.let { finishReason = it.jsonPrimitive.content }
        return false
    }

    fun toResult(): RemotePlanningTransportResult {
        if (finishReason in SERVICE_FINISH_REASONS)
            throw RemotePlanFailure(RemoteFailureKind.SERVICE)
        check(finishReason == "stop")
        return RemotePlanningTransportResult.Success(
            proposal = RemotePlanJsonCodec.parse(content.toString()),
            usage = parseTokenUsage(usage),
        )
    }

    private fun append(delta: JsonObject) {
        check(!delta["refusal"].isPresent())
        check((delta["tool_calls"] as? JsonArray).isNullOrEmpty())
        val text = delta["content"]?.takeIf { it.isPresent() }?.jsonPrimitive ?: return
        check(text.isString)
        check(content.length + text.content.length <= MAX_CONTENT_CHARS)
        content.append(text.content)
        workoutCounter.accept(text.content)
    }

    private fun JsonElement?.isPresent() = this != null && this != JsonNull
}

/**
 * Counts finished workouts in partial plan JSON, which no parser accepts yet. In the plan schema
 * only a workout is an object at the third level: `{"workouts":[{...}]}`.
 */
private class WorkoutCounter {
    var completed = 0
        private set

    private var depth = 0
    private var inString = false
    private var escaped = false

    fun accept(text: String) =
        text.forEach { char ->
            when {
                escaped -> escaped = false
                inString ->
                    when (char) {
                        '\\' -> escaped = true
                        '"' -> inString = false
                    }
                char == '"' -> inString = true
                char == '{' || char == '[' -> depth++
                char == '}' || char == ']' -> {
                    if (char == '}' && depth == WORKOUT_DEPTH) completed++
                    depth--
                }
            }
        }
}

private const val END_MARKER = "[DONE]"
private const val WORKOUT_DEPTH = 3
private const val MAX_CONTENT_CHARS = 256 * 1024
private val SERVICE_FINISH_REASONS = setOf("insufficient_system_resource", "aborted")
