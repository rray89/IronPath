package com.example.ironpath.data.ai

import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RemoteHttpStreamTest {
    @Test
    fun `events arrive while the response is still open`() = runBlocking {
        val firstSeen = CountDownLatch(1)
        StreamFixture { out ->
                out.chunk("data: one\n\n")
                check(firstSeen.await(5, TimeUnit.SECONDS)) { "first event was held back" }
                out.chunk("data: two\n\n")
                out.end()
            }
            .use { fixture ->
                val events = fixture.events().onEach { firstSeen.countDown() }.toList()
                assertEquals(listOf("one", "two"), events)
                assertTrue(fixture.requestHead.contains("Accept: text/event-stream"))
                assertEquals(1, fixture.requests.get())
            }
    }

    @Test
    fun `comments other fields and split characters do not change event data`() = runBlocking {
        val bytes = "data: 训练💪\r\n\r\n".toByteArray()
        StreamFixture { out ->
                out.chunk(": keep-alive\n\n: keep-alive\n\nid: 7\nevent: step\n")
                // Splits both the Chinese character and the emoji between network writes.
                bytes.forEach { out.chunk(byteArrayOf(it)) }
                out.chunk("data:first\ndata: second\n\ndata: never finished")
                out.end()
            }
            .use { fixture ->
                assertEquals(listOf("训练💪", "first\nsecond"), fixture.events().toList())
            }
    }

    @Test
    fun `a slow collector receives every event`() = runBlocking {
        val expected = (1..2_000).map { "event-$it" }
        StreamFixture { out ->
                out.chunk(expected.joinToString("") { "data: $it\n\n" })
                out.end()
            }
            .use { fixture ->
                val events =
                    fixture
                        .events()
                        .onEach { if (it.endsWith("00")) kotlinx.coroutines.delay(5) }
                        .toList()
                assertEquals(expected, events)
            }
    }

    @Test
    fun `cancelling and finishing early both close the connection promptly`() {
        listOf(true, false).forEach { cancel ->
            val peerClosed = CountDownLatch(1)
            StreamFixture(
                    afterReply = { socket -> if (socket.peerClosed()) peerClosed.countDown() }
                ) { out ->
                    out.chunk("data: one\n\n")
                }
                .use { fixture ->
                    runBlocking {
                        if (cancel) {
                            val received = CompletableDeferred<Unit>()
                            val job =
                                launch(Dispatchers.IO) {
                                    fixture.events().collect { received.complete(Unit) }
                                }
                            withTimeout(5_000) { received.await() }
                            job.cancel()
                            withTimeout(2_000) { job.join() }
                        } else {
                            assertEquals("one", withTimeout(5_000) { fixture.events().first() })
                        }
                        assertTrue(
                            "server sees the connection close, cancel=$cancel",
                            peerClosed.await(2, TimeUnit.SECONDS)
                        )
                    }
                }
        }
    }

    @Test
    fun `a dropped connection fails after the events that arrived`() = runBlocking {
        StreamFixture { out -> out.chunk("data: one\n\n") }
            .use { fixture ->
                val received = mutableListOf<String>()
                val failure = failureOf { fixture.events().collect { received += it } }
                assertEquals(listOf("one"), received)
                assertEquals("The remote request could not finish.", failure.message)
            }
    }

    @Test
    fun `keep-alive comments cannot extend the total deadline`() = runBlocking {
        StreamFixture { out ->
                try {
                    while (true) {
                        out.chunk(": keep-alive\n\n")
                        Thread.sleep(20)
                    }
                } catch (_: IOException) {
                    // The client closed the connection.
                }
            }
            .use { fixture ->
                val client = OkHttpRemoteHttpClient(remoteOkHttpClient(timeoutMillis = 500))
                val failure = failureOf {
                    withTimeout(5_000) { client.stream(fixture.url, emptyMap(), "{}").toList() }
                }
                assertTrue("$failure", failure is InterruptedIOException)
                assertEquals("Request timed out", failure.message)
            }
    }

    @Test
    fun `an endless line stops at the size limit`() = runBlocking {
        StreamFixture { out ->
                val block = "x".repeat(64 * 1024)
                try {
                    repeat(80) { out.chunk(block) }
                    out.end()
                } catch (_: IOException) {
                    // The client closed the connection.
                }
            }
            .use { fixture ->
                val failure = failureOf { fixture.events().toList() }
                assertTrue("$failure", failure is UnreadablePlanResponse)
            }
    }

    @Test
    fun `failure statuses redirects and other content types send one request and hide the body`() =
        runBlocking {
            listOf(307, 401, 429, 503).forEach { status ->
                StreamFixture(status = status) { out ->
                        out.chunk("data: secret\n\n")
                        out.end()
                    }
                    .use { fixture ->
                        val failure = failureOf { fixture.events().toList() }
                        assertEquals(status, (failure as RemoteHttpStatusException).statusCode)
                        assertEquals(1, fixture.requests.get())
                    }
            }
            StreamFixture(contentType = "application/json") { out ->
                    out.chunk("data: secret\n\n")
                    out.end()
                }
                .use { fixture ->
                    val failure = failureOf { fixture.events().toList() }
                    assertTrue("$failure", failure is UnreadablePlanResponse)
                    assertTrue(!failure.toString().contains("secret"))
                }
        }

    @Test
    fun `each collection sends its own request`() = runBlocking {
        StreamFixture { out ->
                out.chunk("data: one\n\n")
                out.end()
            }
            .use { fixture ->
                val events = fixture.events()
                assertEquals("building the flow sends nothing", 0, fixture.requests.get())
                repeat(2) { async { events.toList() }.await() }
                assertEquals(2, fixture.requests.get())
            }
    }

    private fun StreamFixture.events() =
        OkHttpRemoteHttpClient().stream(url, mapOf("Authorization" to "Bearer secret-key"), "{}")

    private suspend fun failureOf(block: suspend () -> Unit): IOException {
        try {
            block()
        } catch (failure: IOException) {
            return failure
        }
        fail("The stream must fail")
        error("unreachable")
    }
}

/** A loopback server that sends each chunk as its own network write. */
private class StreamFixture(
    private val status: Int = 200,
    private val contentType: String = "text/event-stream; charset=utf-8",
    private val afterReply: (Socket) -> Unit = {},
    private val reply: (OutputStream) -> Unit,
) : Closeable {
    private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    private val executor = Executors.newSingleThreadExecutor()
    val requests = AtomicInteger()
    @Volatile var requestHead = ""
    val url = "http://127.0.0.1:${server.localPort}/plan"

    init {
        executor.submit {
            while (!server.isClosed) {
                try {
                    server.accept().use(::serve)
                } catch (_: IOException) {
                    // The client or the test closed the connection.
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 5_000
        socket.tcpNoDelay = true
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val byte = socket.getInputStream().read()
            if (byte < 0) return
            head.append(byte.toChar())
        }
        val length = Regex("Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
        repeat(length) { socket.getInputStream().read() }
        requestHead = head.toString()
        requests.incrementAndGet()
        socket.getOutputStream().apply {
            write(
                ("HTTP/1.1 $status Fixture\r\nContent-Type: $contentType\r\nLocation: /other\r\n" +
                        "Retry-After: 0\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n")
                    .toByteArray()
            )
            flush()
            reply(this)
        }
        afterReply(socket)
    }

    override fun close() {
        server.close()
        executor.shutdownNow()
        check(executor.awaitTermination(6, TimeUnit.SECONDS))
    }
}

private fun OutputStream.chunk(text: String) = chunk(text.toByteArray())

private fun OutputStream.chunk(bytes: ByteArray) {
    write("${bytes.size.toString(16)}\r\n".toByteArray())
    write(bytes)
    write("\r\n".toByteArray())
    flush()
}

private fun OutputStream.end() {
    write("0\r\n\r\n".toByteArray())
    flush()
}

private fun Socket.peerClosed(): Boolean =
    try {
        getInputStream().read() == -1
    } catch (_: SocketException) {
        // Unread bytes turn the close into a reset.
        true
    } catch (_: IOException) {
        false
    }
