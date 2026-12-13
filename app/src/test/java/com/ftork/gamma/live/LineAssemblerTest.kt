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
}
