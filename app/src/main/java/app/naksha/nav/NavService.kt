package app.naksha.nav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.naksha.App
import app.naksha.MainActivity
import app.naksha.R
import app.naksha.core.Fmt
import java.util.Locale

/** Keeps guidance running with the screen off or another app in front. */
class NavService : Service() {
    private val app get() = application as App
    private var on = false
    private val hear: (Location) -> Unit = { l -> app.trip?.heard(l); show() }
    private var lastText = ""

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop" || app.trip == null) { app.endTrip(); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("nav", "Navigation", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(1, note())
        if (!on) { on = true; app.loc.listen(1000, hear) }
        return START_NOT_STICKY
    }

    private fun texts(): Pair<String, String> {
        val t = app.trip ?: return "Navigation" to ""
        val g = t.guide
        val n = g.next
        val title = if (g.arrived) "You have arrived" else if (t.finding) "Finding a new route" else if (n == null) "Continue" else Fmt.near(g.toNext) + "  ·  " + n.text.trimEnd('.')
        return title to Fmt.duration(g.secondsLeft) + " left, " + Fmt.distance(g.left)
    }

    private fun note(): Notification {
        val (title, text) = texts()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, NavService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "nav").setSmallIcon(R.drawable.ic_nav).setContentTitle(title).setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_NAVIGATION).setVisibility(Notification.VISIBILITY_PUBLIC).addAction(Notification.Action.Builder(null, "End", stop).build()).build()
    }

    private fun show() {
        val s = texts().toString()
        if (s == lastText || app.trip == null) return
        lastText = s
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, note())
    }

    override fun onTaskRemoved(i: Intent?) { app.endTrip(); stopSelf() }

    override fun onDestroy() {
        app.loc.drop(hear)
        super.onDestroy()
    }
}

/** Spoken directions. Music is turned down while it talks. */
class Voice(c: Context) : TextToSpeech.OnInitListener {
    private val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val tts = TextToSpeech(c, this)
    private var ready = false
    private var waiting: String? = null
    var muted = false
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(how).build()

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        for (l in listOf(Locale("en", "IN"), Locale.US)) if (tts.setLanguage(l) >= TextToSpeech.LANG_AVAILABLE) break
        tts.setAudioAttributes(how)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { am.abandonAudioFocusRequest(focus) }
            @Deprecated("Needed below Android 5")
            override fun onError(id: String?) { am.abandonAudioFocusRequest(focus) }
        })
        ready = true
        waiting?.let(::say)
        waiting = null
    }

    fun say(s: String) {
        if (muted) return
        if (!ready) { waiting = s; return }
        am.requestAudioFocus(focus)
        tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "n")
    }

    fun hush() { tts.stop(); am.abandonAudioFocusRequest(focus) }
    fun close() { hush(); tts.shutdown() }
}
