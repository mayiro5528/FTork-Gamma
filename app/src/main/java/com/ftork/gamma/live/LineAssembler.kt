package com.ftork.gamma.live

/**
 * Live 번역의 원문·번역 조각을 한 줄로 모으고, 언제 줄을 확정할지 정해요.
 *
 * 규칙
 *  1. 마지막 글자 조각 이후 [gapMs] 동안 새 글자가 없으면 확정.
 *  2. 원문만 있고 번역이 아직 없으면 [waitTranslationMs] 까지 기다려요.
 *     번역은 원문보다 늦게 오고, 서버가 가끔 몇 초씩 멈췄다가 몰아서 보내요. 그래도 원문과 번역이 따로 쪼개지지 않게.
 *  3. 말하는 언어가 바뀌면(베트남어 → 한국어) 앞 줄을 끊어요. 앞 줄 번역이 아직 안 왔으면
 *     그 줄을 "번역 대기"로 잡아 두고, 그다음에 오는 번역 조각은 그 줄에 붙여요 (번역은 말한 순서대로 오니까요).
 *
 * 안드로이드에 기대지 않아 PC 단위 테스트로 확인해요.
 */
class LineAssembler(
    private val gapMs: Long = 1600,
    /** 이 연결의 번역 목표 언어 (예: "ko"). 이 언어로 한 말은 번역이 안 나오니 기다리지 않아요 */
    private val target: String? = null,
    private val waitTranslationMs: Long = 10_000,
) {

    data class Line(val source: String, val translated: String, val lang: String?)

    private class Part {
        val src = StringBuilder()
        val dst = StringBuilder()
        var lang: String? = null
        var lastAt = 0L
        val empty get() = src.isBlank() && dst.isBlank()
        fun line() = Line(src.toString().trim(), dst.toString().trim(), lang)
    }

    private var cur = Part()
    /** 언어가 바뀌어 끊었지만 번역을 아직 기다리는 앞 줄 */
    private var held: Part? = null
    private val ready = ArrayDeque<Line>()

    val isEmpty: Boolean get() = cur.empty && held == null && ready.isEmpty()

    /** 화면에 띄울 확정 전 줄 (번역이 들어오는 줄이 먼저) */
    val current: Line get() = (held ?: cur).line()

    /** 원문 조각. 줄이 바뀌었으면 true */
    fun input(piece: String, language: String?, now: Long): Boolean {
        if (piece.isEmpty()) return false
        if (!language.isNullOrEmpty() && cur.src.isNotBlank() && cur.lang != null && base(cur.lang) != base(language)) {
            val waiting = cur.dst.isBlank() && !isTarget(cur.lang)
            if (waiting && held == null) held = cur else push(cur)
            cur = Part()
        }
        cur.src.append(piece)
        if (!language.isNullOrEmpty()) cur.lang = language
        cur.lastAt = now
        return true
    }

    /** 번역 조각 */
    fun output(piece: String, now: Long): Boolean {
        if (piece.isEmpty()) return false
        val p = held ?: cur
        p.dst.append(piece)
        p.lastAt = now
        return true
    }

    /** 100ms 마다 불러요. 확정할 줄이 있으면 하나 돌려줘요 (여러 개면 다음 tick 에서) */
    fun tick(now: Long): Line? {
        ready.removeFirstOrNull()?.let { return it }
        held?.let { h ->
            val quiet = now - h.lastAt
            if ((h.dst.isNotBlank() && quiet > gapMs) || quiet > waitTranslationMs) { held = null; return h.line() }
            return null // 앞 줄이 끝나기 전에는 지금 줄을 확정하지 않아요 (순서 유지)
        }
        if (cur.empty || cur.lastAt == 0L) return null
        val quiet = now - cur.lastAt
        if (quiet <= gapMs) return null
        val waitingTranslation = cur.dst.isBlank() && !isTarget(cur.lang)
        return if (!waitingTranslation || quiet > waitTranslationMs) take() else null
    }

    /** 남은 줄을 하나씩 바로 확정 (멈춤 버튼 등). 없으면 null */
    fun flush(): Line? {
        ready.removeFirstOrNull()?.let { return it }
        held?.let { held = null; if (!it.empty) return it.line() }
        return if (cur.empty) null.also { cur = Part() } else take()
    }

    private fun take(): Line? {
        val line = cur.line(); cur = Part()
        return line.takeIf { it.source.isNotEmpty() || it.translated.isNotEmpty() }
    }

    private fun push(p: Part) { if (!p.empty) ready.addLast(p.line()) }

    private fun base(code: String?) = code?.substringBefore('-')?.substringBefore('_')?.lowercase()

    private fun isTarget(lang: String?): Boolean {
        val t = target ?: return false
        return base(lang) == base(t)
    }
}
