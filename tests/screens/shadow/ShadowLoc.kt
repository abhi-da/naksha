package app.naksha.nav
import android.location.Location
import app.naksha.core.LL
class Loc(c: android.content.Context) {
    var at: LL? = null
    val last: Location? = null
    fun allowed() = true
    fun switchedOn() = true
    fun listen(every: Long, f: (Location) -> Unit) {}
    fun drop(f: (Location) -> Unit) {}
}
