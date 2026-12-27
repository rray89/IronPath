package com.example.ironpath.data.ai

import com.example.ironpath.domain.planner.RemoteFailureKind
import com.example.ironpath.domain.planner.RemotePlanningTransportResult
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException

/** Carries only a failure kind, so provider text can never reach the result. */
internal class RemotePlanFailure(val kind: RemoteFailureKind) : Exception()

internal suspend fun requestRemotePlan(
    request: suspend () -> RemoteHttpResponse,
    parse: (String) -> RemotePlanningTransportResult.Success?
): RemotePlanningTransportResult = remotePlanResult {
    val response = request()
    if (response.statusCode !in 200..299) throw RemoteHttpStatusException(response.statusCode)
    readingResponse { checkNotNull(parse(response.body)) }
}

/** Turns every failure except cancellation into a [RemotePlanningTransportResult.Failure]. */
internal suspend fun remotePlanResult(
    block: suspend () -> RemotePlanningTransportResult
): RemotePlanningTransportResult {
    val kind =
        try {
            return block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RemotePlanFailure) {
            failure.kind
        } catch (failure: RemoteHttpStatusException) {
            failureKindFor(failure.statusCode)
        } catch (_: UnreadablePlanResponse) {
            RemoteFailureKind.RESPONSE_FORMAT
        } catch (_: InterruptedIOException) {
            RemoteFailureKind.TIMEOUT
        } catch (_: IOException) {
            RemoteFailureKind.NETWORK
        } catch (_: Exception) {
            RemoteFailureKind.INTERNAL
        }
    return RemotePlanningTransportResult.Failure(kind)
}

/** Separates "the provider's answer is malformed" from a fault in our own request code. */
internal inline fun <T> readingResponse(read: () -> T): T =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: RemotePlanFailure) {
        throw failure
    } catch (_: Exception) {
        throw RemotePlanFailure(RemoteFailureKind.RESPONSE_FORMAT)
    }

private fun failureKindFor(statusCode: Int) =
    when (statusCode) {
        401 -> RemoteFailureKind.AUTHENTICATION
        402 -> RemoteFailureKind.BILLING
        403 -> RemoteFailureKind.ACCESS
        408,
        504 -> RemoteFailureKind.TIMEOUT
        429 -> RemoteFailureKind.RATE_LIMIT
        in 500..599 -> RemoteFailureKind.SERVICE
        else -> RemoteFailureKind.REQUEST
    }
