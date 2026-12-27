package com.example.ironpath.data.ai

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink

data class RemoteHttpResponse(val statusCode: Int, val body: String) {
    override fun toString() = "RemoteHttpResponse(statusCode=$statusCode, body=<redacted>)"
}

interface RemoteHttpClient {
    suspend fun post(url: String, headers: Map<String, String>, body: String): RemoteHttpResponse

    /**
     * Sends one request per collection and emits the data of each server-sent event. The connection
     * closes as soon as collection stops, for any reason.
     */
    fun stream(url: String, headers: Map<String, String>, body: String): Flow<String>
}

/** The provider answered, but not with a stream. Its body is never read. */
internal class RemoteHttpStatusException(val statusCode: Int) :
    IOException("The remote request could not finish.")

@Singleton
class OkHttpRemoteHttpClient internal constructor(private val client: OkHttpClient) :
    RemoteHttpClient {
    @Inject constructor() : this(remoteOkHttpClient())

    override fun stream(url: String, headers: Map<String, String>, body: String): Flow<String> =
        callbackFlow {
            val call = client.newCall(jsonPost(url, headers + STREAM_HEADER, body))
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        close(safeHttpFailure(e))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val failure =
                            try {
                                response.use {
                                    try {
                                        it.sendEventsTo(this@callbackFlow)
                                    } catch (e: Exception) {
                                        // Cancel before closing, so no failure body is consumed.
                                        call.cancel()
                                        throw e
                                    }
                                }
                                null
                            } catch (e: Exception) {
                                safeHttpFailure(e)
                            }
                        close(failure)
                    }
                }
            )
            // Runs on completion, failure and cancellation, and unblocks a pending read.
            awaitClose { call.cancel() }
        }

    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String
    ): RemoteHttpResponse = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(jsonPost(url, headers, body))
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(safeHttpFailure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result =
                            response.use {
                                // Cancel before closing: never consume or log a provider's failure
                                // body.
                                if (!it.isSuccessful) {
                                    call.cancel()
                                    RemoteHttpResponse(it.code, "")
                                } else {
                                    RemoteHttpResponse(
                                        it.code,
                                        it.body.byteStream().use(::readBoundedUtf8)
                                    )
                                }
                            }
                        continuation.resume(result)
                    } catch (e: Exception) {
                        call.cancel()
                        continuation.resumeWithException(safeHttpFailure(e))
                    }
                }
            }
        )
    }
}

private fun jsonPost(url: String, headers: Map<String, String>, body: String) =
    Request.Builder()
        .url(url)
        .post(OneShotJsonBody(body))
        .apply { headers.forEach { (name, value) -> header(name, value) } }
        .build()

private fun Response.sendEventsTo(channel: SendChannel<String>) {
    if (!isSuccessful) throw RemoteHttpStatusException(code)
    val type = body.contentType()
    if (type?.type != "text" || type.subtype != "event-stream") throw UnreadablePlanResponse()
    // Waits for a slow collector. trySend would drop events once the buffer is full.
    body.source().limitedTo(MAX_STREAM_BYTES).readServerSentEvents {
        channel.trySendBlocking(it).isSuccess
    }
}

internal fun remoteOkHttpClient(timeoutMillis: Long = 60_000): OkHttpClient =
    OkHttpClient.Builder()
        .callTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .connectTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .fastFallback(false)
        .build()

/** Also prevents HTTP follow-ups such as Retry-After: 0 from replaying a paid request. */
private class OneShotJsonBody(body: String) : RequestBody() {
    private val bytes = body.toByteArray(Charsets.UTF_8)

    override fun contentType() = "application/json; charset=utf-8".toMediaType()

    override fun contentLength() = bytes.size.toLong()

    override fun isOneShot() = true

    override fun writeTo(sink: BufferedSink) {
        sink.write(bytes)
    }
}

private fun readBoundedUtf8(input: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0
    while (total <= MAX_RESPONSE_BYTES) {
        val read = input.read(buffer, 0, minOf(buffer.size, MAX_RESPONSE_BYTES + 1 - total))
        if (read < 0) break
        output.write(buffer, 0, read)
        total += read
    }
    if (total > MAX_RESPONSE_BYTES) throw UnreadablePlanResponse()
    return output.toString(Charsets.UTF_8.name())
}

/** The provider answered with something that cannot be a plan, such as an oversized body. */
internal class UnreadablePlanResponse : IOException("The remote request could not finish.")

private fun safeHttpFailure(cause: Exception): IOException =
    when (cause) {
        is RemoteHttpStatusException -> cause
        is UnreadablePlanResponse -> cause
        is InterruptedIOException -> InterruptedIOException("Request timed out")
        else -> IOException("The remote request could not finish.")
    }

private const val MAX_RESPONSE_BYTES = 256 * 1024

// Every streamed token repeats a few hundred bytes of JSON around it, so 4,096 tokens need more
// room than the same plan in one piece. The plan text itself keeps the smaller limit.
private const val MAX_STREAM_BYTES = 4L * 1024 * 1024
private val STREAM_HEADER = "Accept" to "text/event-stream"
