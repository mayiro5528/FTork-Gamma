import com.ftork.gamma.live.LiveEngine
import com.ftork.gamma.live.LiveSession
import com.ftork.gamma.speech.MicCapture

fun main(args: Array<String>) {
    val scen = args[0]; val targets = args[1].split(","); val secs = args[2].toLong()
    val models = if (scen == "badmodel") listOf("bad-model", "good-model") else listOf("good-model")
    // 16kHz: speech bursts (sine, loud) where the script speaks
    val pcm = ShortArray(16000 * secs.toInt())
    fun burst(fromChunk: Int, toChunk: Int) { for (i in fromChunk * 1600 until minOf(pcm.size, toChunk * 1600)) pcm[i] = (8000 * Math.sin(i * 0.05)).toInt().toShort() }
    burst(10, 22); burst(45, 50); burst(70, 76)
    val t0 = System.nanoTime()
    fun ts() = String.format("%5.1fs", (System.nanoTime() - t0) / 1e9)
    val mic = MicCapture(null).apply { feedFrom = pcm }
    val done = java.util.concurrent.CountDownLatch(1)
    val e = LiveEngine(LiveSession.client(), mic, object : LiveEngine.Callbacks {
        override fun onState(text: String) = println("${ts()} STATE   $text")
        override fun onPartial(source: String, translated: String, from: String, to: String) = println("${ts()} partial [$from→$to] $source | $translated")
        override fun onLine(source: String, translated: String, from: String, to: String) = println("${ts()} LINE    [$from→$to] $source => $translated")
        override fun onLog(line: String) = println("${ts()} log     $line")
        override fun onStopped(reason: String, hadLines: Boolean) { println("${ts()} STOPPED $reason hadLines=$hadLines"); done.countDown() }
    })
    e.start(LiveEngine.Options(scen, models, targets, endpoint = "ws://127.0.0.1:8765/ws", stallMs = 5000))
    if (!done.await(secs * 1000, java.util.concurrent.TimeUnit.MILLISECONDS)) e.stop("사용자 멈춤")
    Thread.sleep(500)
    System.exit(0)
}
