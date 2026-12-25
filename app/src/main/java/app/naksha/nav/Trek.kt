package app.naksha.nav

import android.app.*
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.MatrixCursor
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.OpenableColumns
import app.naksha.MainActivity
import app.naksha.R
import app.naksha.app
import app.naksha.core.*
import java.io.File
import java.io.FileNotFoundException

/** Records with the screen off, and tells you if you leave the trail. */
class TrekService : Service() {
    private var on = false
    private var lock: PowerManager.WakeLock? = null
    private var text = ""
    private val hear: (Location) -> Unit = { l ->
        app.track?.let { t ->
            t.heard(LL(l.latitude, l.longitude), if (l.hasAltitude()) l.altitude else Double.NaN, l.accuracy, l.time)?.let { app.treks.note(it) }
            if (t.lost()) alert(t)
        }
        show()
    }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val t = app.track ?: run { stopSelf(); return START_NOT_STICKY }
        when (i?.action) { "pause" -> t.paused = true; "go" -> t.paused = false }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("trek", "Trek recording", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel("trekoff", "Off the trail", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); vibrationPattern = longArrayOf(0, 500, 250, 500) })
        if (Build.VERSION.SDK_INT >= 29) startForeground(4, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(4, note())
        if (!on) {
            on = true
            lock = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "naksha:trek").apply { setReferenceCounted(false); acquire(16 * 3600_000L) }
            app.loc.listen(3000, hear)
        }
        return START_NOT_STICKY
    }

    private fun words(t: Track) = Fmt.distance(t.meters) + "  ·  " + Fmt.duration(t.moving / 1000.0) + (t.follow?.let { "  ·  ${Fmt.distance(maxOf(0.0, it.meters - t.done))} left" } ?: "")
    private fun open() = PendingIntent.getActivity(this, 14, Intent(this, MainActivity::class.java).setAction("app.naksha.TREK").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun note(): Notification {
        val t = app.track
        val go = PendingIntent.getService(this, 15, Intent(this, TrekService::class.java).setAction(if (t?.paused == true) "go" else "pause"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, "trek").setSmallIcon(R.drawable.ic_nav).setContentTitle(if (t?.paused == true) "Paused: ${t.name}" else t?.name ?: "Trek").setContentText(t?.let(::words) ?: "")
            .setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC).addAction(Notification.Action.Builder(null, if (t?.paused == true) "Go on" else "Pause", go).build()).build()
    }
    private fun show() { val t = app.track ?: return; val s = words(t) + t.paused; if (s != text) { text = s; (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(4, note()) } }
    private fun alert(t: Track) = (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(5, Notification.Builder(this, "trekoff").setSmallIcon(R.drawable.ic_nav)
        .setContentTitle("You are ${Fmt.distance(t.off)} off the trail").setContentText("Look at the map before you go on").setContentIntent(open()).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PUBLIC).build())

    override fun onDestroy() {
        app.loc.drop(hear)
        lock?.release()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(5)
        super.onDestroy()
    }
}

/** Hands one trek file to an app that you chose in the share list, and nothing else. */
class ShareFiles : ContentProvider() {
    private fun file(u: Uri): File {
        val dir = File(context!!.filesDir, "treks").canonicalFile
        val f = File(dir, u.lastPathSegment ?: "").canonicalFile
        if (f.parentFile != dir || !f.name.endsWith(".gpx") || f.name == "now.gpx" || !f.exists()) throw FileNotFoundException()
        return f
    }
    override fun onCreate() = true
    override fun getType(u: Uri) = "application/gpx+xml"
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor { if (mode != "r") throw SecurityException("read only"); return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = file(u).let { f -> val c = p ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE); MatrixCursor(c).apply { addRow(c.map { if (it == OpenableColumns.DISPLAY_NAME) f.name else if (it == OpenableColumns.SIZE) f.length() else null }) } }
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    companion object { fun send(c: Context, name: String): Intent {
        val u = Uri.Builder().scheme("content").authority("app.naksha.share").appendPath(name).build()
        return Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri("", u) }, "Share the trek")
    } }
}
