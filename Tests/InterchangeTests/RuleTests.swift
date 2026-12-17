import XCTest
import AppKit
@testable import Interchange

final class RuleTests: XCTestCase {
    private func ctx(_ s: String, src: String? = nil) -> LinkContext {
        LinkContext(url: URL(string: s)!, sourceBundleID: src, sourceName: nil)
    }
    private func rule(_ f: Field, _ o: Op, _ v: String, enabled: Bool = true) -> Rule {
        Rule(field: f, op: o, value: v, target: "t", enabled: enabled)
    }

    func testLegacyDecode() throws {
        let json = #"[{ "contains": "acme", "target": "Firefox · Acme" },{ "contains": "globex", "target": "Firefox · Globex" }]"#
        let rules = RuleStore.decode(Data(json.utf8))
        XCTAssertEqual(rules.count, 2)
        XCTAssertEqual(rules[0].field, .url)
        XCTAssertEqual(rules[0].op, .contains)
        XCTAssertEqual(rules[0].value, "acme")
        XCTAssertEqual(rules[1].target, "Firefox · Globex")
        XCTAssertTrue(matches(rules[0], ctx("https://github.com/ACME/repo")))
    }

    func testRoundTrip() throws {
        let r = [rule(.host, .endsWith, ".acme.no")]
        let data = try JSONEncoder().encode(r)
        let back = RuleStore.decode(data)
        XCTAssertEqual(back.first?.field, .host)
        XCTAssertEqual(back.first?.op, .endsWith)
        XCTAssertEqual(back.first?.value, ".acme.no")
    }

    func testDomainDotBoundary() {
        let r = rule(.domain, .equals, "acme.no")
        XCTAssertTrue(matches(r, ctx("https://acme.no/x")))
        XCTAssertTrue(matches(r, ctx("https://jira.acme.no/x")))
        XCTAssertFalse(matches(r, ctx("https://notacme.no/x")))
        XCTAssertTrue(matches(rule(.domain, .equals, "*.Acme.no"), ctx("https://a.b.acme.no")))
    }

    func testSubdomain() {
        XCTAssertEqual(subdomain(of: "jira.acme.no"), "jira")
        XCTAssertEqual(subdomain(of: "a.b.acme.no"), "a.b")
        XCTAssertEqual(subdomain(of: "acme.no"), "")
        XCTAssertEqual(subdomain(of: "www.bbc.co.uk"), "www")
        XCTAssertEqual(subdomain(of: "10.0.0.1"), "")
        XCTAssertTrue(matches(rule(.subdomain, .equals, "jira"), ctx("https://jira.acme.no")))
        XCTAssertFalse(matches(rule(.subdomain, .equals, "jira"), ctx("https://acme.no")))
    }

    func testPathAndScheme() {
        XCTAssertTrue(matches(rule(.path, .startsWith, "/orgs/acme"), ctx("https://github.com/orgs/acme/repos")))
        XCTAssertFalse(matches(rule(.path, .startsWith, "/orgs/acme"), ctx("https://github.com/other")))
        XCTAssertTrue(matches(rule(.scheme, .equals, "http"), ctx("http://example.com")))
    }

    func testQueryParam() {
        XCTAssertTrue(matches(rule(.queryParam, .equals, "tenant"), ctx("https://x.com/?tenant=a")))
        XCTAssertTrue(matches(rule(.queryParam, .equals, "tenant=A"), ctx("https://x.com/?foo=1&tenant=a")))
        XCTAssertFalse(matches(rule(.queryParam, .equals, "tenant=b"), ctx("https://x.com/?tenant=a")))
        XCTAssertFalse(matches(rule(.queryParam, .equals, "tenant"), ctx("https://x.com/")))
    }

    func testRegex() {
        XCTAssertTrue(matches(rule(.url, .regex, #"^https://[a-z]+\.acme\.no/"#), ctx("https://jira.acme.no/a")))
        let bad = rule(.url, .regex, "([")
        XCTAssertFalse(matches(bad, ctx("https://x.com/([")))
        XCTAssertNotNil(bad.regexError)
    }

    func testSourceApp() {
        let r = rule(.sourceApp, .equals, "com.tinyspeck.slackmacgap")
        XCTAssertTrue(matches(r, ctx("https://x.com", src: "com.tinyspeck.slackmacgap")))
        XCTAssertFalse(matches(r, ctx("https://x.com", src: "com.apple.mail")))
        XCTAssertFalse(matches(r, ctx("https://x.com")))
    }

    func testOrderAndDisabledAndEmpty() {
        let rules = [
            rule(.host, .equals, "a.com", enabled: false),
            rule(.url, .contains, ""),
            rule(.url, .contains, "a.com"),
            rule(.url, .contains, "a"),
        ]
        XCTAssertEqual(firstMatch(rules, ctx("https://a.com")), 2)
        XCTAssertNil(firstMatch(rules, ctx("https://zzz.org")))
        XCTAssertEqual(firstMatch(rules, ctx("https://a.com"), canRoute: { $0.value != "a.com" }), 3)
    }

    // MARK: chooser, fallback, private, cleanup

    private func target(_ id: String, canPrivate: Bool = true) -> Target {
        Target(id: id, title: id, icon: NSImage(), canPrivate: canPrivate) { _, _ in }
    }

    func testDecide() {
        let ts = [target("a"), target("b", canPrivate: false)]
        var rules = [Rule(field: .domain, value: "x.com", target: chooserTarget),
                     Rule(field: .domain, value: "y.com", target: "a", privateWindow: true),
                     Rule(field: .domain, value: "z.com", target: "b", privateWindow: true)]
        func d(_ u: String, fb: String? = nil) -> Decision { decide(rules, ctx(u), ts, fallback: (fb, true)) }

        guard case .chooser(let r0) = d("https://x.com", fb: "a") else { return XCTFail() }
        XCTAssertEqual(r0, 0)
        guard case let .open(t1, p1, r1) = d("https://y.com") else { return XCTFail() }
        XCTAssertEqual([t1.id, "\(p1)", "\(r1!)"], ["a", "true", "1"])
        guard case let .open(_, p2, _) = d("https://z.com") else { return XCTFail() }
        XCTAssertFalse(p2)   // target can't do private windows
        guard case .chooser(nil) = d("https://other.com") else { return XCTFail() }
        guard case let .open(t3, p3, nil) = d("https://other.com", fb: "a") else { return XCTFail() }
        XCTAssertEqual(t3.id, "a"); XCTAssertTrue(p3)
        guard case .chooser(nil) = d("https://other.com", fb: "gone") else { return XCTFail() }
        rules[0].enabled = false
        guard case .chooser(nil) = d("https://x.com") else { return XCTFail() }
    }

    func testCleanTracking() {
        func c(_ s: String) -> String { cleanTracking(URL(string: s)!).absoluteString }
        XCTAssertEqual(c("https://a.com/p?utm_source=x&id=7&fbclid=abc"), "https://a.com/p?id=7")
        XCTAssertEqual(c("https://a.com/p?UTM_Medium=x&gclid=1"), "https://a.com/p")
        XCTAssertEqual(c("https://a.com/p?id=7#frag"), "https://a.com/p?id=7#frag")
        XCTAssertEqual(c("https://a.com/p?q=a%20b&utm_x=1"), "https://a.com/p?q=a%20b")
    }

    func testPreferencesDecodesOldFile() {
        let p = try? JSONDecoder().decode(Preferences.self, from: Data(#"{"hiddenTargets":["x"]}"#.utf8))
        XCTAssertEqual(p?.hiddenTargets, ["x"])
        XCTAssertNil(p?.fallbackTarget)
        XCTAssertEqual(p?.cleanTracking, false)
    }

    func testPrivateRoundTrip() throws {
        let back = RuleStore.decode(try JSONEncoder().encode([Rule(target: "a", privateWindow: true)]))
        XCTAssertTrue(back[0].privateWindow)
        XCTAssertFalse(RuleStore.decode(Data(#"[{"field":"host","op":"is","value":"a","target":"t"}]"#.utf8))[0].privateWindow)
    }
}
