package com.ftork.gamma.live

import android.os.SystemClock
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * Gemini Live 번역 연결 하나 (목표 언어 하나).
 *  - 연결되면 setup 을 보내고, setupComplete 를 받은 뒤부터 소리를 받아요.
 *  - 서버가 goAway(곧 끊김)를 보내면 새 연결을 미리 열어 두었다가, 준비되는 순간 바꿔 끼워요 (소리 끊김 없음).
 *  - 갑자기 끊기면 1분에 3번까지 다시 연결해요. 넘으면 [Listener.onFailed].
 *  - 처음 연결이 한 번도 안 되면 다음 후보 모델로 바꿔 봐요 (모델 이름이 바뀌었을 때 대비).
 * 콜백은 OkHttp 스레드에서 와요.
 */
class LiveSession(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val models: List<String>,
    val target: String,
    private val listener: Listener,
    /** 키를 "Android 앱"으로 제한했을 때 필요한 값 */
    private val androidPackage: String? = null,
    private val androidCert: String? = null,
    /** 시험용 가짜 서버 주소. 평소에는 Google 주소 */
    private val endpoint: String = LiveProtocol.ENDPOINT,
) {
    interface Listener {
        fun onReady(session: LiveSession, model: String, ms: Long)
        fun onMessage(session: LiveSession, message: LiveProtocol.Message)
        fun onLog(session: LiveSession, line: String)
        fun onFailed(session: LiveSession, reason: String)
    }

    @Volatile private var live: WebSocket? = null
    @Volatile private var opening: WebSocket? = null
    @Volatile private var running = false
    @Volatile var model: String = models.first(); private set
    private var modelIndex = 0
    private var everReady = false
    private var reconnects = 0
    private var reconnectWindow = 0L
    @Volatile var sentBytes = 0L; private set

    val ready: Boolean get() = live != null

    fun start() {
        running = true
        reconnectWindow = SystemClock.elapsedRealtime()
        connect("시작")
    }

    /** 100ms 소리 한 조각. 아직 준비 전이면 버려요. */
    fun send(pcm: ByteArray) {
        val ws = live ?: return
        if (ws.send(LiveProtocol.audio(Base64.encodeToString(pcm, Base64.NO_WRAP)))) sentBytes += pcm.size
    }

    fun stop() {
        if (!running) return
        running = false
        val a = live; val b = opening
        live = null; opening = null
        a?.let { runCatching { it.send(LiveProtocol.AUDIO_END) }; it.close(1000, "끝") }
        b?.close(1000, "끝")
    }

    private fun connect(why: String) {
        val url = endpoint + "?key=" + apiKey
        val req = Request.Builder().url(url).apply {
            androidPackage?.let { header("X-Android-Package", it) }
            androidCert?.let { header("X-Android-Cert", it.replace(":", "")) }
        }.build()
        listener.onLog(this, "연결 ($why) · 모델 $model · 목표 $target")
        opening = client.newWebSocket(req, Socket())
    }

    private inner class Socket : WebSocketListener() {
        private var openedAt = 0L

        override fun onOpen(webSocket: WebSocket, response: Response) {
            openedAt = SystemClock.elapsedRealtime()
            webSocket.send(LiveProtocol.setup(model, target))
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text)
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(webSocket, bytes.utf8())

        private fun handle(ws: WebSocket, text: String) {
            val m = LiveProtocol.parse(text)
            when {
                m.setupComplete -> {
                    if (ws !== opening) return
                    val old = live
                    live = ws; opening = null; everReady = true
                    old?.close(1000, "교대")
                    listener.onReady(this@LiveSession, model, SystemClock.elapsedRealtime() - openedAt)
                }
                m.goAway != null -> {
                    listener.onLog(this@LiveSession, "곧 끊김 알림 (${m.goAway}) · 새 연결 준비")
                    if (running && ws === live && opening == null) connect("교대")
                }
                else -> if (ws === live) listener.onMessage(this@LiveSession, m)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            ended(webSocket, "닫힘 $code${if (reason.isNotEmpty()) " · $reason" else ""}")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val http = response?.let { "HTTP ${it.code} · " } ?: ""
            ended(webSocket, "실패 $http${t.javaClass.simpleName}${t.message?.let { " · $it" } ?: ""}")
        }
    }

    @Synchronized
    private fun ended(ws: WebSocket, detail: String) {
        listener.onLog(this, "연결 $detail")
        if (!running) return
        val wasLive = ws === live; val wasOpening = ws === opening
        if (wasLive) live = null
        if (wasOpening) opening = null
        if ((!wasLive && !wasOpening) || live != null || opening != null) return
        // 한 번도 준비되지 않았으면: 키 문제면 바로 멈추고, 아니면 다음 후보 모델
        if (!everReady) {
            if (keyProblem(detail)) { running = false; listener.onFailed(this, "Gemini 키 문제 · $detail"); return }
            if (modelIndex + 1 < models.size) {
                model = models[++modelIndex]
                connect("다른 모델로")
                return
            }
            running = false
            listener.onFailed(this, "연결하지 못했어요 · $detail")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - reconnectWindow > 60_000) { reconnectWindow = now; reconnects = 0 }
        if (++reconnects > 3) { running = false; listener.onFailed(this, "연결이 계속 끊겨요 · $detail"); return }
        connect("다시 연결 $reconnects/3")
    }

    private fun keyProblem(detail: String) =
        "API key" in detail || "HTTP 401" in detail || "HTTP 403" in detail || "PERMISSION_DENIED" in detail

    companion object {
        fun client(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
