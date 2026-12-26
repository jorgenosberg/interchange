package io.github.jorgenosberg.interchange

import java.io.ByteArrayOutputStream

// RFC 3986 appendix B. Matches any string, so a messy link never throws.
private val URL_PARTS = Regex("""^(?:([^:/?#]+):)?(?://([^/?#]*))?([^?#]*)(?:\?([^#]*))?(?:#(.*))?$""", RegexOption.DOT_MATCHES_ALL)

data class QueryItem(val name: String, val value: String?)

class LinkUrl(val raw: String) {
    val scheme: String
    val host: String
    val path: String

    init {
        // Browsers read "\" as "/" in web links. Without this, https://a.com\@b.com would look like b.com.
        val cut = raw.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) raw.length else it }
        val m = URL_PARTS.find(raw.substring(0, cut).replace('\\', '/'))
        scheme = m?.groupValues?.get(1).orEmpty()
        var h = m?.groupValues?.get(2).orEmpty().substringAfterLast('@')
        h = if (h.startsWith("[")) h.drop(1).substringBefore(']') else h.substringBefore(':')
        host = percentDecode(h)
        // Same as Swift's URL.path: decoded, without a trailing slash.
        val p = percentDecode(m?.groupValues?.get(3).orEmpty())
        path = if (p.length > 1) p.removeSuffix("/") else p
    }

    private val queryStart: Int
        get() {
            val q = raw.indexOf('?')
            val hash = raw.indexOf('#')
            return if (q >= 0 && (hash < 0 || q < hash)) q else -1
        }

    /** The query as written, or null when there is none. */
    val rawQuery: String?
        get() = queryStart.takeIf { it >= 0 }?.let { raw.substring(it + 1).substringBefore('#') }

    val queryItems: List<QueryItem>
        get() = rawQuery?.split('&')?.map {
            val eq = it.indexOf('=')
            if (eq < 0) QueryItem(percentDecode(it), null)
            else QueryItem(percentDecode(it.substring(0, eq)), percentDecode(it.substring(eq + 1)))
        }.orEmpty()

    /** The same link with another query. Null drops the "?" too. */
    fun withRawQuery(query: String?): LinkUrl {
        val q = queryStart
        if (q < 0) return this
        val fragment = raw.indexOf('#').let { if (it < 0) "" else raw.substring(it) }
        return LinkUrl(raw.substring(0, q) + (query?.let { "?$it" } ?: "") + fragment)
    }
}

/** Decodes %XX as UTF-8. Anything malformed is left as written. */
fun percentDecode(s: String): String {
    if ('%' !in s) return s
    val out = ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val hi = if (s[i] == '%' && i + 2 < s.length) Character.digit(s[i + 1], 16) else -1
        val lo = if (hi >= 0) Character.digit(s[i + 2], 16) else -1
        if (lo >= 0) {
            out.write(hi * 16 + lo)
            i += 3
        } else {
            val n = Character.charCount(s.codePointAt(i))
            out.write(s.substring(i, i + n).toByteArray())
            i += n
        }
    }
    return out.toString("UTF-8")
}

private val WEB_LINK = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

/** The first web link in shared text, without the punctuation of the sentence around it. */
fun firstLink(text: String): String? {
    var link = WEB_LINK.find(text)?.value ?: return null
    while (link.isNotEmpty()) {
        val last = link.last()
        val unbalanced = last == ')' && link.count { it == ')' } > link.count { it == '(' }
        if (last in ".,;:!?'”’]}" || unbalanced) link = link.dropLast(1) else break
    }
    return link
}
