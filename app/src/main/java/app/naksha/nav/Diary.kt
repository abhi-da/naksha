package app.naksha.nav

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import app.naksha.app
import app.naksha.core.Days
import app.naksha.core.LL

/**
 * Notes a position every few minutes for the private timeline, if you have switched it on. Android hands them over even
 * when the app is closed, so nothing has to keep running and GPS is not kept on for it.
 */
class Diary : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (!c.app.prefs.flag("diary")) { stop(c); return }
        @Suppress("DEPRECATION") val l = i.getParcelableExtra<Location>(LocationManager.KEY_LOCATION_CHANGED) ?: return
        c.app.days.add(Days.Fix(l.time, LL(l.latitude, l.longitude), l.accuracy))
        c.app.prefs.text("diary_keep", "365").toIntOrNull()?.takeIf { it > 0 }?.let { c.app.days.keep(it, System.currentTimeMillis()) }
    }

    companion object {
        private const val EVERY = 4 * 60_000L
        private const val APART = 60f
        private fun intent(c: Context) = PendingIntent.getBroadcast(c, 77, Intent(c, Diary::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        private fun manager(c: Context) = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        fun always(c: Context) = c.app.loc.allowed() && (Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)

        fun stop(c: Context) = manager(c).removeUpdates(intent(c))

        /** Registers again after a start of the app or of the phone. */
        @SuppressLint("MissingPermission")
        fun start(c: Context) {
            if (!c.app.prefs.flag("diary") || !c.app.loc.allowed()) return
            val m = manager(c)
            val on = m.allProviders
            val p = if (Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in on) listOf(LocationManager.FUSED_PROVIDER) else listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            try { for (x in p.filter { it in on }) m.requestLocationUpdates(x, EVERY, APART, intent(c)) } catch (e: SecurityException) { /* the permission was taken back */ }
        }
    }
}
