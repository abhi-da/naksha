package app.naksha.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import kotlin.math.roundToInt

/** Colours. Red is kept for one meaning: you, and things that cannot wait. */
class Look(val dark: Boolean) {
    private fun c(light: Long, night: Long) = (if (dark) night else light).toInt()
    val surface = c(0xFFFFFFFF, 0xFF1B201F)
    val fill = c(0xFFEFF2F0, 0xFF282F2D)
    val press = c(0x14161B19, 0x1FFFFFFF)
    val ink = c(0xFF161B19, 0xFFEEF2F0)
    val ink2 = c(0xFF56615C, 0xFFA7B2AD)
    val ink3 = c(0xFF7D8883, 0xFF7F8B86)
    val line = c(0xFFE2E7E4, 0xFF303836)
    val button = c(0xFF161B19, 0xFFEEF2F0)
    val onButton = c(0xFFFFFFFF, 0xFF161B19)
    val red = c(0xFFD92D20, 0xFFFF6B5E)
    val green = c(0xFF1B7A43, 0xFF6CCB92)
    val amber = c(0xFF9A5B00, 0xFFE8B04B)
    val amberFill = c(0xFFFFC94D, 0xFFE8B04B)
    val float = c(0xFFFFFFFF, 0xFF2C3432)            // buttons that lie on the map
    val banner = c(0xFF161B19, 0xFF2A3230)
}

object Kit {
    lateinit var look: Look
    lateinit var body: Typeface
    lateinit var medium: Typeface
    lateinit var strong: Typeface
    lateinit var number: Typeface
    var density = 1f
    val ease = PathInterpolator(.2f, 0f, 0f, 1f)

    fun start(c: Context, dark: Boolean, font: (String) -> Typeface = { Typeface.createFromAsset(c.assets, "fonts/$it.ttf") }) {
        look = Look(dark)
        density = c.resources.displayMetrics.density
        if (!::body.isInitialized) {
            body = font("Barlow-Regular")
            medium = font("Barlow-Medium")
            strong = font("Barlow-SemiBold")
            number = font("BarlowSemiCondensed-SemiBold")
        }
    }

    fun dp(v: Number) = (v.toFloat() * density).roundToInt()

    private val paths = HashMap<String, Path>()
    fun path(name: String): Path = paths.getOrPut(name) { PathParser.createPathFromPathData(Icons.all[name] ?: error("no icon $name")) }

    /** The icon for a kind of place. */
    fun iconFor(kind: String): String = when (kind) {
        "restaurant", "fast_food", "food_court", "ice_cream", "bakery" -> "fork"
        "cafe", "coffee" -> "cup"
        "fuel" -> "fuel"
        "atm", "bank" -> "cash"
        "pharmacy", "chemist" -> "pill"
        "supermarket", "convenience", "grocery", "greengrocer" -> "cart"
        "station", "halt", "railway", "subway", "tram_stop", "stop" -> "train"
        "bus_stop", "bus_station", "bus" -> "bus"
        "hospital", "clinic", "doctors", "dentist" -> "cross"
        "parking" -> "parking"
        "toilets" -> "toilet"
        "hotel", "guest_house", "hostel", "lodging" -> "bed"
        "attraction", "museum", "viewpoint", "gallery", "monument", "castle", "fort", "ruins", "memorial" -> "camera"
        "park", "garden", "nature_reserve", "forest", "wood" -> "tree"
        "school", "college", "university", "kindergarten" -> "school"
        "mall", "shop", "clothes", "marketplace", "clothing_store", "department_store" -> "shop"
        "library", "books" -> "book"
        "cinema" -> "film"
        "theatre" -> "mask"
        "place_of_worship" -> "pray"
        "stadium", "pitch", "sports_centre" -> "sport"
        "aerodrome", "airport" -> "plane"
        "ferry_terminal", "harbor" -> "boat"
        "zoo", "veterinary" -> "paw"
        "peak" -> "climb"
        "residential", "road", "primary", "secondary", "tertiary", "trunk", "motorway", "living_street", "unclassified", "service" -> "road"
        "city", "town", "suburb", "village", "neighbourhood", "quarter", "administrative", "commercial", "office", "building", "locality", "hamlet", "industrial" -> "city"
        else -> "pin"
    }
}

/** One of the outline icons, tinted. */
class IconDrawable(private val name: String, private val color: Int, private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas) {
        val b = bounds
        paint.color = color
        c.save()
        c.translate(b.left + (b.width() - size) / 2f, b.top + (b.height() - size) / 2f)
        c.scale(size / 256f, size / 256f)
        c.drawPath(Kit.path(name), paint)
        c.restore()
    }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(a: Int) { paint.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { paint.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun dp(v: Number) = Kit.dp(v)
fun shape(color: Int, radius: Number = 0, stroke: Int = 0) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(1), stroke) }
fun touch(base: Drawable?, radius: Number = 0, over: Int = Kit.look.press) = RippleDrawable(ColorStateList.valueOf(over), base, shape(-1, radius))

fun Context.text(s: CharSequence, size: Number = 16, color: Int = Kit.look.ink, font: Typeface = Kit.body, lines: Int = 0): TextView = TextView(this).apply {
    text = s
    textSize = size.toFloat()
    setTextColor(color)
    typeface = font
    includeFontPadding = false
    if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    if (lines != 1) setLineSpacing(0f, 1.16f)
}

fun Context.icon(name: String, size: Number = 24, tint: Int = Kit.look.ink): ImageView = ImageView(this).apply {
    setImageDrawable(IconDrawable(name, tint, dp(size)))
    scaleType = ImageView.ScaleType.CENTER
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

fun Context.col(f: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; f() }
fun Context.row(f: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; f() }

/** Adds a child: width and height in dp (or MATCH/WRAP), weight, and margins in dp. */
fun <V : View> LinearLayout.put(v: V, w: Int = WRAP, h: Int = WRAP, weight: Float = 0f, l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0): V {
    addView(v, LinearLayout.LayoutParams(if (w > 0) dp(w) else if (weight > 0 && orientation == LinearLayout.HORIZONTAL) 0 else w, if (h > 0) dp(h) else h, weight).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) })
    return v
}

fun <V : View> FrameLayout.put(v: V, w: Int = MATCH, h: Int = MATCH, g: Int = Gravity.TOP or Gravity.START, l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0): V {
    addView(v, FrameLayout.LayoutParams(if (w > 0) dp(w) else w, if (h > 0) dp(h) else h, g).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) })
    return v
}

fun View.pad(l: Number, t: Number = l, r: Number = l, b: Number = t) = setPadding(dp(l), dp(t), dp(r), dp(b))

fun View.tap(label: String? = null, f: () -> Unit) {
    isClickable = true
    isFocusable = true
    if (label != null) contentDescription = label
    setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); f() }
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, i: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(host, i); i.className = "android.widget.Button" }
    }
}

/** A hairline. It fixes its own height, whatever it is put in. */
fun Context.gapLine(inset: Number = 0): View = object : View(this) {
    private val p = Paint()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), maxOf(1, dp(.8)))
    override fun onDraw(k: Canvas) { p.color = Kit.look.line; k.drawRect(dp(inset).toFloat(), 0f, width.toFloat(), height.toFloat(), p) }
}

/** A round button that holds only an icon. */
fun Context.round(name: String, label: String, size: Number = 24, bg: Int = Kit.look.fill, tint: Int = Kit.look.ink, radius: Number = 26, f: () -> Unit) = icon(name, size, tint).apply {
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    background = touch(shape(bg, radius), radius)
    tap(label, f)
}

/** The main button of a screen, dark on light. */
fun Context.button(label: String, name: String? = null, main: Boolean = true, f: () -> Unit): LinearLayout = row {
    val fg = if (main) Kit.look.onButton else Kit.look.ink
    gravity = Gravity.CENTER
    minimumHeight = dp(52)
    pad(18, 0)
    background = touch(shape(if (main) Kit.look.button else Kit.look.fill, 26), 26, if (main) (Kit.look.onButton and 0xFFFFFF) or 0x33000000 else Kit.look.press)
    if (name != null) put(icon(name, 21, fg), 21, 21, r = 9)
    put(text(label, 17, fg, Kit.strong, 1))
    tap(label, f)
}

fun Context.chip(label: String, name: String? = null, on: Boolean = false, f: () -> Unit): LinearLayout = row {
    val l = Kit.look
    val fg = if (on) l.onButton else l.ink
    minimumHeight = dp(40)
    pad(if (name != null) 12 else 16, 0, 16, 0)
    background = touch(if (on) shape(l.button, 20) else shape(l.surface, 20, l.line), 20)
    if (name != null) put(icon(name, 18, fg), 18, 18, r = 7)
    put(text(label, 15.5, fg, Kit.medium, 1).apply { maxWidth = dp(170) })
    isSelected = on
    tap(label, f)
}

fun Context.chips(l: Number = 16, f: LinearLayout.() -> Unit) = HorizontalScrollView(this).apply {
    isHorizontalScrollBarEnabled = false
    clipToPadding = false
    pad(l, 0)
    addView(row(f))
}

/** A line in a list: icon, title, second line, and something at the end. */
fun Context.item(name: String?, title: CharSequence, sub: CharSequence? = null, end: View? = null, tint: Int = Kit.look.ink, subs: Int = 2, f: (() -> Unit)? = null): LinearLayout = row {
    val l = Kit.look
    minimumHeight = dp(if (sub.isNullOrEmpty()) 54 else 64)
    pad(16, 9)
    if (name != null) put(icon(name, 21, tint).apply { background = shape(l.fill, 20) }, 40, 40, r = 14)
    put(col {
        put(text(title, 17, l.ink, Kit.medium, if (sub.isNullOrEmpty()) 2 else 1))
        if (!sub.isNullOrEmpty()) put(text(sub, 15, l.ink2, lines = subs), t = 3)
    }, weight = 1f)
    if (end != null) put(end, l = 10)
    if (f != null) { background = touch(null, 0); tap(null, f) }
}

fun Context.heading(s: String, end: View? = null) = row {
    pad(16, 0)
    put(text(s, 15, Kit.look.ink2, Kit.strong, 1).apply { if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }, weight = 1f)
    if (end != null) put(end)
}

fun Context.link(s: String, f: () -> Unit) = text(s, 15, Kit.look.ink, Kit.strong, 1).apply { pad(10, 11); background = touch(null, 14); tap(null, f) }

/** A switch drawn to match the rest. */
class Toggle(c: Context, on: Boolean) : View(c) {
    private var t = if (on) 1f else 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var on = on
        set(v) {
            field = v
            android.animation.ValueAnimator.ofFloat(t, if (v) 1f else 0f).apply { duration = 160; addUpdateListener { t = it.animatedValue as Float; invalidate() } }.start()
        }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(48), dp(28))
    override fun onDraw(c: Canvas) {
        val l = Kit.look
        val r = height / 2f
        p.color = androidx.core.graphics.ColorUtils.blendARGB(l.line, l.button, t)
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
        p.color = androidx.core.graphics.ColorUtils.blendARGB(l.ink3, l.onButton, t)
        c.drawCircle(r + (width - 2 * r) * t, r, r - dp(4), p)
    }
}

fun Context.toggle(name: String?, title: String, sub: String?, on: Boolean, f: (Boolean) -> Unit): LinearLayout {
    val t = Toggle(this, on)
    val i = item(name, title, sub, t)
    i.background = touch(null, 0)
    i.tap(null) { t.on = !t.on; i.contentDescription = "$title, " + if (t.on) "on" else "off"; f(t.on) }
    i.contentDescription = "$title, " + if (on) "on" else "off"
    return i
}

/** Two or more choices side by side, one of them picked. */
/** Puts a line of text into the middle of a wider space. Some phones ignore the text's own centring there. */
fun Context.mid(t: TextView): LinearLayout = row { gravity = Gravity.CENTER; put(t) }

fun Context.pick(options: List<String>, chosen: Int, f: (Int) -> Unit): LinearLayout = row {
    background = shape(Kit.look.fill, 14)
    pad(4)
    options.forEachIndexed { i, s ->
        val on = i == chosen
        put(mid(text(s, 15.5, if (on) Kit.look.ink else Kit.look.ink2, if (on) Kit.strong else Kit.medium, 1)).apply {
            background = if (on) shape(Kit.look.surface, 11) else touch(null, 11)
            isSelected = on
            tap(s) { f(i) }
        }, 0, 40, 1f)
    }
}
