package com.dosed.ui.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Color.Companion.Black
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import com.dosed.trace
import com.dosed.vision.Level

/**
 * A spirit level over the camera preview: a ring with a bubble in it, green when the phone is flat
 * enough to measure from and red when it is not.
 *
 * It sits in the band above the medicine box, which the guide leaves empty, so it covers nothing
 * that is being photographed. It never stops the shutter (user, 2026-12-09): the person takes the
 * photograph and nothing else does, and a phone that cannot be held level, in bed or with a
 * tremor, must still be able to take one.
 *
 * Colour is not the only signal, for anyone who cannot separate red from green: the bubble leaves
 * the middle whenever the ring turns red, and how far it has gone says how far off flat the phone
 * is.
 */
@Composable
fun LevelBubble() {
    val reading = rememberLevel() ?: return
    Canvas(modifier = Modifier.fillMaxSize()) {
        val radius = size.width * RING_RADIUS
        val middle = Offset(size.width / 2f, size.width * RING_FROM_TOP)
        val colour = if (reading.level) LEVEL_GREEN else OFF_LEVEL_RED
        val outline = size.width * 0.013f
        val line = size.width * 0.006f

        // White-inside-black is the guide's rule, so that nothing vanishes into a dark placemat
        // or a light counter. Here the inside is the verdict's colour instead.
        drawCircle(Black, radius, middle, style = Stroke(outline))
        drawCircle(colour, radius, middle, style = Stroke(line))

        // The mark the bubble is trying to sit on.
        drawCircle(Black, size.width * 0.012f, middle, style = Stroke(outline * 0.5f))
        drawCircle(colour, size.width * 0.012f, middle, style = Stroke(line * 0.5f))

        val bubble = Offset(
            middle.x + (reading.x * radius).toFloat(),
            middle.y + (reading.y * radius).toFloat(),
        )
        drawCircle(Black, size.width * 0.030f, bubble)
        drawCircle(colour, size.width * 0.024f, bubble)
    }
}

/**
 * The gravity vector, smoothed, as Compose state.
 *
 * Raw readings jitter enough to make the bubble twitch while the phone is still, so each one moves
 * the kept value a fraction of the way rather than replacing it. Null until the first reading, and
 * on a phone with no such sensor it stays null and nothing is drawn.
 */
@Composable
private fun rememberLevel(): Level.Reading? {
    val context = LocalContext.current
    var reading by remember { mutableStateOf<Level.Reading?>(null) }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val held = DoubleArray(3)
        var begun = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 3) return
                for (axis in 0..2) {
                    val now = event.values[axis].toDouble()
                    held[axis] = if (begun) held[axis] + SMOOTHING * (now - held[axis]) else now
                }
                begun = true
                reading = Level.read(held[0], held[1], held[2])
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (manager != null && sensor != null) {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            trace("level: this phone reports no gravity, so no bubble")
        }
        onDispose { manager?.unregisterListener(listener) }
    }
    return reading
}

/** How much of a new reading to believe at once. */
private const val SMOOTHING = 0.18

private const val RING_RADIUS = 0.072f

/** Centred in the empty band above the medicine box. */
private const val RING_FROM_TOP = 0.105f

private val LEVEL_GREEN = Color(0xFF3DDC84)
private val OFF_LEVEL_RED = Color(0xFFFF4A3D)
