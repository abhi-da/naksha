package app.naksha.ui

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.Services

/** A card over a dimmed screen. Touching beside it closes it, and so does "back". */
fun Shell.pop(where: Int = Gravity.BOTTOM, wide: Boolean = true, fill: LinearLayout.(close: () -> Unit) -> Unit) {
    val shade = FrameLayout(c).apply { elevation = dp(24).toFloat(); outlineProvider = null } // above every floating button
    val close = { unpop() }
    val box = c.col { background = shape(Kit.look.surface, 24); elevation = dp(12).toFloat(); pad(8, 16, 8, 12); isClickable = true }
    box.fill(close)
    shade.setBackgroundColor(0x40000000)
    shade.isClickable = true
    shade.contentDescription = "Close"
    shade.setOnClickListener { close() }
    shade.put(box, if (wide) MATCH else 300, WRAP, where or if (wide) Gravity.CENTER_HORIZONTAL else Gravity.END, l = 12, r = 12)
    (box.layoutParams as FrameLayout.LayoutParams).apply { topMargin = over + dp(12); bottomMargin = under + dp(12) }
    unpop()
    popped = shade
    addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))
    shade.alpha = 0f; shade.animate().alpha(1f).setDuration(130).start()
    box.translationY = dp(if (where and Gravity.BOTTOM == Gravity.BOTTOM) 24 else -8).toFloat()
    box.animate().translationY(0f).setDuration(200).setInterpolator(Kit.ease).start()
}

fun Shell.layersCard() = pop(Gravity.TOP, wide = false) { close ->
    val l = Kit.look
    val now = prefs.text("layer", "map")
    put(c.text("Map type", 17, l.ink, Kit.strong), l = 12, b = 10)
    put(c.row {
        for ((id, name, ic) in listOf(Triple("map", "Map", "map"), Triple("terrain", "Terrain", "climb"), Triple("satellite", "Satellite", "planet"))) {
            val on = id == now
            put(c.col {
                gravity = Gravity.CENTER_HORIZONTAL
                pad(4, 14, 4, 12)
                background = touch(shape(if (on) l.button else l.fill, 16), 16)
                put(c.icon(ic, 26, if (on) l.onButton else l.ink), 28, 28)
                put(c.text(name, 14.5, if (on) l.onButton else l.ink, Kit.medium), t = 8)
                isSelected = on
                tap(name) { prefs.put("layer", id); applyLook(); close(); if (id == "satellite") say("Free satellite pictures show about 10 m detail: good for land, not for streets") else if (id == "terrain" && map.zoom > 16.5) say("Zoom out a little to see the hills") }
            }, 0, WRAP, 1f, l = 4, r = 4)
        }
    }, MATCH)
    put(c.toggle("metro", "Metro and local trains", null, prefs.flag("metro", true)) { prefs.flag("metro", true, it); metro() }.apply { pad(8, 9) }, MATCH, t = 8)
    val key = prefs.key("tomtom").isNotEmpty()
    put(c.toggle("traffic", "Live traffic", if (key) null else "Needs a free key", key && prefs.flag("traffic", true)) { if (!key) { close(); go(TrafficPage(this@layersCard)) } else { prefs.flag("traffic", true, it); applyLook() } }.apply { pad(8, 9) }, MATCH)
    val eye = prefs.key("mapillary").isNotEmpty()
    put(c.toggle("camera", "Street photos", if (eye) "Tap a green street" else "Needs a free token", eye && prefs.flag("street", false)) { if (!eye) { close(); go(StreetKeyPage(this@layersCard)) } else { prefs.flag("street", false, it); applyLook() } }.apply { pad(8, 9) }, MATCH)
    put(c.toggle("cube", "3D buildings", "When the map is tilted", prefs.flag("buildings", true)) { prefs.flag("buildings", true, it); applyLook() }.apply { pad(8, 9) }, MATCH)
}

fun skyIcon(code: Int, day: Boolean) = when (code) { 0, 1 -> if (day) "sun" else "moon"; 2 -> "cloudsun"; 3 -> "cloud"; 45, 48 -> "fog"; in 71..77, 85, 86 -> "snow"; 95, 96, 99 -> "storm"; else -> "rain" }
fun skyWord(code: Int) = when (code) { 0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"; in 51..57 -> "Drizzle"; 61, 66, 80 -> "Light rain"; 63, 81 -> "Rain"; 65, 67, 82 -> "Heavy rain"; in 71..77, 85, 86 -> "Snow"; 95, 96, 99 -> "Thunderstorm"; else -> "" }
fun airWord(a: Int) = when { a <= 50 -> "Good"; a <= 100 -> "Moderate"; a <= 150 -> "Poor for sensitive people"; a <= 200 -> "Unhealthy"; a <= 300 -> "Very unhealthy"; else -> "Hazardous" }
fun airColor(a: Int) = when { a <= 50 -> Kit.look.green; a <= 150 -> Kit.look.amber; else -> Kit.look.red }

fun Shell.skyCard(k: Services.Sky) = pop(Gravity.TOP) { close ->
    val l = Kit.look
    for (a in alertsAt(me ?: map.center).take(2)) put(c.item("warn", a.event, a.text.take(110), tint = warnColor(a.level)) { close(); go(WarnPage(this@skyCard, a)) }.apply { pad(8, 8) }, MATCH)
    put(c.row {
        put(c.icon(skyIcon(k.code, k.day), 34, l.ink), 40, 40, r = 12)
        put(c.text("${k.degrees}°", 34, l.ink, Kit.number), r = 12)
        put(c.col { put(c.text(skyWord(k.code), 17, l.ink, Kit.medium)); put(c.text("Feels like ${k.feels}°, humidity ${k.humid}\u00A0%", 15, l.ink2), t = 3) }, weight = 1f)
    }, MATCH, l = 12, r = 12)
    val wet = k.hours.firstOrNull { it.rain >= 50 }
    if (wet != null) put(c.text("Rain likely around ${Hours.clock(wet.hour * 60)}", 16, l.ink, Kit.medium), MATCH, l = 12, t = 14)
    put(c.row {
        for (h in k.hours.filterIndexed { i, _ -> i % 2 == 0 }.take(6)) put(c.col {
            gravity = Gravity.CENTER_HORIZONTAL
            put(c.text(Hours.clock(h.hour * 60), 13.5, l.ink2, Kit.medium, 1))
            put(c.icon(skyIcon(h.code, h.hour in 6..18), 22, l.ink), 24, 24, t = 8, b = 8)
            put(c.text("${h.degrees}°", 16, l.ink, Kit.strong, 1))
            put(c.text(if (h.rain >= 10) "${h.rain} %" else " ", 13, l.ink2, Kit.medium, 1), t = 4)
        }, 0, WRAP, 1f)
    }, MATCH, t = 18)
    if (k.aqi >= 0) put(c.row {
        background = shape(l.fill, 16)
        pad(14, 12)
        put(View(c).apply { background = shape(airColor(k.aqi), 6) }, 12, 12, r = 12)
        put(c.text("Air quality ${k.aqi}", 16, l.ink, Kit.strong, 1), r = 8)
        put(c.text(airWord(k.aqi), 15, l.ink2, lines = 2), weight = 1f)
    }, MATCH, l = 4, r = 4, t = 16)
    put(c.text("Open-Meteo, US air quality scale", 13, l.ink3), l = 12, t = 12)
}

/** Which list a place goes into, and a note about it. */
fun Shell.saveCard(p: Place, done: () -> Unit) = pop { close ->
    val l = Kit.look
    val mine = prefs.mine(p)
    put(c.text(if (mine == null) "Save to a list" else "Saved in ${mine.list.ifEmpty { "Favourites" }}", 20, l.ink, Kit.strong), l = 12, b = 8)
    fun into(list: String) { prefs.save(p.copy(list = list, note = mine?.note ?: ""), "star"); close(); say("Saved to $list"); done() }
    for (x in prefs.lists()) put(c.item(if (x == "Favourites") "star" else if (x == "Want to go") "pin" else "folder", x, null, if (mine != null && mine.list.ifEmpty { "Favourites" } == x) c.icon("check", 22, l.ink) else null) { into(x) }.apply { pad(8, 7) }, MATCH)
    put(c.item("plus", "New list") { close(); askText("New list", "Name", "") { if (it.isNotBlank()) into(it.trim().take(40)) } }.apply { pad(8, 7) }, MATCH)
    if (mine != null) {
        put(c.item("note", if (mine.note.isEmpty()) "Add a note" else "Change the note", mine.note.ifEmpty { null }) { close(); askText("Note", "What to remember about this place", mine.note) { prefs.save(mine.copy(note = it.trim().take(300)), "star"); done() } }.apply { pad(8, 7) }, MATCH)
        put(c.item("trash", "Remove from saved") { prefs.unsave(p, "star"); close(); done() }.apply { pad(8, 7) }, MATCH)
    }
}

/** The screen tests type through this. */
internal var typed: String? = null

fun Shell.askText(title: String, hint: String, now: String, then: (String) -> Unit) {
    typed?.let { then(it); return }
    val f = android.widget.EditText(c).apply { setText(now); setSelection(text.length); this.hint = hint; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
    android.app.AlertDialog.Builder(c, dialogTheme()).setTitle(title).setView(FrameLayout(c).apply { pad(20, 8); addView(f) }).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ -> then(f.text.toString()) }.show()
        .window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    f.requestFocus()
}
