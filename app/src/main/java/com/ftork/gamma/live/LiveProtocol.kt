package com.ftork.gamma.live

import org.json.JSONObject

/**
 * Gemini Live 번역(Live Translate) 웹소켓 메시지 만들기 · 읽기.
 * 안드로이드에 기대지 않는 순수 코드라 PC 단위 테스트로 확인해요.
 *
 * 공식 문서: https://ai.google.dev/gemini-api/docs/live-api/live-translate
 *  - 보내는 소리: 16kHz 모노 16비트 PCM, 100ms 조각, base64
 *  - 받는 소리: 24kHz 모노 16비트 PCM (지금은 쓰지 않고 휴대폰 음성으로 읽어요)
 *  - translationConfig.targetLanguageCode = 번역할 언어, echoTargetLanguage=false 면 이미 그 언어인 말은 조용히 넘어가요
 */
object LiveProtocol {
    const val ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    /** 문서 기준 기본 모델. 바뀌면 설정의 "실시간 번역 모델"에서 고쳐요. */
    const val DEFAULT_MODEL = "gemini-3.5-live-translate-preview"

    fun setup(model: String, targetLanguage: String): String {
        val generation = JSONObject()
            .put("responseModalities", org.json.JSONArray().put("AUDIO"))
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put("translationConfig", JSONObject()
                .put("targetLanguageCode", targetLanguage)
                .put("echoTargetLanguage", false))
        val setup = JSONObject()
            .put("model", if (model.startsWith("models/")) model else "models/$model")
            .put("generationConfig", generation)
        return JSONObject().put("setup", setup).toString()
    }

    /** base64 로 바꾼 100ms 소리 한 조각 */
    fun audio(base64Pcm: String): String =
        "{\"realtimeInput\":{\"audio\":{\"data\":\"$base64Pcm\",\"mimeType\":\"audio/pcm;rate=16000\"}}}"

    const val AUDIO_END = "{\"realtimeInput\":{\"audioStreamEnd\":true}}"

    /** 서버 메시지 하나에서 꺼낸 것 */
    data class Message(
        val setupComplete: Boolean = false,
        /** goAway: 곧 끊김 (남은 시간 글자, 예: "10s") */
        val goAway: String? = null,
        /** 원문 조각과 그 언어 (예: "vi") */
        val input: String? = null,
        val inputLang: String? = null,
        /** 번역 조각 */
        val output: String? = null,
        /** 번역 소리 바이트 수 (지연 재기용) */
        val audioBase64: List<String> = emptyList(),
        val turnComplete: Boolean = false,
        val error: String? = null,
    )

    fun parse(text: String): Message {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return Message(error = "알 수 없는 응답")
        if (m.has("setupComplete")) return Message(setupComplete = true)
        m.optJSONObject("goAway")?.let { return Message(goAway = it.optString("timeLeft", "")) }
        m.optJSONObject("error")?.let { return Message(error = it.optString("message", "오류")) }
        val c = m.optJSONObject("serverContent") ?: m
        val inT = c.optJSONObject("inputTranscription")
        val outT = c.optJSONObject("outputTranscription")
        val audio = ArrayList<String>()
        c.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data", "")
                    ?.takeIf { it.isNotEmpty() }?.let(audio::add)
            }
        }
        return Message(
            input = inT?.optString("text", "")?.takeIf { it.isNotEmpty() },
            inputLang = inT?.optString("languageCode", "")?.takeIf { it.isNotEmpty() },
            output = outT?.optString("text", "")?.takeIf { it.isNotEmpty() },
            audioBase64 = audio,
            turnComplete = c.optBoolean("turnComplete", false),
        )
    }

    /** "vi-VN" → "vi", "zh-Hans" → "zh" */
    fun shortLang(code: String?): String? =
        code?.substringBefore('-')?.substringBefore('_')?.lowercase()?.takeIf { it.isNotEmpty() }
}
