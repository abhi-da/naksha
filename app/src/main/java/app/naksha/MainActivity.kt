package app.naksha

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.naksha.core.LL
import app.naksha.core.Route
import app.naksha.nav.Diary
import app.naksha.nav.Facing
import app.naksha.nav.Trip
import app.naksha.nav.ShareFiles
import app.naksha.core.Track
import app.naksha.core.Trail
import app.naksha.net.Services
import app.naksha.ui.*
import app.naksha.core.Pace
import app.naksha.nav.Alarms
import app.naksha.nav.Wake
import app.naksha.net.Bg
import app.naksha.net.Osm

class MainActivity : Activity(), Hands {
    private lateinit var shell: Shell
    private var map: LibreMap? = null
    private var afterAsk: ((Boolean) -> Unit)? = null
    private var afterSpeech: ((String) -> Unit)? = null
    private var afterFile: ((String, ByteArray) -> Unit)? = null
    private var afterSave: Pair<ByteArray, (Boolean) -> Unit>? = null
    private var started = false
    private var mini = false
    private var opened = 0L
    private val facing by lazy { Facing(this) { map?.facing(it) } }
    private var resumed = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        build()
        if (b == null) {
            open(intent, true)
            if (!app.loc.allowed() && !app.prefs.flag("asked")) { app.prefs.flag("asked", false, true); askLocation { if (it) { shell.startLocation(); shell.applyLook() } } }
        }
    }

    private fun dark() = when (app.prefs.text("theme", "system")) { "light" -> false; "dark" -> true; else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }

    private fun build() {
        val old = map
        if (old != null) { if (resumed) old.pause(); if (started) old.stop(); old.destroy(); shell.stopLocation() }
        app.settings()
        Kit.start(this, dark())
        val cam = app.prefs.text("camera").split(",").mapNotNull { it.toDoubleOrNull() }
        val at = app.loc.at ?: if (cam.size == 3) LL(cam[0], cam[1]) else LL(19.076, 72.8777)
        val m = LibreMap(this, at, if (cam.size == 3) cam[2].coerceIn(2.0, 19.0) else 11.0)
        map = m
        app.roads.look()
        shell = Shell(this, this, m, app.prefs, app.tiles, app.loc)
        setContentView(shell)
        m.create(null)
        if (started) m.start()
        if (resumed) m.resume()
        val bars = WindowCompat.getInsetsController(window, shell)
        bars.isAppearanceLightStatusBars = !Kit.look.dark
        bars.isAppearanceLightNavigationBars = !Kit.look.dark
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        ViewCompat.setOnApplyWindowInsetsListener(shell) { _, i ->
            val s = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            shell.insets(s.top, s.bottom)
            i
        }
        ViewCompat.requestApplyInsets(shell)
        app.findTrek()
        app.trip?.let { t -> shell.go(NavPage(shell, t)) }
        if (started) shell.startLocation()
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); open(i, false) }

    private fun open(i: Intent?, fresh: Boolean) {
        if (i?.action == "app.naksha.GO" && app.trip == null) { val r = i.getStringExtra("to") ?: ""; if (!fresh) shell.home(); shell.post { shell.shortcut(r) }; return }
        i?.data?.takeIf { i.action == Intent.ACTION_VIEW && it.scheme == "naksha" }?.let { u -> setIntent(Intent()); if (fresh) shell.post { signedIn(u) } else signedIn(u); return }
        if (i?.action == "app.naksha.TREK") { if (app.track != null && shell.page !is RecordPage) shell.post { shell.go(RecordPage(shell)) }; return }
        @Suppress("DEPRECATION") val file = if (i?.action == Intent.ACTION_VIEW && i.data?.scheme == "content") i.data else if (i?.action == Intent.ACTION_SEND) i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)?.takeIf { it.scheme == "content" } else null
        if (file != null) { if (app.trip == null) shell.post { read(file) { n, t -> shell.openGpx(n, String(t, Charsets.UTF_8)) } }; return }
        val text = when (i?.action) { Intent.ACTION_VIEW -> i.dataString; Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); else -> null } ?: return
        if (app.trip != null) return
        if (fresh) shell.post { shell.receive(text) } else { shell.home(); shell.receive(text) }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (dark() != Kit.look.dark || resources.displayMetrics.density != Kit.density) build()
    }

    override fun onStart() { super.onStart(); started = true; map?.start(); shell.startLocation(); facing.start() }
    override fun onResume() { super.onResume(); resumed = true; map?.resume() }
    override fun onPause() { resumed = false; map?.pause(); super.onPause() }
    override fun onStop() { started = false; facing.stop(); map?.stop(); shell.stopLocation(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); map?.low() }
    override fun onDestroy() { map?.destroy(); map = null; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!shell.back()) { if (app.trip != null) moveTaskToBack(true) else @Suppress("DEPRECATION") super.onBackPressed() } }

    // A small window with the next turn, when another app comes to the front during a trip.
    override fun mini(on: Boolean) { mini = on }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (System.currentTimeMillis() - opened < 2000) return // Naksha itself opened something, such as the share list
        if (!mini || !packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        try { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(1, 1)).build()) } catch (e: IllegalStateException) { /* switched off for this app in the phone's settings */ }
    }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) { super.onPictureInPictureModeChanged(on, c); shell.page.small(on) }

    // Hands ----------------------------------------------------------------------------------------

    override fun askLocation(then: (Boolean) -> Unit) {
        afterAsk = then
        val want = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
        requestPermissions(want.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, r: IntArray) {
        val f = afterAsk ?: return
        afterAsk = null
        if (code == 6) { f(true); return }
        val ok = app.loc.allowed()
        if (ok) shell.applyLook()
        // Android stops asking after two refusals. Then only the settings screen can change it.
        else if (names.isNotEmpty() && r.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) && app.prefs.flag("refused")) open(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
        if (!ok) app.prefs.flag("refused", false, true)
        f(ok)
    }

    override fun listenToSpeech(then: (String) -> Unit) {
        afterSpeech = then
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).putExtra(RecognizerIntent.EXTRA_PROMPT, "Where to?"), 2)
        } catch (e: ActivityNotFoundException) {
            shell.say("This phone has no speech recognition app")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, d: Intent?) {
        if (code == 5) {
            val (b, f) = afterSave ?: return
            afterSave = null
            val u = d?.data
            if (result != RESULT_OK || u == null) return
            Bg.run({ (contentResolver.openOutputStream(u, "wt") ?: throw java.io.IOException("no file")).use { it.write(b) } }) { f(it.isSuccess) }
            return
        }
        if (code == 4) { val f = afterFile; afterFile = null; if (result == RESULT_OK && f != null) d?.data?.let { read(it, f) }; return }
        if (code != 2 || result != RESULT_OK) return
        d?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { afterSpeech?.invoke(it) }
    }

    override fun open(i: Intent) {
        opened = System.currentTimeMillis()
        try { startActivity(i) } catch (e: ActivityNotFoundException) { shell.say("No app on this phone can open that") }
    }

    override fun awake(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    override fun redraw() = build()
    override fun startTrip(route: Route, o: Services.Options, practice: Boolean): Trip = app.startTrip(route, o, practice)
    override fun endTrip() = app.endTrip()
    override fun muted(on: Boolean) = app.mute(on)
    override fun crash(): String? = app.crashFile.takeIf { it.exists() }?.readText()

    override fun guess(r: Route, at: java.util.Calendar) = Pace.guess(r, Pace.slot(at), app.memory::look)
    override fun remind(leave: Long, to: String, detail: String) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        Alarms.leave(this, leave, to, detail)
    }
    override fun bells() = Alarms.all(this).map { it.time to it.title }
    override fun unbell(time: Long) { for (b in Alarms.all(this)) if (b.time == time) Alarms.drop(this, b) }
    override fun wake(name: String, at: LL, due: Long) = Wake.set(this, name, at, due)
    override fun waking() = Wake.station
    override fun unwake() = Wake.stop(this)
    override val roads get() = app.roads
    override val dem get() = app.dem
    override val treks get() = app.treks
    override val track get() = app.track
    override fun startTrek(t: Track) = app.startTrek(t)
    override fun followTrek(t: Trail) = app.followTrek(t)
    override fun pauseTrek(on: Boolean) = app.pauseTrek(on)
    override fun endTrek() = app.endTrek()
    override fun shareTrek(file: String) = open(ShareFiles.send(this, file))
    override fun uncrash() { app.crashFile.delete() }
    override val villages get() = app.villages
    override val days get() = app.days
    override fun diary(on: Boolean) { app.prefs.flag("diary", false, on); if (on) Diary.start(this) else Diary.stop(this) }
    override fun always() = Diary.always(this)
    override fun askAlways(then: (Boolean) -> Unit) {
        if (!app.loc.allowed()) { askLocation { if (it) askAlways(then) else then(false) }; return }
        if (Build.VERSION.SDK_INT < 29 || always()) { then(true); return }
        afterAsk = { then(always()) }
        opened = System.currentTimeMillis()
        requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 6)
    }
    override fun saveFile(name: String, data: ByteArray, then: (Boolean) -> Unit) {
        afterSave = data to then
        opened = System.currentTimeMillis()
        try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, name), 5) } catch (e: ActivityNotFoundException) { shell.say("This phone has no file picker") }
    }
    override fun pickFile(then: (String, String) -> Unit) = pickBytes { n, b -> then(n, String(b, Charsets.UTF_8)) }
    override fun pickBytes(then: (String, ByteArray) -> Unit) {
        afterFile = then
        opened = System.currentTimeMillis()
        try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 4) } catch (e: ActivityNotFoundException) { shell.say("This phone has no file picker") }
    }

    /** Reads a file another app gave us, up to 60 MB. */
    private fun read(u: android.net.Uri, then: (String, ByteArray) -> Unit) = Bg.run({
        val name = contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Trek"
        val o = java.io.ByteArrayOutputStream()
        (contentResolver.openInputStream(u) ?: throw java.io.IOException("no file")).use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); if (o.size() > 60_000_000) throw java.io.IOException("too big") } }
        name to o.toByteArray()
    }) { r -> r.onSuccess { then(it.first, it.second) }; r.onFailure { shell.say("This file cannot be read") } }

    // OpenStreetMap account: the browser asks for the password, and comes back to naksha://osm with a code.
    override fun signIn(client: String) {
        val secret = Osm.secret()
        val state = Osm.secret().take(20)
        app.prefs.key("osm_client", client); app.prefs.key("osm_secret", secret); app.prefs.key("osm_state", state)   // the second step has to use the same ID as the first
        open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Osm.door(client, secret, state))))
    }
    override fun signOut() { app.prefs.key("osm_token", ""); app.prefs.key("osm_user", "") }
    private fun signedIn(u: android.net.Uri) {
        val state = app.prefs.key("osm_state")
        val code = u.getQueryParameter("code")
        app.prefs.key("osm_state", "")
        if (state.isEmpty() || u.getQueryParameter("state") != state || code == null) { shell.say("The sign-in did not work. Try again"); return }
        val client = app.prefs.key("osm_client").ifEmpty { Osm.CLIENT }
        val secret = app.prefs.key("osm_secret")
        app.prefs.key("osm_secret", "")
        Bg.run({ val t = Osm.token(client, code, secret); t to Osm.user(t) }) { r ->
            r.onSuccess { (t, n) -> app.prefs.key("osm_token", t); app.prefs.key("osm_user", n); shell.say("Signed in as $n"); shell.refresh(shell.page) }
            r.onFailure { shell.say("The sign-in did not work. ${shell.problem(it)}") }
        }
    }

    override fun keyboard(v: View, show: Boolean) {
        val im = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (show) v.post { im.showSoftInput(v, 0) } else im.hideSoftInputFromWindow(v.windowToken, 0)
    }
}
