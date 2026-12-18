package com.humming.keyboard

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads a stream up to [maxBytes] + 1 bytes so oversized responses are rejected early. */
object BoundedRead {
    fun read(input: InputStream, maxBytes: Int): ByteArray {
        require(maxBytes in 0 until Int.MAX_VALUE) { "maxBytes out of range: $maxBytes" }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() <= maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes + 1 - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
