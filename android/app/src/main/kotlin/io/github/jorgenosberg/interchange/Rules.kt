package io.github.jorgenosberg.interchange

import java.text.Normalizer
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

// Port of Sources/Interchange/Rules.swift. Same JSON shape.

enum class Field(val key: String, val label: String, val placeholder: String) {
    URL("url", "URL", "https://example.com/…"),
    HOST("host", "Host", "jira.example.com"),
    DOMAIN("domain", "Domain", "example.com"),
    SUBDOMAIN("subdomain", "Subdomain", "jira"),
    PATH("path", "Path", "/orgs/acme"),
    QUERY_PARAM("queryParam", "Query parameter", "key or key=value"),
    SCHEME("scheme", "Scheme", "https"),
    SOURCE_APP("sourceApp", "Source app", "com.Slack");

    val operators: List<Op>
        get() = if (this == DOMAIN || this == QUERY_PARAM) listOf(Op.EQUALS) else Op.entries
}

enum class Op(val key: String) {
    CONTAINS("contains"), EQUALS("equals"), STARTS_WITH("startsWith"), ENDS_WITH("endsWith"), REGEX("regex");

    fun label(field: Field): String = when {
        field == Field.DOMAIN -> "is or under"
        field == Field.QUERY_PARAM -> "has"
        else -> when (this) {
            CONTAINS -> "contains"
            EQUALS -> "is"
            STARTS_WITH -> "starts with"
            ENDS_WITH -> "ends with"
            REGEX -> "matches regex"
        }
    }
}

data class Rule(
    val field: Field = Field.DOMAIN,
    val op: Op = Op.EQUALS,
    val value: String = "",
    /** A Target.id, or CHOOSER_TARGET to show the chooser for matching links. */
    val target: String = "",
    val enabled: Boolean = true,
    val privateWindow: Boolean = false,
    /** Only for editing lists; not stored. */
    val id: String = UUID.randomUUID().toString(),
) {
    val regexError: String?
        get() {
            if (op != Op.REGEX || op !in this.field.operators || value.isEmpty()) return null
            return if (runCatching { Regex(value) }.isSuccess) null else "Invalid regular expression"
        }
}

private val prettyJson = Json { prettyPrint = true }

fun decodeRules(text: String): List<Rule> = runCatching {
    (Json.parseToJsonElement(text) as JsonArray).map { element ->
        val o = element as JsonObject
        fun string(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        fun bool(key: String) = (o[key] as? JsonPrimitive)?.booleanOrNull
        Rule(
            field = Field.entries.firstOrNull { it.key == string("field") } ?: Field.URL,
            op = Op.entries.firstOrNull { it.key == string("op") } ?: Op.CONTAINS,
            value = string("value").orEmpty(),
            target = string("target").orEmpty(),
            enabled = bool("enabled") ?: true,
            privateWindow = bool("privateWindow") ?: false,
        )
    }
}.getOrDefault(emptyList())

fun encodeRules(rules: List<Rule>): String = prettyJson.encodeToString(
    JsonArray.serializer(),
    buildJsonArray {
        for (r in rules) add(buildJsonObject {
            put("enabled", r.enabled)
            put("field", r.field.key)
            put("op", r.op.key)
            put("value", r.value)
            put("target", r.target)
            put("privateWindow", r.privateWindow)
        })
    },
)

// Matching (pure, no UI)

data class LinkContext(val url: LinkUrl, val sourceId: String? = null, val sourceName: String? = null)

private val MARKS = Regex("\\p{Mn}+")
private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

fun compare(subject: String, op: Op, value: String): Boolean {
    val v = if (op == Op.REGEX) value else value.trim()
    if (v.isEmpty()) return false
    return when (op) {
        Op.CONTAINS -> fold(v) in fold(subject)
        Op.EQUALS -> fold(subject) == fold(v)
        Op.STARTS_WITH -> fold(subject).startsWith(fold(v))
        Op.ENDS_WITH -> fold(subject).endsWith(fold(v))
        Op.REGEX -> runCatching { Regex(v, RegexOption.IGNORE_CASE).containsMatchIn(subject) }.getOrDefault(false)
    }
}

/**
 * Labels left of the registrable domain. Without a public suffix list, this assumes two labels
 * (three for common country forms like example.co.uk).
 */
fun subdomain(host: String): String {
    val labels = host.split('.').filter { it.isNotEmpty() }
    if (labels.all { it.toIntOrNull() != null }) return "" // IPv4
    var keep = 2
    if (labels.size >= 2 && labels.last().length == 2 &&
        labels[labels.size - 2] in listOf("co", "com", "org", "net", "gov", "ac", "edu")
    ) keep = 3
    return if (labels.size > keep) labels.dropLast(keep).joinToString(".") else ""
}

fun matches(rule: Rule, ctx: LinkContext): Boolean {
    val host = ctx.url.host.lowercase().removeSuffix(".")
    val v = rule.value.trim()
    return when (rule.field) {
        Field.URL -> compare(ctx.url.raw, rule.op, rule.value)
        Field.HOST -> compare(host, rule.op, rule.value)
        Field.SUBDOMAIN -> compare(subdomain(host), rule.op, rule.value)
        Field.PATH -> compare(ctx.url.path, rule.op, rule.value)
        Field.SCHEME -> compare(ctx.url.scheme, rule.op, rule.value)
        Field.DOMAIN -> {
            val d = v.lowercase().trimStart('*', '.')
            d.isNotEmpty() && (host == d || host.endsWith(".$d")) // dot boundary: not "notacme.no"
        }
        Field.QUERY_PARAM -> {
            if (v.isEmpty()) return false
            val name = v.substringBefore('=')
            val wanted = if ('=' in v) v.substringAfter('=') else null
            ctx.url.queryItems.any {
                it.name.equals(name, ignoreCase = true) &&
                    (wanted == null || it.value.orEmpty().equals(wanted, ignoreCase = true))
            }
        }
        Field.SOURCE_APP -> listOfNotNull(ctx.sourceId, ctx.sourceName).any { compare(it, rule.op, rule.value) }
    }
}

/** Index of the first enabled rule that matches and that `canRoute` accepts, or null. */
fun firstMatch(rules: List<Rule>, ctx: LinkContext, canRoute: (Rule) -> Boolean = { true }): Int? =
    rules.indexOfFirst { it.enabled && matches(it, ctx) && canRoute(it) }.takeIf { it >= 0 }

/** How a browser can open a link privately. */
enum class PrivateMode(val label: String?) {
    NONE(null),
    FIREFOX("Private"),
    /** A Chrome-style Custom Tab whose data is deleted when it closes. Not the same as incognito. */
    EPHEMERAL("Temporary tab"),
}

/** An installed browser. The id is its package name. */
data class Target(val id: String, val title: String, val privateMode: PrivateMode = PrivateMode.NONE) {
    val canPrivate get() = privateMode != PrivateMode.NONE
}

/** Rule target meaning "show the chooser". */
const val CHOOSER_TARGET = "__chooser__"

sealed interface Decision {
    val rule: Int?

    /** `rule` is null for the fallback. */
    data class Open(val target: Target, val private: Boolean, override val rule: Int?) : Decision
    data class Chooser(override val rule: Int?) : Decision
}

fun decide(
    rules: List<Rule>,
    ctx: LinkContext,
    targets: List<Target>,
    fallbackTarget: String? = null,
    fallbackPrivate: Boolean = false,
): Decision {
    fun resolve(id: String) = targets.firstOrNull { it.id == id }
    val i = firstMatch(rules, ctx) { it.target == CHOOSER_TARGET || resolve(it.target) != null }
    if (i != null) {
        if (rules[i].target == CHOOSER_TARGET) return Decision.Chooser(i)
        resolve(rules[i].target)?.let { return Decision.Open(it, rules[i].privateWindow && it.canPrivate, i) }
    }
    fallbackTarget?.let(::resolve)?.let { return Decision.Open(it, fallbackPrivate && it.canPrivate, null) }
    return Decision.Chooser(null)
}

// Tracking cleanup

private val trackingParams = setOf(
    "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid", "li_fat_id",
    "igshid", "mc_eid", "mc_cid", "_hsenc", "_hsmi", "mkt_tok", "ref_src", "ref_url", "vero_id", "oly_enc_id", "oly_anon_id",
)

/** Removes known tracking query parameters. The rest of the link stays exactly as written. */
fun cleanTracking(url: LinkUrl): LinkUrl {
    val parts = url.rawQuery?.split('&') ?: return url
    val kept = parts.filter {
        val name = percentDecode(it.substringBefore('=')).lowercase()
        !(name.startsWith("utm_") || name in trackingParams)
    }
    if (kept.size == parts.size) return url
    return url.withRawQuery(kept.takeIf { it.isNotEmpty() }?.joinToString("&"))
}
