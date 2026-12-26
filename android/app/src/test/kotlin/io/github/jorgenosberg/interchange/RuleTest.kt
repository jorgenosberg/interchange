package io.github.jorgenosberg.interchange

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleTest {
    private fun ctx(s: String, src: String? = null) = LinkContext(LinkUrl(s), src)
    private fun rule(f: Field, o: Op, v: String, enabled: Boolean = true) = Rule(f, o, v, "t", enabled)

    @Test fun roundTrip() {
        val back = decodeRules(encodeRules(listOf(Rule(Field.HOST, Op.ENDS_WITH, ".acme.no", "a", privateWindow = true)))).single()
        assertEquals(Field.HOST, back.field)
        assertEquals(Op.ENDS_WITH, back.op)
        assertEquals(".acme.no", back.value)
        assertTrue(back.privateWindow)
    }

    @Test fun readsMacRulesAndToleratesBadInput() {
        val r = decodeRules("""[{"field":"host","op":"is","value":"a","target":"t"}]""").single()
        assertFalse(r.privateWindow)
        assertTrue(r.enabled)
        assertEquals(Op.CONTAINS, r.op)
        assertTrue(decodeRules("not json").isEmpty())
    }

    @Test fun domainDotBoundary() {
        val r = rule(Field.DOMAIN, Op.EQUALS, "acme.no")
        assertTrue(matches(r, ctx("https://acme.no/x")))
        assertTrue(matches(r, ctx("https://jira.acme.no/x")))
        assertFalse(matches(r, ctx("https://notacme.no/x")))
        assertTrue(matches(rule(Field.DOMAIN, Op.EQUALS, "*.Acme.no"), ctx("https://a.b.acme.no")))
    }

    @Test fun subdomains() {
        assertEquals("jira", subdomain("jira.acme.no"))
        assertEquals("a.b", subdomain("a.b.acme.no"))
        assertEquals("", subdomain("acme.no"))
        assertEquals("www", subdomain("www.bbc.co.uk"))
        assertEquals("", subdomain("10.0.0.1"))
        assertTrue(matches(rule(Field.SUBDOMAIN, Op.EQUALS, "jira"), ctx("https://jira.acme.no")))
        assertFalse(matches(rule(Field.SUBDOMAIN, Op.EQUALS, "jira"), ctx("https://acme.no")))
    }

    @Test fun pathAndScheme() {
        val r = rule(Field.PATH, Op.STARTS_WITH, "/orgs/acme")
        assertTrue(matches(r, ctx("https://github.com/orgs/acme/repos")))
        assertFalse(matches(r, ctx("https://github.com/other")))
        assertTrue(matches(rule(Field.SCHEME, Op.EQUALS, "http"), ctx("http://example.com")))
    }

    @Test fun pathIsDecodedWithoutTrailingSlash() {
        assertTrue(matches(rule(Field.PATH, Op.EQUALS, "/a b/ø"), ctx("https://x.com/a%20b/%C3%B8/")))
        assertEquals("/", LinkUrl("https://x.com/").path)
    }

    @Test fun hostParsing() {
        assertEquals("acme.no", LinkUrl("https://user:pw@acme.no:8080/x").host)
        assertEquals("::1", LinkUrl("http://[::1]:3000/").host)
        assertEquals("evil.com", LinkUrl("""https://evil.com\@acme.no/""").host)
        assertEquals("evil.com", LinkUrl("https://evil.com?next=@acme.no").host)
    }

    @Test fun messyLinksDoNotThrow() {
        assertEquals("x.com", LinkUrl("https://x.com/a|b{c} d?q=100%&r=%zz#<>").host)
        assertEquals(listOf(QueryItem("q", "100%"), QueryItem("r", "%zz")), LinkUrl("https://x.com/?q=100%&r=%zz").queryItems)
    }

    @Test fun queryParam() {
        assertTrue(matches(rule(Field.QUERY_PARAM, Op.EQUALS, "tenant"), ctx("https://x.com/?tenant=a")))
        assertTrue(matches(rule(Field.QUERY_PARAM, Op.EQUALS, "tenant=A"), ctx("https://x.com/?foo=1&tenant=a")))
        assertFalse(matches(rule(Field.QUERY_PARAM, Op.EQUALS, "tenant=b"), ctx("https://x.com/?tenant=a")))
        assertFalse(matches(rule(Field.QUERY_PARAM, Op.EQUALS, "tenant"), ctx("https://x.com/")))
        assertFalse(matches(rule(Field.QUERY_PARAM, Op.EQUALS, "tenant"), ctx("https://x.com/#?tenant=a")))
    }

    @Test fun regex() {
        assertTrue(matches(rule(Field.URL, Op.REGEX, """^https://[a-z]+\.acme\.no/"""), ctx("https://jira.acme.no/a")))
        val bad = rule(Field.URL, Op.REGEX, "([")
        assertFalse(matches(bad, ctx("https://x.com/([")))
        assertNotNull(bad.regexError)
    }

    @Test fun sourceApp() {
        val r = rule(Field.SOURCE_APP, Op.EQUALS, "com.Slack")
        assertTrue(matches(r, ctx("https://x.com", "com.Slack")))
        assertFalse(matches(r, ctx("https://x.com", "com.google.android.gm")))
        assertFalse(matches(r, ctx("https://x.com")))
    }

    @Test fun orderDisabledAndEmpty() {
        val rules = listOf(
            rule(Field.HOST, Op.EQUALS, "a.com", enabled = false),
            rule(Field.URL, Op.CONTAINS, ""),
            rule(Field.URL, Op.CONTAINS, "a.com"),
            rule(Field.URL, Op.CONTAINS, "a"),
        )
        assertEquals(2, firstMatch(rules, ctx("https://a.com")))
        assertNull(firstMatch(rules, ctx("https://zzz.org")))
        assertEquals(3, firstMatch(rules, ctx("https://a.com")) { it.value != "a.com" })
    }

    @Test fun decisions() {
        val a = Target("a", "a", PrivateMode.FIREFOX)
        val b = Target("b", "b")
        val rules = listOf(
            Rule(value = "x.com", target = CHOOSER_TARGET),
            Rule(value = "y.com", target = "a", privateWindow = true),
            Rule(value = "z.com", target = "b", privateWindow = true),
        )
        fun d(u: String, fb: String? = null, r: List<Rule> = rules) = decide(r, ctx(u), listOf(a, b), fb, true)

        assertEquals(Decision.Chooser(0), d("https://x.com", "a"))
        assertEquals(Decision.Open(a, true, 1), d("https://y.com"))
        assertEquals(Decision.Open(b, false, 2), d("https://z.com")) // target can't do private
        assertEquals(Decision.Chooser(null), d("https://other.com"))
        assertEquals(Decision.Open(a, true, null), d("https://other.com", "a"))
        assertEquals(Decision.Chooser(null), d("https://other.com", "gone"))
        assertEquals(Decision.Chooser(null), d("https://x.com", r = rules.map { it.copy(enabled = false) }))
    }

    @Test fun tracking() {
        fun c(s: String) = cleanTracking(LinkUrl(s)).raw
        assertEquals("https://a.com/p?id=7", c("https://a.com/p?utm_source=x&id=7&fbclid=abc"))
        assertEquals("https://a.com/p", c("https://a.com/p?UTM_Medium=x&gclid=1"))
        assertEquals("https://a.com/p?id=7#frag", c("https://a.com/p?id=7#frag"))
        assertEquals("https://a.com/p?q=a%20b+c&e=#f", c("https://a.com/p?q=a%20b+c&utm_x=1&e=#f"))
        assertEquals("https://a.com/#/r?utm_source=x", c("https://a.com/#/r?utm_source=x"))
    }

    @Test fun preferences() {
        val old = decodePreferences("""{"hiddenTargets":["x"]}""")
        assertEquals(setOf("x"), old.hiddenTargets)
        assertNull(old.fallbackTarget)
        assertFalse(old.cleanTracking)
        val p = Preferences(setOf("b"), "a", fallbackPrivate = true, cleanTracking = true)
        assertEquals(p, decodePreferences(encodePreferences(p)))
    }

    @Test fun linkInSharedText() {
        assertEquals("https://a.com/x", firstLink("Look: https://a.com/x."))
        assertEquals("https://en.wikipedia.org/wiki/A_(b)", firstLink("(see https://en.wikipedia.org/wiki/A_(b))"))
        assertNull(firstLink("mailto:me@a.com"))
    }
}
