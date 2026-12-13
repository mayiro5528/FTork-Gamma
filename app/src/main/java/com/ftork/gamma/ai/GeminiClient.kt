package com.ftork.gamma.ai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Gemini 글 모델 부르기 (번역 다듬기 · 사진 설명 · AI 비서에 써요). 모두 백그라운드 스레드에서 부르세요.
 *  - 키는 x-goog-api-key 헤더로 보내요 (주소에 남지 않게)
 *  - 고른 모델이 없으면(404) 기본 목록 → 목록에서 찾은 최신 flash-lite 순서로 바꿔 봐요
 *  - 키 문제(400·401·403)는 다른 모델로 넘어가지 않고 바로 알려요
 *  - 응답의 생각(thought) 부분은 버리고 본문만 돌려줘요
 */
class GeminiClient(
    private val key: () -> String,
    private val androidPackage: String? = null,
    private val androidCert: () -> String? = { null },
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build(),
) {
    class Failure(val code: Int, message: String) : IOException(message)

    /** 사용자가 고른 모델 (빈 값이면 기본 목록의 첫 번째) */
    @Volatile var chosen: String = DEFAULT_MODELS.first()
    @Volatile private var discovered: String? = null

    fun generate(system: String?, prompt: String, jpeg: ByteArray? = null): String {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (jpeg != null) parts.put(JSONObject().put("inline_data", JSONObject()
            .put("mime_type", "image/jpeg").put("data", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP))))
        val root = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        if (!system.isNullOrBlank()) root.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        val body = root.toString()

        val queue = LinkedHashSet<String>().apply { add(chosen); addAll(DEFAULT_MODELS); discovered?.let(::add) }.toMutableList()
        val failures = StringBuilder()
        var looked = false
        var i = 0
        while (i < queue.size) {
            val model = queue[i]
            try {
                return answer(post("models/$model:generateContent", body))
            } catch (e: Failure) {
                failures.append("$model ${e.code} ${e.message} / ")
                if (e.code in KEY_ERRORS) throw Failure(e.code, "Gemini 키 문제 · ${e.message}")
            } catch (e: IOException) {
                failures.append("$model 네트워크 ${e.javaClass.simpleName} / ")
            }
            if (i == queue.size - 1 && !looked && "404" in failures) {
                looked = true
                runCatching { newestFlashLite() }.getOrNull()?.takeIf { it !in queue }?.let { discovered = it; queue += it }
            }
            i++
        }
        throw IOException("Gemini 실패 · $failures")
    }

    /** 이 키로 쓸 수 있는 글 모델 (실시간·음성·그림 전용 모델은 빼요) */
    fun listModels(): List<String> {
        val reply = JSONObject(get("models?pageSize=200"))
        val arr = reply.optJSONArray("models") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { k ->
            val m = arr.getJSONObject(k)
            val name = m.optString("name").removePrefix("models/")
            val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
            name.takeIf { it.startsWith("gemini") && "generateContent" in methods && !EXCLUDE.containsMatchIn(it) }
        }.sorted()
    }

    /** 아주 짧은 질문으로 응답 시간(ms) 재기. 실패하면 음수(HTTP 코드) */
    fun measure(model: String): Long {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", "1+1=? 숫자만"))))).toString()
        val t = System.nanoTime()
        return try { post("models/$model:generateContent", body); (System.nanoTime() - t) / 1_000_000 }
        catch (e: Failure) { -e.code.toLong().coerceAtLeast(1) }
        catch (e: IOException) { -1 }
    }

    private fun newestFlashLite(): String? = listModels().filter { "flash-lite" in it && "preview" !in it }.maxOrNull()

    private fun request(path: String) = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/$path")
        .header("x-goog-api-key", key().trim().ifEmpty { throw Failure(0, "Gemini 키가 없어요") })
        .apply {
            androidPackage?.let { header("X-Android-Package", it) }
            androidCert()?.let { header("X-Android-Cert", it.replace(":", "")) }
        }

    private fun post(path: String, json: String): String =
        call(request(path).post(json.toRequestBody(JSON)).build())

    private fun get(path: String): String = call(request(path).get().build())

    private fun call(req: Request): String = http.newCall(req).execute().use { r ->
        val text = r.body?.string().orEmpty()
        if (!r.isSuccessful) throw Failure(r.code, errorMessage(text))
        text
    }

    companion object {
        /** 빠르고 싼 순서. 바뀌면 설정에서 모델을 골라요. */
        val DEFAULT_MODELS = listOf("gemini-3.5-flash-lite", "gemini-flash-lite-latest")
        private val KEY_ERRORS = setOf(0, 400, 401, 403)
        private val EXCLUDE = Regex("live|tts|image|audio|embedding|robotics|computer-use|translate")
        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun errorMessage(json: String): String =
            runCatching { JSONObject(json).getJSONObject("error").optString("message") }.getOrNull()?.take(160) ?: ""

        /** 본문만 (생각 부분 빼고). 비어 있으면 오류 */
        fun answer(json: String): String {
            val c = JSONObject(json).optJSONArray("candidates")?.optJSONObject(0)
                ?: throw IOException("Gemini 가 답을 주지 않았어요")
            val parts = c.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            val out = (0 until parts.length()).map { parts.getJSONObject(it) }
                .filter { !it.optBoolean("thought", false) }.joinToString("") { it.optString("text") }.trim()
            if (out.isEmpty()) throw IOException("Gemini 답이 비어 있어요")
            return out
        }
    }
}
