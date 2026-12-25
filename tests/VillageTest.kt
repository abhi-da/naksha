import app.naksha.core.*
import app.naksha.net.*
import java.io.*
import java.util.zip.*

fun geoLine(name: String, lat: Double, lon: Double, cls: String, code: String, a: String, b: String = "", c: String = "", alt: String = "") =
    listOf("1", name, name, alt, "$lat", "$lon", cls, code, "IN", "", a, b, c, "", "0", "", "121", "Asia/Kolkata", "2020-01-01").joinToString("\t") + "\n"
fun geoZip(extra: Int = 0): ByteArray {
    val o = ByteArrayOutputStream()
    ZipOutputStream(o).use { z ->
        z.putNextEntry(ZipEntry("readme.txt")); z.write("hello".toByteArray()); z.putNextEntry(ZipEntry("IN.txt"))
        val w = z.writer()
        // Villages can come before the area they are in.
        w.write(geoLine("Sonajor", 24.51234, 86.61234, "P", "PPL", "34", "238", "1530"))
        w.write(geoLine("State of Bihār", 25.7, 85.7, "A", "ADM1", "34")); w.write(geoLine("Banka", 24.9, 86.2, "A", "ADM2", "34", "238")); w.write(geoLine("Jhājha", 24.8, 86.3, "A", "ADM3", "34", "238", "1530"))
        w.write(geoLine("Chandra Tola", 26.77, 84.25, "P", "PPL", "34", "216", "", "Candra Tola,चन्द्र टोला")); w.write(geoLine("West Champaran", 26.9, 84.4, "A", "ADM2", "34", "216"))
        w.write(geoLine("Rāmpur", 25.0, 86.0, "P", "PPL", "34", "238", "1530")); w.write(geoLine("Rāmpur", 26.8, 84.3, "P", "PPL", "34", "216")); w.write(geoLine("Rampur Lake", 25.0, 86.0, "H", "LK", "34"))
        w.write(geoLine("Chhatarpur", 24.9, 79.6, "P", "PPL", "35")); w.write("broken\tline\n")
        val r = java.util.Random(5); fun n() = (0..2 + r.nextInt(2)).joinToString("") { "bkdgrpmnst"[r.nextInt(10)].toString() + "aeiou"[r.nextInt(5)] }.replaceFirstChar { it.uppercase() }
        repeat(extra) { w.write(geoLine(n(), 8 + r.nextDouble() * 25, 70 + r.nextDouble() * 25, "P", "PPL", "34", "238", "1530")) }
        w.flush()
    }
    return o.toByteArray()
}

fun village() {
    for ((a, b) in listOf("Sonajore" to "Sonajor", "Sodajor" to "Sonajor", "Jhajha" to "Jhājha", "Chhatarpur" to "Chatarpur", "Ganeshpura" to "Ganespur", "Lakhisarai" to "Lakhisaray", "Phulwari" to "Fulvari")) check("key $a", Villages.key(a) == Villages.key(b), a != "Sodajor")
    val d = File("/tmp/villages-test").apply { deleteRecursively() }
    val v = Villages(d)
    check("nothing yet", v.here to v.find("Sonajor", null).size, false to 0)
    v.pack(ByteArrayInputStream(geoZip())); check("here", v.here, true)
    val b = v.find("Sonajore", LL(19.17, 72.87)).firstOrNull()
    check("spelt with an e", listOf(b?.name, b?.address, b?.kind), listOf("Sonajor", "Jhājha, Banka, Bihār", "village")); check("spot", b!!.at.lat, 24.51234); check("known by its source", Villages.from(b) && b.osm.isEmpty(), true)
    check("one letter wrong", v.find("Sodajor", null).firstOrNull()?.name, "Sonajor"); check("with a hamlet after it", v.find("Sonajore, Chandra Tola", null).firstOrNull()?.name, "Sonajor"); check("with the district", v.find("sonajore banka", null).firstOrNull()?.name, "Sonajor")
    check("district decides", v.find("Rampur, Banka", LL(26.8, 84.3)).first().address, "Jhājha, Banka, Bihār"); check("nearer first", v.find("Rampur", LL(26.8, 84.3)).first().address, "West Champaran, Bihār"); check("no lakes", v.find("Rampur", null).size, 2)
    check("two words", v.find("Chandra Tola", null).map { it.address }, listOf("West Champaran, Bihār")); check("beginning", v.find("chhat", null).firstOrNull()?.name, "Chhatarpur"); check("short", v.find("b", null).size, 0); check("odd input", v.find(", ,", null).size + v.find("चन्द्र", null).size, 0)
    check("bad file", runCatching { v.pack(ByteArrayInputStream(ByteArray(50))) }.isFailure to v.here, true to true)
    v.drop(); check("dropped", v.here, false)
    val z = geoZip(500_000); var t = System.currentTimeMillis(); v.pack(ByteArrayInputStream(z)); println("   packing 500 000: ${System.currentTimeMillis() - t} ms, ${v.size / 1_000_000} MB")
    t = System.currentTimeMillis(); val f = v.find("Sonajore Banka", LL(19.0, 72.0)); println("   search: ${System.currentTimeMillis() - t} ms"); check("in the crowd", f.first().name, "Sonajor"); d.deleteRecursively()
    check("find tola", Sorts.find("tola").first().label, "Hamlet or tola"); check("find chakki", Sorts.find("chakki").first().label, "Flour mill"); check("mandir", Sorts.find("mandir").first().label, "Temple"); check("village first", Sorts.find("vill").first().label, "Village"); check("nothing fits", Sorts.find("akhara of wrestlers").size, 0)
    check("no two alike", Sorts.all.map { it.label }.distinct().size, Sorts.all.size); check("shortcuts exist", Sorts.first.all { Sorts.of(it) != null }, true); println("   ${Sorts.all.size} kinds")
    val w = Latest.read("""{"version":"1.10","page":"https://evil.example/x","servers":{"photon":"https://a.example","overpass":"http://b.example","other":"https://c.example"}}""")
    check("moved server", w.server("photon", "", "d"), "https://a.example"); check("own server wins", w.server("photon", "o", "d"), "o"); check("no plain http", w.server("overpass", "", "d"), "d"); check("newer", listOf("1.9", "1.10", "1.10.1", "2").map(w::newer), listOf(true, false, false, false)); check("only our own page", w.page, Latest.REPO + "/releases/latest")
    check("broken file", Latest.read("<html>").newer("0.1"), false); check("empty", Latest.read("").server("photon", "", "d"), "d")
    check("name not twice", Place("City Airport", LL(1.0, 1.0), "aerodrome", "City Airport, V K Marg, Mumbai").whereabouts, "V K Marg, Mumbai"); check("no address", Place("Goregaon station", LL(1.0, 1.0), "station").whereabouts, "Station")
}
