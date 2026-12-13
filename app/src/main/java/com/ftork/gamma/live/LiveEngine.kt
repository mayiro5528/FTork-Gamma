package com.ftork.gamma.live

import android.os.SystemClock
import com.ftork.gamma.speech.MicCapture
import okhttp3.OkHttpClient

/**
 * Gemini Live 로 "계속 듣고 바로 번역" (듣기 · 실시간 대화).
 *
 * 마이크는 하나([MicCapture])를 멈추지 않고 열어 두고, 100ms 마다 소리를 연결(들)에 보내요.
 *  - 듣기: 연결 1개, 목표 언어 = 내 언어. 상대 언어는 모델이 알아서 찾아요.
 *  - 실시간 대화: 연결 2개 (목표 = 내 언어 / 상대 언어). 두 연결에 같은 소리를 보내고,
 *    이미 목표 언어인 말은 그 연결이 조용히 넘어가요(echoTargetLanguage=false).
 *    그래서 한국어로 말하면 베트남어 쪽 연결만, 베트남어로 말하면 한국어 쪽 연결만 번역해요.
 *    (번갈아 듣기·말한 사람 맞히기가 필요 없어요. 실기기 시험으로 확인해야 하는 방식이에요)
 *
 * 줄 확정은 [LineAssembler] (마지막 글자 뒤 1.6초).
 * 콜백은 마이크·네트워크 스레드에서 와요. 화면에 넘길 때 메인 스레드로 옮기세요.
 */
class LiveEngine(
    private val client: OkHttpClient,
    private val mic: MicCapture,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onState(text: String)
        /** 확정 전 줄 (원문, 번역, 원문 언어, 번역 언어) */
        fun onPartial(source: String, translated: String, from: String, to: String)
        /** 확정된 줄 */
        fun onLine(source: String, translated: String, from: String, to: String)
        fun onLog(line: String)
        /** 멈춤. hadLines = 한 줄이라도 번역했는지 (못 했으면 기본 엔진으로 바꿀 수 있어요) */
        fun onStopped(reason: String, hadLines: Boolean)
    }

    class Options(
        val apiKey: String,
        val models: List<String>,
        /** 번역할 언어들. 듣기 = [내 언어], 실시간 대화 = [내 언어, 상대 언어] */
        val targets: List<String>,
        val androidPackage: String? = null,
        val androidCert: String? = null,
        val gapMs: Long = 1600,
        val endpoint: String = LiveProtocol.ENDPOINT,
        /** 말을 시작했는데 이만큼 번역이 안 나오면 "늦어지고 있어요" 알림 (서버가 가끔 수십 초 멈췄다 몰아서 보내요) */
        val stallMs: Long = 10_000,
    )

    private class Lane(val session: LiveSession, val lines: LineAssembler) {
        @Volatile var lastOutputAt = 0L
    }

    private val lanes = ArrayList<Lane>()
    @Volatile var running = false; private set
    @Volatile var startedAt = 0L; private set
    @Volatile private var hadLines = false
    private var targets: List<String> = emptyList()
    private var readyCount = 0

    // 지연 재기: 조용하다가 소리가 나기 시작한 때 → 첫 번역 글자
    @Volatile private var quietSince = 0L
    @Volatile private var speechStartAt = 0L
    @Volatile private var waitingFirst = false
    @Volatile var lastLatencyMs = -1L; private set
    @Volatile private var stallNoticed = false
    private var stallMs = 10_000L

    private val sink = MicCapture.Sink { pcm, rms, at -> onChunk(pcm, rms, at) }

    fun start(o: Options) {
        if (running) return
        running = true; hadLines = false; readyCount = 0
        startedAt = SystemClock.elapsedRealtime()
        quietSince = startedAt; speechStartAt = 0; waitingFirst = false; lastLatencyMs = -1
        targets = o.targets; stallMs = o.stallMs; stallNoticed = false
        lanes.clear()
        val listener = object : LiveSession.Listener {
            override fun onReady(session: LiveSession, model: String, ms: Long) {
                callbacks.onLog("준비 완료 ${ms}ms · ${session.target} · $model")
                val all = synchronized(lanes) { ++readyCount >= lanes.size }
                if (!mic.running) mic.start()
                callbacks.onState(if (all) "번역 중 · 말하면 바로 번역해요" else "연결 중…")
            }
            override fun onMessage(session: LiveSession, message: LiveProtocol.Message) = handle(session, message)
            override fun onLog(session: LiveSession, line: String) = callbacks.onLog("[${session.target}] $line")
            override fun onFailed(session: LiveSession, reason: String) { stop(reason) }
        }
        for (t in o.targets) {
            val s = LiveSession(client, o.apiKey, o.models, t, listener, o.androidPackage, o.androidCert, o.endpoint)
            lanes += Lane(s, LineAssembler(o.gapMs, t))
        }
        mic.add(sink)
        mic.onError = { stop(it) }
        callbacks.onState("연결 중…")
        lanes.forEach { it.session.start() }
    }

    /** 멈춤 버튼: 지금까지 들은 줄은 확정하고 멈춰요 */
    fun stop(reason: String) {
        synchronized(this) { if (!running) return; running = false }
        mic.remove(sink)
        mic.stop()
        lanes.forEach { it.session.stop() }
        lanes.forEach { lane -> while (true) emitLine(lane, lane.lines.flush() ?: break) }
        val sec = (SystemClock.elapsedRealtime() - startedAt) / 1000
        val kb = lanes.sumOf { it.session.sentBytes } / 1024
        callbacks.onLog("멈춤 · $reason · ${sec}초 · 보낸 소리 ${kb}KB")
        callbacks.onStopped(reason, hadLines)
    }

    val seconds: Long get() = if (startedAt == 0L) 0 else (SystemClock.elapsedRealtime() - startedAt) / 1000

    private fun onChunk(pcm: ByteArray, rms: Double, at: Long) {
        if (!running) return
        for (lane in lanes) lane.session.send(pcm)
        measure(rms, at)
        checkStall(at)
        for (lane in lanes) lane.lines.tick(at)?.let { emitLine(lane, it) }
    }

    private fun handle(session: LiveSession, m: LiveProtocol.Message) {
        if (!running) return
        val lane = lanes.firstOrNull { it.session === session } ?: return
        if (m.error != null) { callbacks.onLog("[${session.target}] 응답 오류 ${m.error}"); return }
        val now = SystemClock.elapsedRealtime()
        var changed = false
        m.input?.let { changed = lane.lines.input(it, LiveProtocol.shortLang(m.inputLang), now) or changed }
        m.output?.let {
            changed = lane.lines.output(it, now) or changed
            lane.lastOutputAt = now
            if (stallNoticed) { stallNoticed = false; callbacks.onState("번역 중 · 말하면 바로 번역해요") }
            if (waitingFirst && speechStartAt > 0) {
                waitingFirst = false
                lastLatencyMs = now - speechStartAt
                callbacks.onLog("지연 · 말 시작 → 첫 번역 ${lastLatencyMs}ms")
            }
        }
        if (changed) emitPartial()
    }

    /** 확정 전 줄: 번역이 나온 연결 중 가장 최근 것, 없으면 첫 연결의 원문 */
    private fun emitPartial() {
        val withOut = lanes.filter { it.lines.current.translated.isNotEmpty() }.maxByOrNull { it.lastOutputAt }
        val lane = withOut ?: lanes.firstOrNull() ?: return
        val c = lane.lines.current
        if (c.source.isEmpty() && c.translated.isEmpty()) return
        val to = lane.session.target
        val from = fromOf(c.lang, to)
        // 이미 목표 언어인 말(번역이 안 나올 말)은 확정 전 줄에도 띄우지 않아요
        if (c.translated.isEmpty() && from == to && lanes.size == 1) return
        callbacks.onPartial(c.source, c.translated, from, to)
    }

    private fun emitLine(lane: Lane, line: LineAssembler.Line) {
        val to = lane.session.target
        val from = fromOf(line.lang, to)
        // 실시간 대화: 번역이 없는 줄 = 이미 목표 언어로 한 말 → 다른 연결이 번역해요
        // 듣기: 내 언어로 들린 말(번역 없음)은 넘어가요
        if (line.translated.isEmpty() && (lanes.size > 1 || from == to)) return
        if (from == to && lanes.size > 1) return
        if (line.translated.isNotEmpty()) hadLines = true
        callbacks.onLine(line.source, line.translated, from, to)
    }

    /** 원문 언어: 모델이 알려 준 언어, 없으면 (대화일 때) 목표가 아닌 쪽 */
    private fun fromOf(lang: String?, to: String): String =
        lang ?: targets.firstOrNull { it != to } ?: ""

    /** 서버 멈춤: 연결은 살아 있는데 번역이 안 와요. 보통 몰아서 다시 오니 끊지 않고 알리기만 해요 */
    private fun checkStall(now: Long) {
        if (stallNoticed || !waitingFirst || speechStartAt == 0L) return
        val wait = now - speechStartAt
        if (wait > stallMs) {
            stallNoticed = true
            callbacks.onLog("지연 · ${wait}ms 동안 번역 없음 (서버 멈춤일 수 있음)")
            callbacks.onState("지연 · 번역이 늦어지고 있어요 (Gemini 서버 지연) · 곧 몰아서 나와요")
        }
    }

    private fun measure(rms: Double, now: Long) {
        if (rms < SPEECH_RMS) { if (quietSince == 0L) quietSince = now; return }
        // 아직 번역이 안 온 말이 있으면 그 시작 시각을 그대로 둬요 (서버 지연을 제대로 재려고)
        if (quietSince > 0 && now - quietSince > 1000 && !waitingFirst) { speechStartAt = now - 100; waitingFirst = true }
        quietSince = 0
    }

    companion object {
        const val SPEECH_RMS = 700.0
    }
}
