package com.ftork.gamma.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LineAssemblerTest {
    @Test fun joinsPiecesUntilGap() {
        val a = LineAssembler(gapMs = 1600)
        a.input("Xin ", "vi-VN", 1000)
        a.input("chào", null, 1200)
        a.output("안녕", 1300)
        a.output("하세요", 1500)
        assertNull(a.tick(2000))
        assertNull(a.tick(3100)) // 1600ms 정확히 = 아직
        val line = a.tick(3101)!!
        assertEquals("Xin chào", line.source)
        assertEquals("안녕하세요", line.translated)
        assertEquals("vi-VN", line.lang)
        assertNull(a.tick(9000))
    }

    @Test fun newTextKeepsLineOpen() {
        val a = LineAssembler(gapMs = 1000)
        a.input("one", "en", 0)
        a.output("하나", 900)
        assertNull(a.tick(1800))
        assertEquals("하나", a.tick(1901)!!.translated)
    }

    @Test fun flushReturnsNullWhenEmpty() {
        val a = LineAssembler()
        assertNull(a.flush())
        a.input("  ", "en", 10)
        assertNull(a.flush()) // 공백만 있으면 줄 없음
        assertNull(a.tick(100000))
    }

    @Test fun waitsForLateTranslation() {
        val a = LineAssembler(gapMs = 1600, target = "ko", waitTranslationMs = 10_000)
        a.input("Xin chào", "vi-VN", 1000)
        assertNull(a.tick(6000)) // 번역이 아직 없어서 기다려요
        a.output("안녕하세요", 7000)
        val line = a.tick(8700)!!
        assertEquals("Xin chào", line.source)
        assertEquals("안녕하세요", line.translated)
    }

    @Test fun givesUpWaitingAfterLimit() {
        val a = LineAssembler(gapMs = 1600, target = "ko", waitTranslationMs = 10_000)
        a.input("Xin chào", "vi", 1000)
        assertNull(a.tick(10_000))
        assertEquals("", a.tick(11_001)!!.translated)
    }

    @Test fun targetLanguageSpeechDoesNotWait() {
        val a = LineAssembler(gapMs = 1600, target = "ko")
        a.input("감사합니다", "ko-KR", 1000)
        assertEquals("감사합니다", a.tick(2601)!!.source)
    }

    @Test fun languageSwitchKeepsLateTranslationWithItsLine() {
        val a = LineAssembler(gapMs = 1600, target = "ko")
        a.input("Xin chào", "vi", 1000)
        a.input("감사합니다", "ko", 2000) // 베트남어 번역이 오기 전에 한국어로 바뀜
        a.output("안녕하세요", 3000) // 늦게 온 번역은 앞 줄(베트남어) 것
        assertNull(a.tick(4000))
        val first = a.tick(4700)!!
        assertEquals("Xin chào", first.source)
        assertEquals("안녕하세요", first.translated)
        val second = a.tick(4800)!!
        assertEquals("감사합니다", second.source)
        assertEquals("", second.translated)
    }

    @Test fun flushReturnsAllPendingLines() {
        val a = LineAssembler(gapMs = 1600, target = "ko")
        a.input("Xin chào", "vi", 1000)
        a.input("감사합니다", "ko", 2000)
        assertEquals("Xin chào", a.flush()!!.source)
        assertEquals("감사합니다", a.flush()!!.source)
        assertNull(a.flush())
    }
}
