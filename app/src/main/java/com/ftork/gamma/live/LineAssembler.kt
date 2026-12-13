package com.ftork.gamma.live

/**
 * Live 번역의 원문·번역 조각을 한 줄로 모으고, 언제 줄을 확정할지 정해요.
 * 규칙은 하나예요: 마지막 글자 조각 이후 [gapMs] 동안 새 글자가 없으면 확정.
 * (예전 SentenceSegmenter 의 시간 상수 9개 대신. 문장을 나누는 일은 번역 모델이 이미 해요)
 * 안드로이드에 기대지 않아 PC 단위 테스트로 확인해요.
 */
class LineAssembler(private val gapMs: Long = 1600) {

    data class Line(val source: String, val translated: String, val lang: String?)

    private val src = StringBuilder()
    private val dst = StringBuilder()
    private var lang: String? = null
    private var lastTextAt = 0L

    val isEmpty: Boolean get() = src.isEmpty() && dst.isEmpty()

    /** 지금 확정 전인 줄 */
    val current: Line get() = Line(src.toString().trim(), dst.toString().trim(), lang)

    /** 원문 조각. 줄이 바뀌었으면 true */
    fun input(piece: String, language: String?, now: Long): Boolean {
        if (piece.isEmpty()) return false
        src.append(piece)
        if (!language.isNullOrEmpty()) lang = language
        lastTextAt = now
        return true
    }

    /** 번역 조각 */
    fun output(piece: String, now: Long): Boolean {
        if (piece.isEmpty()) return false
        dst.append(piece)
        lastTextAt = now
        return true
    }

    /** 100ms 마다 불러요. 확정할 때가 됐으면 그 줄을 돌려주고 비워요. */
    fun tick(now: Long): Line? =
        if (!isEmpty && lastTextAt > 0 && now - lastTextAt > gapMs) flush() else null

    /** 지금 줄을 바로 확정 (멈춤 버튼 등). 비어 있으면 null */
    fun flush(): Line? {
        if (isEmpty) return null
        val line = current
        src.setLength(0); dst.setLength(0); lang = null; lastTextAt = 0
        return line.takeIf { it.source.isNotEmpty() || it.translated.isNotEmpty() }
    }
}
