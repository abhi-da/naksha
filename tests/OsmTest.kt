import app.naksha.core.*
import app.naksha.net.*

fun osm() {
    check("pkce example of the standard", Osm.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"), "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"); check("secret length", Osm.secret().length, 64)
    val old = """<?xml version="1.0"?><osm version="0.6"><way id="5" version="7" changeset="1" user="x"><nd ref="1"/><nd ref="2"/><tag k="name" v="Tom &amp; Co"/><tag k="shop" v="yes"/><tag k="phone" v="1"/></way></osm>"""
    check("only the given tags change", Osm.merge(old, mapOf("shop" to "clothes", "phone" to "", "opening_hours" to "Mo-Sa 10:00-21:00"), "99"), """<osm><way id="5" version="7" changeset="99"><nd ref="1"/><nd ref="2"/><tag k="name" v="Tom &amp; Co"/><tag k="shop" v="clothes"/><tag k="opening_hours" v="Mo-Sa 10:00-21:00"/></way></osm>""")
    check("node keeps its place", Osm.merge("""<osm><node id="1" version="2" lat="19.1" lon="72.8"/></osm>""", mapOf("name" to "A<B\""), "3"), """<osm><node id="1" version="2" changeset="3" lat="19.1" lon="72.8"><tag k="name" v="A&lt;B&quot;"/></node></osm>""")
    check("bad hours", Osm.problem(mapOf("opening_hours" to "whenever")) != null, true); check("good", Osm.problem(mapOf("name" to "Café 5", "opening_hours" to "Mo-Su 09:00-22:00", "phone" to "+91 22 2840 0919", "website" to "https://example.org")), null); check("bad phone", Osm.problem(mapOf("phone" to "call me")) != null, true); check("bad site", Osm.problem(mapOf("website" to "film")) != null, true)
    val seen = ArrayList<Pair<String, String?>>()
    Http.stand = { u, p -> seen += u to p; if (u.endsWith("changeset/create")) "77" else if (u.endsWith("node/create")) "1234" else if (u.contains("/way/5") && p!!.startsWith("GET")) old else if (u.contains("notes")) """{"properties":{"id":42}}""" else "" }
    check("new place", Osm.add(LL(19.1, 72.8), Sorts.of("Chemist")!!.map + ("name" to "Shah & Sons"), "t"), "https://www.openstreetmap.org/node/1234"); check("order of requests", seen.map { it.first.substringAfter("0.6/") }, listOf("changeset/create", "node/create", "changeset/77/close")); check("asks for review", "review_requested" in seen[0].second!!, true); check("escaped", "Shah &amp; Sons" in seen[1].second!!, true)
    check("change", Osm.change("W5", mapOf("name" to "New"), "New", "t"), "https://www.openstreetmap.org/way/5"); check("note", Osm.note(LL(19.1, 72.8), "Shop closed", ""), "42"); check("all kinds have tags", Sorts.all.all { s -> s.map.isNotEmpty() && s.map.all { it.key.isNotEmpty() && it.value.isNotEmpty() && it.key != it.value } }, true)
    seen.clear(); Osm.add(LL(24.8, 86.37), Sorts.of("Village")!!.map + mapOf("name" to "Sonajor", "name:hi" to "सोनाजोर"), "t")
    check("village", listOf("k=\"place\" v=\"village\"", "सोनाजोर").all { it in seen[1].second!! }, true); check("not surveyed", "local knowledge" in seen[0].second!!, true)
    Http.stand = { _, _ -> """{"user":{"display_name":"x","changesets":{"count":12},"traces":{"count":3}}}""" }; check("my count", Osm.mine("t"), 12 to 3)
    Http.stand = null
}
