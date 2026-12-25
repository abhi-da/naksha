package app.naksha.net

import app.naksha.core.*
import org.w3c.dom.Element
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Sends corrections to OpenStreetMap: straight into the map with your own account, or as a note that local mappers
 * read and work in. Every edit is one you typed yourself and asked to send.
 */
object Osm {
    const val SITE = "https://www.openstreetmap.org"
    const val API = "https://api.openstreetmap.org/api/0.6"
    /** The app's own registration with OpenStreetMap. It is public, not a secret. Without one, everybody has to register the app. */
    const val CLIENT = "5iEWNW7N6bFCNnmocmSGS6Hxc6OstCAFzlbjsMYqz4k"
    const val BACK = "naksha://osm"

    // Signing in, with OAuth 2 and PKCE. The password is typed on openstreetmap.org and this app never sees it. ----------

    fun secret(): String { val b = ByteArray(48).also { java.security.SecureRandom().nextBytes(it) }; return code(b) }
    private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    /** Base 64 for addresses, without filling. */
    fun code(b: ByteArray): String { val o = StringBuilder(); var i = 0; while (i < b.size) { val n = minOf(3, b.size - i); var v = 0; for (k in 0..2) v = v shl 8 or if (k < n) b[i + k].toInt() and 255 else 0; for (k in 0..n) o.append(LETTERS[v shr (18 - 6 * k) and 63]); i += 3 }; return o.toString() }
    fun challenge(secret: String) = code(MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.US_ASCII)))
    fun door(client: String, secret: String, state: String) = "$SITE/oauth2/authorize?response_type=code&client_id=${Http.q(client)}&redirect_uri=${Http.q(BACK)}&scope=${Http.q("read_prefs write_api write_notes write_gpx")}&code_challenge=${challenge(secret)}&code_challenge_method=S256&state=$state"
    fun token(client: String, code: String, secret: String): String = org.json.JSONObject(Http.text("$SITE/oauth2/token", "grant_type=authorization_code&code=${Http.q(code)}&redirect_uri=${Http.q(BACK)}&client_id=${Http.q(client)}&code_verifier=${Http.q(secret)}", "application/x-www-form-urlencoded")).getString("access_token")
    /** How often you have changed the map, and how many traces you gave. */
    fun mine(token: String): Pair<Int, Int> = org.json.JSONObject(Http.send("GET", "$API/user/details.json", null, token)).getJSONObject("user").let { (it.optJSONObject("changesets")?.optInt("count") ?: 0) to (it.optJSONObject("traces")?.optInt("count") ?: 0) }
    fun user(token: String): String = org.json.JSONObject(Http.send("GET", "$API/user/details.json", null, token)).getJSONObject("user").getString("display_name")

    // Notes -----------------------------------------------------------------------------------------------------------------

    /** Gives a recorded walk to the map makers. Without [name] nobody sees whose it is. Returns its number. */
    fun trace(gpx: ByteArray, words: String, named: Boolean, token: String): String =
        Http.upload("$API/gpx", mapOf("description" to words.take(250), "tags" to "trek,hiking,naksha", "visibility" to if (named) "identifiable" else "trackable"), "trek.gpx", "application/gpx+xml", gpx, token).trim()

    fun note(at: LL, text: String, token: String): String = org.json.JSONObject(Http.send("POST", "$API/notes.json?lat=%.7f&lon=%.7f&text=%s".format(Locale.US, at.lat, at.lon, Http.q(text)), "", token.ifEmpty { null })).getJSONObject("properties").get("id").toString()

    // Edits -----------------------------------------------------------------------------------------------------------------

    /** Opening hours go into the map only if they can be read back. */
    fun problem(tags: Map<String, String>): String? = when {
        tags["name"]?.let { it.length > 120 || it.all { c -> !c.isLetterOrDigit() } } == true -> "This does not look like a name"
        tags["opening_hours"]?.let { it.length > 200 || Hours.parse(it) == null } == true -> "Write the hours like this: Mo-Sa 10:00-21:00; Su off"
        tags["phone"]?.let { p -> p.count(Char::isDigit) !in 7..15 || p.any { !it.isDigit() && it !in "+ -()" } } == true -> "Write the phone number with its code, like +91 22 2840 0919"
        tags["website"]?.let { !it.matches(Regex("https?://[^\\s\"<>]+\\.[^\\s\"<>]+")) } == true -> "The website has to start with https://"
        else -> null
    }

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("\n", " ")
    private fun tag(t: Map<String, String>) = t.entries.joinToString("") { "<tag k=\"${escape(it.key)}\" v=\"${escape(it.value)}\"/>" }

    private fun <T> set(token: String, comment: String, source: String = "survey", work: (String) -> T): T {
        val id = Http.send("PUT", "$API/changeset/create", "<osm><changeset>${tag(mapOf("created_by" to Http.AGENT.substringBefore(" ("), "comment" to comment.take(250), "source" to source, "review_requested" to "yes"))}</changeset></osm>", token).trim()
        try { return work(id) } finally { try { Http.send("PUT", "$API/changeset/$id/close", "", token) } catch (e: IOException) { /* it closes by itself after an hour */ } }
    }

    /** Adds a new point and returns its address. */
    fun add(at: LL, tags: Map<String, String>, token: String): String = set(token, "Add ${tags["name"] ?: "a ${tags.values.first().replace('_', ' ')}"}", if ("place" in tags) "local knowledge" else "survey") { c ->
        "$SITE/node/" + Http.send("PUT", "$API/node/create", "<osm><node changeset=\"$c\" lat=\"%.7f\" lon=\"%.7f\">".format(Locale.US, at.lat, at.lon) + tag(tags) + "</node></osm>", token).trim()
    }

    /** Changes only the tags given; an empty value removes one. Everything else is sent back as it was just read. */
    fun change(osm: String, new: Map<String, String>, name: String, token: String): String {
        val kind = mapOf('N' to "node", 'W' to "way", 'R' to "relation")[osm[0]]!!
        val id = osm.drop(1)
        val old = Http.send("GET", "$API/$kind/$id", null, token)
        return set(token, "Update details of $name") { c -> Http.send("PUT", "$API/$kind/$id", merge(old, new, c), token); "$SITE/$kind/$id" }
    }

    fun merge(xml: String, new: Map<String, String>, changeset: String): String {
        val f = DocumentBuilderFactory.newInstance()
        val d = f.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(xml)))
        val kids = d.documentElement.childNodes
        val e = (0 until kids.length).map { kids.item(it) }.filterIsInstance<Element>().first()
        val tags = LinkedHashMap<String, String>()
        val rest = StringBuilder()
        for (k in (0 until e.childNodes.length).map { e.childNodes.item(it) }.filterIsInstance<Element>()) when (k.tagName) {
            "tag" -> tags[k.getAttribute("k")] = k.getAttribute("v")
            "nd" -> rest.append("<nd ref=\"${k.getAttribute("ref")}\"/>")
            "member" -> rest.append("<member type=\"${k.getAttribute("type")}\" ref=\"${k.getAttribute("ref")}\" role=\"${escape(k.getAttribute("role"))}\"/>")
        }
        for ((k, v) in new) if (v.isEmpty()) tags.remove(k) else tags[k] = v
        val place = if (e.tagName == "node") " lat=\"${e.getAttribute("lat")}\" lon=\"${e.getAttribute("lon")}\"" else ""
        return "<osm><${e.tagName} id=\"${e.getAttribute("id")}\" version=\"${e.getAttribute("version")}\" changeset=\"$changeset\"$place>$rest${tag(tags)}</${e.tagName}></osm>"
    }
}
