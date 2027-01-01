package id.psychotez.ai

import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * One model of a provider, with its price in dollars for a million tokens.
 * @property beta names that Anthropic wants in a header when something newer is used
 * @property fallbacks lets Anthropic ask another model after a refusal. Not every model has that
 * @property live for a spoken conversation, and not for text
 */
@Serializable data class AiModel(
    val id: String, val provider: String, val default: Boolean = false, val usdIn: Double = 0.0, val usdOut: Double = 0.0, val effort: String? = null, val beta: List<String> = emptyList(), val fallbacks: String? = null,
    val live: Boolean = false, val usdPerMinuteIn: Double = 0.0, val usdPerMinuteOut: Double = 0.0, val name: String = id,
    /** The provider may keep requests of this model for 30 days. */
    val kept: Boolean = false,
) {
    fun cost(u: Usage) = (u.tokensIn * usdIn + u.tokensOut * usdOut) / 1_000_000
    fun cost(secondsIn: Int, secondsOut: Int) = (secondsIn * usdPerMinuteIn + secondsOut * usdPerMinuteOut) / 60
}
@Serializable data class AiProviderInfo(val base: String, val version: String)

/** The file `ai_models.json`. The user can change their own copy of it, which is then [edited]. */
@Serializable data class AiModels(val v: Int = 1, val checkedOn: String, val providers: Map<String, AiProviderInfo>, val models: List<AiModel>, val edited: Boolean = false) {
    fun of(place: AiPlace, live: Boolean = false) = models.filter { it.provider == place.provider && it.live == live }
    fun default(place: AiPlace, live: Boolean = false) = of(place, live).let { l -> l.find { it.default } ?: l.firstOrNull() }
    fun find(id: String) = models.find { it.id == id }
    fun info(place: AiPlace) = place.provider?.let { providers[it] }
    fun write(): String = writer.encodeToString(serializer(), this)

    companion object {
        private val writer = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = false }
        /** Null when the text is not such a file, or when it would send a key over an open line. */
        fun read(text: String): AiModels? = try { writer.decodeFromString(serializer(), text).takeIf { m -> m.models.isNotEmpty() && m.providers.values.all { it.base.startsWith("https://") } && m.models.all { it.id.matches(Regex("[A-Za-z0-9._:/-]{1,100}")) && it.usdIn >= 0 && it.usdOut >= 0 } } } catch (_: SerializationException) { null } catch (_: IllegalArgumentException) { null }
        val shipped: AiModels by lazy { checkNotNull(read(checkNotNull(AiModels::class.java.getResourceAsStream("/ai/ai_models.json")).bufferedReader().use { it.readText() })) }
    }
}
val AiPlace.provider: String? get() = when (this) { AiPlace.CLAUDE -> "anthropic"; AiPlace.GEMINI -> "gemini"; else -> null }

/** The address of a computer at home. Requests to it are not encrypted, so it must be inside the home. */
data class HomeAddress(val host: String, val port: Int) {
    val base get() = "http://" + (if (':' in host) "[$host]" else host) + ":$port"
    override fun toString() = (if (':' in host) "[$host]" else host) + ":$port"

    companion object {
        /** Reads what people type: with or without http, a path or a port. */
        fun read(text: String): HomeAddress? {
            val t = text.trim().removePrefix("http://").substringBefore('/'); if (t.isEmpty() || t.startsWith("https")) return null
            val six = Regex("^\\[([0-9A-Fa-f:.%a-z]+)](?::(\\d{1,5}))?$").find(t); val (host, port) = if (six != null) six.groupValues[1] to six.groupValues[2] else if (t.count { it == ':' } > 1) t to "" else t.substringBefore(':') to t.substringAfter(':', "")
            val number = if (port.isEmpty()) 11434 else port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            return HomeAddress(host, number).takeIf { six != null || ':' in host || host.matches(Regex("[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?")) }
        }

        /** The private ranges of IPv4 and IPv6, and the phone itself. */
        fun isPrivate(a: InetAddress): Boolean {
            val b = a.address.map { it.toInt() and 0xFF }
            if (a is Inet4Address) return b[0] == 10 || b[0] == 172 && b[1] in 16..31 || b[0] == 192 && b[1] == 168 || b[0] == 169 && b[1] == 254 || b[0] == 127
            return b[0] and 0xFE == 0xFC || b[0] == 0xFE && b[1] and 0xC0 == 0x80 || a.isLoopbackAddress
        }
    }
}
