package com.humming.keyboard

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

private const val DEFAULT_BUF = 65_536
internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
internal fun File.writeAtomic(text: String) {
    val tmp = File(path + ".tmp")
    tmp.writeText(text)
    tmp.renameTo(this)
}
internal fun InputStream.copyBounded(
    out: OutputStream,
    maxBytes: Long,
    bufSize: Int = DEFAULT_BUF,
    onBytes: ((Long) -> Unit)? = null,
): Long {
    val buf = ByteArray(bufSize)
    var total = 0L
    var n = read(buf)
    while (n >= 0) {
        total += n
        if (total > maxBytes) throw IOException("too large")
        out.write(buf, 0, n)
        onBytes?.invoke(total)
        n = read(buf)
    }
    return total
}
internal fun ByteArray.toHex(upper: Boolean = false): String {
    val fmt = if (upper) "%02X" else "%02x"
    return joinToString("") { fmt.format(it) }
}
