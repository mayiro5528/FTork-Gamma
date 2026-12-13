package com.ftork.gamma.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveProtocolTest {
    @Test fun setupHasTranslationConfigInsideGenerationConfig() {
        val s = JSONObject(LiveProtocol.setup("gemini-x", "ko")).getJSONObject("setup")
        assertEquals("models/gemini-x", s.getString("model"))
        val g = s.getJSONObject("generationConfig")
        assertEquals("AUDIO", g.getJSONArray("responseModalities").getString(0))
        assertTrue(g.has("inputAudioTranscription"))
        assertTrue(g.has("outputAudioTranscription"))
        val t = g.getJSONObject("translationConfig")
        assertEquals("ko", t.getString("targetLanguageCode"))
        assertFalse(t.getBoolean("echoTargetLanguage"))
        assertEquals("models/m", JSONObject(LiveProtocol.setup("models/m", "vi")).getJSONObject("setup").getString("model"))
    }

    @Test fun audioMessageIsValidJson() {
        val a = JSONObject(LiveProtocol.audio("AAAA")).getJSONObject("realtimeInput").getJSONObject("audio")
        assertEquals("AAAA", a.getString("data"))
        assertEquals("audio/pcm;rate=16000", a.getString("mimeType"))
        assertTrue(JSONObject(LiveProtocol.AUDIO_END).getJSONObject("realtimeInput").getBoolean("audioStreamEnd"))
    }

    @Test fun parsesServerMessages() {
        assertTrue(LiveProtocol.parse("{\"setupComplete\":{}}").setupComplete)
        assertEquals("10s", LiveProtocol.parse("{\"goAway\":{\"timeLeft\":\"10s\"}}").goAway)
        val m = LiveProtocol.parse("""{"serverContent":{"inputTranscription":{"text":"Xin chào","languageCode":"vi-VN"},
            "outputTranscription":{"text":"안녕하세요"},"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"QUJD"}}]},
            "turnComplete":true}}""")
        assertEquals("Xin chào", m.input)
        assertEquals("vi-VN", m.inputLang)
        assertEquals("안녕하세요", m.output)
        assertEquals(listOf("QUJD"), m.audioBase64)
        assertTrue(m.turnComplete)
        assertNotNull(LiveProtocol.parse("not json").error)
        assertEquals("quota", LiveProtocol.parse("{\"error\":{\"message\":\"quota\"}}").error)
    }

    @Test fun shortLang() {
        assertEquals("vi", LiveProtocol.shortLang("vi-VN"))
        assertEquals("zh", LiveProtocol.shortLang("zh_Hans"))
        assertEquals(null, LiveProtocol.shortLang(""))
    }
}
