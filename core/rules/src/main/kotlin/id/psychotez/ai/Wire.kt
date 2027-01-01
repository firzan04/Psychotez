package id.psychotez.ai

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class Usage(val tokensIn: Int, val tokensOut: Int)

/** Why a model stopped. */
enum class Stop { DONE, TOO_LONG, REFUSED, BROKEN }
/** @property servedBy the model that really wrote it, which can be another one after a refusal */
data class Reply(val stop: Stop, val text: String, val usage: Usage, val servedBy: String? = null)

/** What to do about an error of a server. */
sealed interface Trouble {
    data class Final(val why: AiFailure) : Trouble
    /** Worth another try after the time that the server names. */
    data object Later : Trouble
}

private fun parse(body: String): JsonObject? = try { Json.parseToJsonElement(body) as? JsonObject } catch (_: SerializationException) { null }
private fun JsonElement?.obj() = this as? JsonObject
private fun JsonElement?.list() = (this as? JsonArray).orEmpty()
private fun JsonElement?.string() = (this as? JsonPrimitive)?.contentOrNull
private fun JsonElement?.int() = (this as? JsonPrimitive)?.intOrNull ?: 0

/** The Messages API of Anthropic. Keys travel in a header, and never in an address. */
object ClaudeWire {
    const val PATH = "/v1/messages"; const val MODELS = "/v1/models?limit=100"

    /** No temperature: this version of the API refuses it. Thinking counts as output, so the room is much larger than the answer. */
    fun request(p: AiPrompt, model: AiModel, maxTokens: Int = ROOM): JsonObject = buildJsonObject {
        put("model", model.id); put("max_tokens", maxTokens)
        model.fallbacks?.let { put("fallbacks", it) }
        putJsonArray("system") { addJsonObject { put("type", "text"); put("text", p.system); putJsonObject("cache_control") { put("type", "ephemeral") } } }
        putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", p.user) } }
        putJsonObject("output_config") { model.effort?.let { put("effort", it) }; putJsonObject("format") { put("type", "json_schema"); put("schema", p.schema) } }
    }
    const val ROOM = 4_000

    /** The reason for the end comes first. Only after a normal end does the last text block hold the whole JSON. */
    fun read(body: String): Reply? {
        val o = parse(body) ?: return null; val u = o["usage"].obj(); val usage = Usage(u?.get("input_tokens").int() + u?.get("cache_creation_input_tokens").int() + u?.get("cache_read_input_tokens").int(), u?.get("output_tokens").int())
        val stop = when (o["stop_reason"].string()) { "end_turn", "stop_sequence" -> Stop.DONE; "max_tokens", "model_context_window_exceeded" -> Stop.TOO_LONG; "refusal" -> Stop.REFUSED; else -> Stop.BROKEN }
        val text = o["content"].list().lastOrNull { it.obj()?.get("type").string() == "text" }.obj()?.get("text").string().orEmpty()
        return Reply(if (stop == Stop.DONE && text.isBlank()) Stop.BROKEN else stop, text, usage, o["model"].string())
    }
    fun trouble(status: Int, body: String): Trouble {
        val error = parse(body)?.get("error").obj()
        return when (status) {
            401 -> Trouble.Final(AiFailure.KEY_REFUSED); 402 -> Trouble.Final(AiFailure.NO_CREDIT); 403, 404 -> Trouble.Final(AiFailure.MODEL_UNKNOWN); 413 -> Trouble.Final(AiFailure.TOO_LONG)
            // A monthly limit that the user set at the provider. Waiting a few seconds does not help.
            429 -> if (error?.get("details").obj()?.get("error_code").string() == "enforced_spend_limit_reached") Trouble.Final(AiFailure.NO_CREDIT) else Trouble.Later
            in 500..599 -> Trouble.Later
            else -> Trouble.Final(AiFailure.BROKEN)
        }
    }
    fun models(body: String): List<String> = parse(body)?.get("data").list().mapNotNull { it.obj()?.get("id").string() }
}

/** generateContent of the Gemini API. */
object GeminiWire {
    fun path(model: String) = "/v1beta/models/$model:generateContent"; const val MODELS = "/v1beta/models?pageSize=200"

    fun request(p: AiPrompt, maxTokens: Int = ClaudeWire.ROOM): JsonObject = buildJsonObject {
        putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", p.system) } } }
        putJsonArray("contents") { addJsonObject { put("role", "user"); putJsonArray("parts") { addJsonObject { put("text", p.user) } } } }
        putJsonObject("generationConfig") { put("maxOutputTokens", maxTokens); putJsonObject("responseFormat") { putJsonObject("text") { put("mimeType", "application/json"); put("schema", p.schema) } } }
    }
    fun read(body: String): Reply? {
        val o = parse(body) ?: return null; val u = o["usageMetadata"].obj(); val usage = Usage(u?.get("promptTokenCount").int(), u?.get("candidatesTokenCount").int() + u?.get("thoughtsTokenCount").int())
        val first = o["candidates"].list().firstOrNull().obj() ?: return Reply(if (o["promptFeedback"].obj()?.get("blockReason") != null) Stop.REFUSED else Stop.BROKEN, "", usage, o["modelVersion"].string())
        val text = first["content"].obj()?.get("parts").list().mapNotNull { it.obj() }.filter { it["thought"].string() != "true" }.mapNotNull { it["text"].string() }.joinToString("")
        val stop = when (first["finishReason"].string()) { "STOP" -> Stop.DONE; "MAX_TOKENS" -> Stop.TOO_LONG; "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> Stop.REFUSED; else -> Stop.BROKEN }
        return Reply(if (stop == Stop.DONE && text.isBlank()) Stop.BROKEN else stop, text, usage, o["modelVersion"].string())
    }
    /** Google answers 400 to a key that is wrong, and says so only in the details. */
    fun trouble(status: Int, body: String): Trouble {
        val error = parse(body)?.get("error").obj(); val reasons = error?.get("details").list().mapNotNull { it.obj()?.get("reason").string() }
        return when {
            "API_KEY_INVALID" in reasons || "API_KEY_EXPIRED" in reasons || status == 401 -> Trouble.Final(AiFailure.KEY_REFUSED); status == 402 || "BILLING_DISABLED" in reasons -> Trouble.Final(AiFailure.NO_CREDIT)
            status == 403 || status == 404 -> Trouble.Final(AiFailure.MODEL_UNKNOWN); status == 413 -> Trouble.Final(AiFailure.TOO_LONG); status == 429 || status in 500..599 -> Trouble.Later; else -> Trouble.Final(AiFailure.BROKEN)
        }
    }
    fun models(body: String): List<String> = parse(body)?.get("models").list().mapNotNull { it.obj() }.filter { m -> m["supportedGenerationMethods"].list().any { it.string() == "generateContent" } }.mapNotNull { it["name"].string()?.removePrefix("models/") }
}

/** A server at home that speaks the language of OpenAI, such as Ollama, LM Studio, vLLM or llama-server. */
object HomeWire {
    const val PATH = "/v1/chat/completions"; const val MODELS = "/v1/models"

    /** @param strict asks the server to keep to the schema. Some servers only know the plain JSON mode and answer 400, so the schema also stands in the instruction. */
    fun request(p: AiPrompt, model: String, strict: Boolean, maxTokens: Int = ROOM): JsonObject = buildJsonObject {
        put("model", model); put("stream", false); put("temperature", 0.3); put("max_tokens", maxTokens)
        putJsonArray("messages") {
            addJsonObject { put("role", "system"); put("content", p.system + "\n\nAnswer only with JSON that fits this schema:\n" + p.schema) }
            addJsonObject { put("role", "user"); put("content", p.user) }
        }
        putJsonObject("response_format") { if (strict) { put("type", "json_schema"); putJsonObject("json_schema") { put("name", "answer"); put("strict", true); put("schema", p.schema) } } else put("type", "json_object") }
    }
    /** Models that think aloud need room for it. */
    const val ROOM = 3_000

    fun read(body: String): Reply? {
        val o = parse(body) ?: return null; val u = o["usage"].obj(); val usage = Usage(u?.get("prompt_tokens").int(), u?.get("completion_tokens").int()); val first = o["choices"].list().firstOrNull().obj() ?: return null
        val text = first["message"].obj()?.get("content").string().orEmpty(); return Reply(if (text.isBlank()) Stop.BROKEN else if (first["finish_reason"].string() == "length") Stop.TOO_LONG else Stop.DONE, text, usage, o["model"].string())
    }
    fun trouble(status: Int): Trouble = when (status) { 401, 403 -> Trouble.Final(AiFailure.KEY_REFUSED); 404 -> Trouble.Final(AiFailure.MODEL_UNKNOWN); 413 -> Trouble.Final(AiFailure.TOO_LONG); 429, in 500..599 -> Trouble.Later; else -> Trouble.Final(AiFailure.BROKEN) }
    fun models(body: String): List<String>? = parse(body)?.get("data")?.list()?.mapNotNull { it.obj()?.get("id").string() }
}
