package app.naksha.nav

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager

/** The direction the phone points in. It runs only while the map is on the screen. */
class Facing(c: Context, private val turned: (Float) -> Unit) : SensorEventListener {
    private val sm = c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    @Suppress("DEPRECATION")
    private val screen = (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
    private val a = FloatArray(9)
    private val b = FloatArray(9)
    private val o = FloatArray(3)
    private var on = false
    private var last = 0L

    fun start() {
        if (on) return
        val s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) ?: return
        on = sm.registerListener(this, s, 120_000)
    }

    fun stop() { if (on) sm.unregisterListener(this); on = false }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.timestamp - last < 110_000_000) return
        last = e.timestamp
        SensorManager.getRotationMatrixFromVector(a, if (e.values.size > 4) e.values.copyOf(4) else e.values)
        val (x, y) = when (screen.rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(a, x, y, b)
        SensorManager.getOrientation(b, o)
        turned(((Math.toDegrees(o[0].toDouble()) + 360) % 360).toFloat())
    }

    override fun onAccuracyChanged(s: Sensor?, n: Int) {}
}
