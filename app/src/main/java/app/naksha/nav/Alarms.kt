package app.naksha.nav

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.naksha.MainActivity
import app.naksha.R
import app.naksha.app
import app.naksha.core.objects
import org.json.JSONArray
import org.json.JSONObject

/** "Leave now" reminders. They ring even when the app is closed, and are set again after a restart of the phone. */
object Alarms {
    class Bell(val id: Int, val time: Long, val title: String, val text: String) { fun json(): JSONObject = JSONObject().put("i", id).put("t", time).put("n", title).put("x", text) }

    fun all(c: Context): List<Bell> = JSONArray(c.app.prefs.text("bells", "[]")).objects().map { Bell(it.getInt("i"), it.getLong("t"), it.getString("n"), it.getString("x")) }.filter { it.time > System.currentTimeMillis() - 60_000 }
    private fun keep(c: Context, l: List<Bell>) = c.app.prefs.put("bells", JSONArray(l.map { it.json() }).toString())

    /** One ten minutes ahead, to get ready, and one when it is time. */
    fun leave(c: Context, leave: Long, to: String, detail: String) {
        val id = ((leave / 60_000) % 1_000_000).toInt() * 2
        val now = System.currentTimeMillis()
        val new = listOf(Bell(id, leave - 600_000, "Leave in 10 minutes for $to", detail), Bell(id + 1, leave, "Time to leave for $to", detail)).filter { it.time > now + 20_000 }
        keep(c, all(c).filter { x -> new.none { it.id == x.id } } + new)
        for (b in new) arm(c, b)
    }

    fun drop(c: Context, b: Bell) { keep(c, all(c).filter { it.id != b.id }); (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(intent(c, b)) }
    fun again(c: Context) { val l = all(c); keep(c, l); for (b in l) arm(c, b) }

    private fun intent(c: Context, b: Bell) = PendingIntent.getBroadcast(c, b.id, Intent(c, Ring::class.java).putExtra("i", b.id).putExtra("n", b.title).putExtra("x", b.text), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun arm(c: Context, b: Bell) {
        val m = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT < 31 || m.canScheduleExactAlarms()) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, b.time, intent(c, b)) else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, b.time, intent(c, b))
    }

    class Ring : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BOOT_COMPLETED) { again(c); Diary.start(c); return }
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel("leave", "Time to leave", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
            val open = PendingIntent.getActivity(c, 7, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(i.getIntExtra("i", 0) + 1000, Notification.Builder(c, "leave").setSmallIcon(R.drawable.ic_nav).setContentTitle(i.getStringExtra("n")).setContentText(i.getStringExtra("x")).setStyle(Notification.BigTextStyle().bigText(i.getStringExtra("x")))
                .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build())
        }
    }
}
