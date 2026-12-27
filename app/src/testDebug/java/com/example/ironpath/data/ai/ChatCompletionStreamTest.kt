package com.example.ironpath.data.ai

import com.example.ironpath.domain.planner.OnDeviceModelPrompt
import com.example.ironpath.domain.planner.PlanningProgress
import com.example.ironpath.domain.planner.PlanningTokenUsage
import com.example.ironpath.domain.planner.RemoteFailureKind
import com.example.ironpath.domain.planner.RemotePlanningTransportResult
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCompletionStreamTest {
    @Test
    fun `text split at every character becomes one plan with usage and workout counts`() = runTest {
        val progress = mutableListOf<PlanningProgress>()
        val result =
            generate(
                listOf(ROLE) +
                    PLAN.map { content(it.toString()) } +
                    finish("stop", """{"prompt_tokens":10,"completion_tokens":20}""") +
                    "[DONE]",
                progress = progress,
            )

        result as RemotePlanningTransportResult.Success
        assertEquals("Braces } ] and \"quotes\"", result.proposal.rationale)
        assertEquals(listOf(1, 3), result.proposal.workouts.map { it.dayOfWeek })
        assertEquals(PlanningTokenUsage(10, 20), result.usage)
        assertEquals(
            listOf(
                PlanningProgress.Waiting,
                PlanningProgress.Receiving(0),
                PlanningProgress.Receiving(1),
                PlanningProgress.Receiving(2),
            ),
            progress.distinct(),
        )
    }

    @Test
    fun `nothing after the end marker is read`() = runTest {
        val events = flow {
            listOf(content(PLAN), finish("stop"), "[DONE]").forEach { emit(it) }
            error("the stream must be closed at the end marker")
        }
        assertTrue(generate(events) is RemotePlanningTransportResult.Success)
    }

    @Test
    fun `a plan without both end signals is discarded even when its text is complete`() = runTest {
        assertFailure(RemoteFailureKind.NETWORK, listOf(content(PLAN)))
        assertFailure(RemoteFailureKind.NETWORK, listOf(content(PLAN), finish("stop")))
        assertFailure(RemoteFailureKind.NETWORK, emptyList())
        assertFailure(RemoteFailureKind.RESPONSE_FORMAT, listOf(content(PLAN), "[DONE]"))
        assertFailure(
            RemoteFailureKind.RESPONSE_FORMAT,
            listOf(content(PLAN.dropLast(9)), finish("stop"), "[DONE]")
        )
    }

    @Test
    fun `errors after a successful status keep their cause without provider text`() = runTest {
        assertFailure(
            RemoteFailureKind.SERVICE,
            listOf(content("{"), """{"error":{"message":"secret"},"choices":[]}""")
        )
        listOf("insufficient_system_resource", "aborted").forEach {
            assertFailure(RemoteFailureKind.SERVICE, listOf(content(PLAN), finish(it), "[DONE]"))
        }
        listOf("length", "content_filter", "tool_calls").forEach {
            assertFailure(
                RemoteFailureKind.RESPONSE_FORMAT,
                listOf(content(PLAN), finish(it), "[DONE]")
            )
        }
        listOf(
                "secret not json",
                """{"choices":[{"delta":{"content":5}}]}""",
                """{"choices":[{"delta":{"refusal":"secret"}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"id":"secret"}]}}]}""",
                """{"choices":[{"delta":{"content":"a"}},{"delta":{"content":"b"}}]}""",
            )
            .forEach { assertFailure(RemoteFailureKind.RESPONSE_FORMAT, listOf(it)) }
    }

    @Test
    fun `an oversized answer stops the stream`() = runTest {
        val events = flow {
            repeat(5) { emit(content("x".repeat(64 * 1024))) }
            error("the stream must stop at the limit")
        }
        assertEquals(
            RemotePlanningTransportResult.Failure(RemoteFailureKind.RESPONSE_FORMAT),
            generate(events)
        )
    }

    @Test
    fun `connection failures in the middle of a plan discard it`() = runTest {
        listOf(
                IOException("secret") to RemoteFailureKind.NETWORK,
                InterruptedIOException("secret") to RemoteFailureKind.TIMEOUT,
                RemoteHttpStatusException(429) to RemoteFailureKind.RATE_LIMIT,
                UnreadablePlanResponse() to RemoteFailureKind.RESPONSE_FORMAT,
                IllegalStateException("secret") to RemoteFailureKind.INTERNAL,
            )
            .forEach { (failure, kind) ->
                val events = flow {
                    emit(content(PLAN))
                    throw failure
                }
                assertEquals(RemotePlanningTransportResult.Failure(kind), generate(events))
            }
    }

    private suspend fun assertFailure(kind: RemoteFailureKind, events: List<String>) {
        val result = generate(events)
        assertEquals("$events", RemotePlanningTransportResult.Failure(kind), result)
        assertFalse(result.toString().contains("secret"))
    }

    private suspend fun generate(
        events: List<String>,
        progress: MutableList<PlanningProgress> = mutableListOf(),
    ) = generate(flow { events.forEach { emit(it) } }, progress)

    private suspend fun generate(
        events: Flow<String>,
        progress: MutableList<PlanningProgress> = mutableListOf(),
    ) =
        DeepSeekRemotePlanningTransport(
                object : RemoteHttpClient {
                    override suspend fun post(
                        url: String,
                        headers: Map<String, String>,
                        body: String
                    ): RemoteHttpResponse = error("DeepSeek streams")

                    override fun stream(url: String, headers: Map<String, String>, body: String) =
                        events
                }
            )
            .generate(
                "key",
                OnDeviceModelPrompt("system rules", "bounded planning summary"),
                onProgress = { progress += it }
            )

    private fun content(text: String) =
        """{"choices":[{"delta":{"content":${JsonPrimitive(text)}},"finish_reason":null}],"usage":null}"""

    private fun finish(reason: String, usage: String = "null") =
        """{"choices":[{"delta":{"content":""},"finish_reason":"$reason"}],"usage":$usage}"""

    private companion object {
        const val ROLE = """{"choices":[{"delta":{"role":"assistant","content":""}}]}"""
        const val PLAN =
            """{"rationale":"Braces } ] and \"quotes\"","warnings":[],"workouts":[{"dayOfWeek":1,"title":"A {","exercises":[{"catalogId":"push-ups","sets":3,"reps":8,"targetWeightKg":0}]},{"dayOfWeek":3,"title":"B","exercises":[{"catalogId":"push-ups","sets":3,"reps":8,"targetWeightKg":0}]}]}"""
    }
}
