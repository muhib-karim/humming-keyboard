package dev.patrickgold.florisboard.ime.text.gestures

/**
 * Main-thread handoff for a layout prepared on a worker. Request identity matters when a user
 * switches from A to B and back to A before the first dictionary finishes.
 */
internal class GlideLayoutPreparation<K, V> {
    class Request<K>(val layout: K)

    private var current: Request<K>? = null
    var ready: V? = null
        private set

    fun request(layout: K): Request<K>? {
        if (current?.layout == layout) return null
        ready = null
        return Request(layout).also { current = it }
    }

    fun publish(request: Request<K>, result: V) {
        if (current === request) ready = result
    }

    fun clear() {
        current = null
        ready = null
    }
}

/** Only a new pointer DOWN can start a gesture. A later pointer or input change invalidates its output. */
internal class GlideGestureDelivery<T> {
    class Origin<T>(val location: T)

    private var latest: Origin<T>? = null

    fun begin(location: T?, ready: Boolean): Origin<T>? {
        latest = if (ready && location != null) Origin(location) else null
        return latest
    }

    fun accepts(origin: Origin<T>, location: T?): Boolean = latest === origin && origin.location == location

    fun invalidate() {
        latest = null
    }
}
