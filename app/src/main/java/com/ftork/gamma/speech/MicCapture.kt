package com.ftork.gamma.speech

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 앱이 직접 여는 마이크 (Gemini Live 번역용).
 * 16kHz 모노 16비트로 100ms(3200바이트)씩 읽어서 받는 쪽([Sink])에 넘겨요.
 * 휴대폰 음성 인식기처럼 말이 끝날 때마다 껐다 켜지 않아요. 멈출 때까지 한 번도 끊기지 않고 들어요.
 *
 * [muted] 동안에는 소리 대신 조용한 소리를 보내요 (번역을 휴대폰 음성으로 읽는 동안 그 소리가 다시 들어가지 않게).
 * 시험용 [feedFrom] 을 주면 진짜 마이크 대신 그 소리(가상 마이크)를 실제 시간에 맞춰 보내요.
 */
class MicCapture(private val audio: AudioManager?) {

    fun interface Sink { fun onChunk(pcm: ByteArray, rms: Double, at: Long) }

    private val sinks = CopyOnWriteArrayList<Sink>()
    @Volatile private var thread: Thread? = null
    @Volatile var muted = false
    @Volatile var routed: String = ""; private set
    /** 시작 실패·읽기 오류를 알려요 (마이크 스레드에서) */
    var onError: (String) -> Unit = {}

    /** 시험용: 이 소리(16kHz 모노)를 마이크 대신 보내요. 끝나면 조용한 소리 */
    var feedFrom: ShortArray? = null

    val running: Boolean get() = thread?.isAlive == true

    fun add(sink: Sink) { sinks += sink }
    fun remove(sink: Sink) { sinks -= sink }

    @SuppressLint("MissingPermission") // 마이크 권한은 화면이 시작 전에 받아요
    @Synchronized
    fun start() {
        if (running) return
        val fake = feedFrom
        thread = Thread({ if (fake != null) fakeLoop(fake) else micLoop() }, "MicCapture").apply {
            isDaemon = true; priority = Thread.MAX_PRIORITY; start()
        }
    }

    @Synchronized
    fun stop() {
        thread?.interrupt(); thread = null
    }

    @SuppressLint("MissingPermission")
    private fun micLoop() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, CHUNK) * 4)
        } catch (e: Exception) { onError("마이크를 열지 못했어요 · ${e.message}"); return }
        try {
            if (rec.state != AudioRecord.STATE_INITIALIZED) { onError("마이크를 열지 못했어요 (다른 앱이 쓰는 중일 수 있어요)"); return }
            // 블루투스 통화 마이크로 새지 않게 휴대폰 내장 마이크를 먼저 골라요 (있으면)
            audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)
                ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.setPreferredDevice(it) }
            rec.startRecording()
            routed = rec.routedDevice?.let { "${it.type} · ${it.productName}" } ?: ""
            val buf = ByteArray(CHUNK)
            while (!Thread.currentThread().isInterrupted) {
                var filled = 0
                while (filled < CHUNK) {
                    val n = rec.read(buf, filled, CHUNK - filled)
                    if (n < 0) { onError("마이크 읽기 오류 $n"); return }
                    if (Thread.currentThread().isInterrupted) return
                    filled += n
                }
                deliver(buf)
            }
        } catch (e: Exception) {
            if (!Thread.currentThread().isInterrupted) onError("마이크 오류 · ${e.message}")
        } finally {
            runCatching { rec.stop() }; runCatching { rec.release() }
        }
    }

    private fun fakeLoop(pcm: ShortArray) {
        val start = SystemClock.elapsedRealtime()
        var pos = 0
        val samples = CHUNK / 2
        try {
            while (!Thread.currentThread().isInterrupted) {
                val due = start + (pos.toLong() + samples) / 16
                val wait = due - SystemClock.elapsedRealtime()
                if (wait > 0) Thread.sleep(wait)
                val buf = ByteArray(CHUNK)
                for (i in 0 until samples) {
                    val s = if (pos + i < pcm.size) pcm[pos + i].toInt() else 0
                    buf[i * 2] = (s and 0xff).toByte(); buf[i * 2 + 1] = (s shr 8 and 0xff).toByte()
                }
                pos += samples
                deliver(buf)
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun deliver(buf: ByteArray) {
        val out = if (muted) ByteArray(CHUNK) else buf.copyOf()
        val r = rms(out)
        val at = SystemClock.elapsedRealtime()
        for (s in sinks) runCatching { s.onChunk(out, r, at) }
    }

    companion object {
        const val RATE = 16000
        /** 100ms = 1600 샘플 = 3200 바이트 (문서 권장 크기) */
        const val CHUNK = 3200

        fun rms(pcm: ByteArray): Double {
            var sum = 0.0
            var i = 0
            while (i + 1 < pcm.size) {
                val s = ((pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)).toShort().toDouble()
                sum += s * s; i += 2
            }
            return Math.sqrt(sum / (pcm.size / 2).coerceAtLeast(1))
        }
    }
}
