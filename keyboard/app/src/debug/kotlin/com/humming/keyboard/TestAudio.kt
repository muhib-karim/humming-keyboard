package com.humming.keyboard

/** Debug-only, process-local test seam: the next capture takes its PCM from this fixture. */
object TestAudio {
    private val next = java.util.concurrent.atomic.AtomicReference<String?>(null)

    fun set(path: String?) {
        next.set(path)
    }

    internal fun take(): String? = next.getAndSet(null)
}
