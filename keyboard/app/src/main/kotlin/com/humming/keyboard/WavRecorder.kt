package com.humming.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.io.File

/** 16 kHz mono PCM16 capture with bounded clip retention for History retry. */
class WavRecorder(
    private val ctx: Context? = null,
    private val maxSeconds: Int = 0,
    private val keepSeconds: Int = BuildConfig.MAX_RECORD_SECONDS,
    private val onChunk: ((ShortArray, Int) -> Unit)? = null,
    private val onLimit: () -> Unit = {},
) {
    companion object {
        const val SAMPLE_RATE = 16_000
        private const val READ_CHUNK_BYTES = 1024
    }

    @Volatile private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    private var bt: BluetoothMic.Route? = null
    private val pcm = ByteArrayOutputStream()
    private val keepBytes: Long = SAMPLE_RATE * 2L * keepSeconds

    @Volatile var capturedBytes = 0L
        private set
    val bluetoothName: String? get() = bt?.label
    val capturedSeconds: Double get() = capturedBytes / (SAMPLE_RATE * 2.0)
    private fun deliver(buf: ByteArray, n: Int) {
        synchronized(pcm) {
            val room = keepBytes - pcm.size()
            if (room > 0) pcm.write(buf, 0, minOf(n.toLong(), room).toInt())
        }
        capturedBytes += n
        val cb = onChunk ?: return
        val s = ShortArray(n / 2) { i -> ((buf[2 * i + 1].toInt() shl 8) or (buf[2 * i].toInt() and 0xFF)).toShort() }
        cb(s, s.size)
    }
    private fun hitLimit(maxBytes: Long): Boolean {
        if (capturedBytes < maxBytes) return false
        running = false
        onLimit()
        return true
    }
    private fun startTestSource(path: String): Boolean {
        val bytes = runCatching { File(path).readBytes() }.getOrNull() ?: return false
        val data = if (bytes.size > Wav.HEADER_BYTES) bytes.copyOfRange(Wav.HEADER_BYTES, bytes.size) else ByteArray(0)
        running = true
        val maxBytes = if (maxSeconds > 0) SAMPLE_RATE * 2L * maxSeconds else Long.MAX_VALUE
        thread = Thread({
            val block = SAMPLE_RATE / 10 * 2
            var off = 0
            val t0 = System.nanoTime()
            var sent = 0L
            val silence = ByteArray(block)
            while (running) {
                val n = if (off < data.size) minOf(block, data.size - off) else block
                val buf = if (off < data.size) data.copyOfRange(off, off + n).also { off += n } else silence
                deliver(buf, n)
                sent += n
                if (hitLimit(maxBytes)) break
                val wait = (t0 + sent * 1_000_000_000L / (SAMPLE_RATE * 2) - System.nanoTime()) / 1_000_000
                if (wait > 0 && runCatching { Thread.sleep(wait) }.isFailure) break
            }
        }, "humming-debug-voice-fixture").apply { start() }
        return true
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (BuildConfig.DEBUG) TestAudio.take()?.let { return startTestSource(it) }
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return false
        val bufSize = maxOf(minBuf, SAMPLE_RATE / 5 * 2)
        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize,
            )
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        bt = ctx?.let { BluetoothMic.begin(it) }?.also { it.attach(rec) }
        if (runCatching { rec.startRecording() }.isFailure) {
            rec.release()
            return false
        }
        record = rec
        running = true
        val maxBytes = if (maxSeconds > 0) SAMPLE_RATE * 2L * maxSeconds else Long.MAX_VALUE
        thread = Thread({
            val buf = ByteArray(minOf(bufSize, READ_CHUNK_BYTES))
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) {
                    deliver(buf, n)
                } else if (n < 0 && runCatching { Thread.sleep(20) }.isFailure) {
                    break
                }
                if (hitLimit(maxBytes)) break
            }
        }, "humming-rec").apply { start() }
        return true
    }
    fun stop(keepAudio: Boolean = true): AudioClip {
        running = false
        thread?.join(1_000)
        thread = null
        record?.let {
            runCatching { it.stop() }
            it.release()
        }
        record = null
        bt?.end()
        bt = null
        val data = synchronized(pcm) { if (keepAudio) pcm.toByteArray() else ByteArray(0).also { pcm.reset() } }
        return AudioClip(data, SAMPLE_RATE)
    }
}
