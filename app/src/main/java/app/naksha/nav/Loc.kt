package app.naksha.nav

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.Looper
import app.naksha.core.LL

/** The phone's position, from Android itself. It works without Google Play services. */
class Loc(private val c: Context) {
    private val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val ears = LinkedHashMap<(Location) -> Unit, Long>()
    var last: Location? = null; private set
    val at get() = last?.let { LL(it.latitude, it.longitude) }

    fun allowed() = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    fun switchedOn() = lm.getProviders(true).any { it != LocationManager.PASSIVE_PROVIDER }

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) = heard(l)
        override fun onProviderEnabled(p: String) = restart()
        override fun onProviderDisabled(p: String) {}
        @Deprecated("Needed below Android 11")
        override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
    }

    private fun heard(l: Location) {
        val old = last
        // A rough position from the network must not replace a fresh one from GPS.
        if (old != null && l.time - old.time < 8000 && l.accuracy > old.accuracy * 2.5f && l.accuracy > 40) return
        last = l
        for (e in ears.keys.toList()) e(l)
    }

    /** every: wished time between positions, in milliseconds. */
    fun listen(every: Long, f: (Location) -> Unit) { ears[f] = every; restart() }
    fun drop(f: (Location) -> Unit) { if (ears.remove(f) != null) restart() }

    @SuppressLint("MissingPermission")
    fun restart() {
        lm.removeUpdates(listener)
        if (ears.isEmpty() || !allowed()) return
        val every = ears.values.min()
        val on = lm.getProviders(true)
        val fine = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val fused = Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in on
        // Guidance uses GPS alone, so that two sources cannot pull the arrow to and fro.
        val want = when {
            every <= 1500 && fine && LocationManager.GPS_PROVIDER in on -> listOf(LocationManager.GPS_PROVIDER)
            fused -> listOf(LocationManager.FUSED_PROVIDER)
            else -> listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        }
        for (p in want.filter { it in on }) try {
            if (last == null) lm.getLastKnownLocation(p)?.let { if (System.currentTimeMillis() - it.time < 3600_000) heard(it) }
            if (Build.VERSION.SDK_INT >= 31) lm.requestLocationUpdates(p, LocationRequest.Builder(every).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), c.mainExecutor, listener)
            else lm.requestLocationUpdates(p, every, 0f, listener, Looper.getMainLooper())
        } catch (e: SecurityException) {
            // Only the approximate position was allowed. GPS refuses then, the others work.
        }
    }
}
