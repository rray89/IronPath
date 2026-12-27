package com.example.ironpath.data.ai

import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer

/**
 * Reads server-sent events until the source ends or [onEvent] returns false. Comments (used as
 * keep-alives) and fields other than `data` are skipped. An event counts only after its blank line,
 * so one that was cut off is dropped.
 */
internal fun BufferedSource.readServerSentEvents(onEvent: (String) -> Boolean) {
    val dataLines = mutableListOf<String>()
    while (true) {
        val line = readUtf8Line() ?: return
        if (line.startsWith(DATA_FIELD)) {
            dataLines += line.substring(DATA_FIELD.length).removePrefix(" ")
        } else if (line.isEmpty() && dataLines.isNotEmpty()) {
            if (!onEvent(dataLines.joinToString("\n"))) return
            dataLines.clear()
        }
    }
}

/** Fails once more than [maxBytes] arrive, including in the middle of a line. */
internal fun Source.limitedTo(maxBytes: Long): BufferedSource =
    object : ForwardingSource(this) {
            private var total = 0L

            override fun read(sink: Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0) total += read
                if (total > maxBytes) throw UnreadablePlanResponse()
                return read
            }
        }
        .buffer()

private const val DATA_FIELD = "data:"
