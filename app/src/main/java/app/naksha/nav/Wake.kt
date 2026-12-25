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
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import app.naksha.MainActivity
import app.naksha.R
import app.naksha.app
import app.naksha.core.Fmt
import app.naksha.core.Geo
import app.naksha.core.LL
import app.naksha.net.Bg

/** Rings before your station. It goes by GPS; in a tunnel, where there is none, it goes by the timetable. */
class Wake : Service() {
    private var on = false
    private var to = LL(0.0, 0.0)
    private var name = ""
    private var due = 0L
    private var lastFix = 0L
    private var left = Double.MAX_VALUE
    private var ringing = false
    private var player: MediaPlayer? = null
    private var lock: PowerManager.WakeLock? = null
    private val hear: (Location) -> Unit = { l -> lastFix = System.currentTimeMillis(); left = Geo.meters(LL(l.latitude, l.longitude), to); if (soon(left, l.speed.toDouble())) ring() else show() }
    private val beat = object : Runnable { override fun run() { if (!on) return; if (!ringing && late(System.currentTimeMillis(), due, lastFix)) ring(); Bg.main.postDelayed(this, 15_000) } }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i == null || i.action == "stop") { stopSelf(); return START_NOT_STICKY }
        to = LL(i.getDoubleExtra("lat", 0.0), i.getDoubleExtra("lon", 0.0)); name = i.getStringExtra("name") ?: ""; due = i.getLongExtra("due", 0L)
        station = name
        lastFix = System.currentTimeMillis()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("wake", "Get-off alarm", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("wakenow", "Get off now", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
        if (Build.VERSION.SDK_INT >= 29) startForeground(2, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(2, note())
        if (!on) {
            on = true
            lock = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "naksha:wake").apply { setReferenceCounted(false); acquire(4 * 3600_000L) }
            app.loc.listen(10_000, hear)
            Bg.main.postDelayed(beat, 15_000)
        }
        return START_NOT_STICKY
    }

    private fun note(): Notification {
        val open = PendingIntent.getActivity(this, 8, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 9, Intent(this, Wake::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, if (ringing) "wakenow" else "wake").setSmallIcon(R.drawable.ic_nav).setContentTitle(if (ringing) "Get ready: $name is next" else "Alarm for $name")
            .setContentText(if (left < 1e9) "${Fmt.distance(left)} to go" else "Rings a few minutes before").setContentIntent(open).setOngoing(true).setOnlyAlertOnce(!ringing).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_ALARM)
            .addAction(Notification.Action.Builder(null, if (ringing) "I am awake" else "Cancel", stop).build()).build()
    }

    private fun show() { if (on) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(2, note()) }

    @Suppress("DEPRECATION")
    private fun ring() {
        if (ringing) return
        ringing = true
        show()
        (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400), 0))
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        try { player = MediaPlayer().apply { setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()); setDataSource(this@Wake, sound); isLooping = true; prepare(); start() } } catch (e: Exception) { /* it still shakes */ }
        // Nobody should be left with a phone that never stops.
        Bg.main.postDelayed({ if (on) stopSelf() }, 180_000)
    }

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        on = false
        station = ""
        Bg.main.removeCallbacks(beat)
        app.loc.drop(hear)
        player?.run { try { stop() } catch (e: IllegalStateException) { }; release() }
        player = null
        (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel()
        lock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        /** The station it is set for, or nothing. */
        var station = ""; private set
        /** About two minutes ahead at the speed of the train, and never less than 900 m. */
        fun soon(left: Double, speed: Double) = left < maxOf(900.0, minOf(speed * 130, 4500.0))
        /** No GPS for two minutes, and the timetable says two minutes to go. */
        fun late(now: Long, due: Long, lastFix: Long) = due > 0 && now - lastFix > 120_000 && now > due - 120_000

        fun set(c: Context, name: String, at: LL, due: Long) { c.startForegroundService(Intent(c, Wake::class.java).putExtra("name", name).putExtra("lat", at.lat).putExtra("lon", at.lon).putExtra("due", due)) }
        fun stop(c: Context) { c.stopService(Intent(c, Wake::class.java)) }
    }
}
