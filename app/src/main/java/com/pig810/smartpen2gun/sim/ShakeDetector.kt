package com.pig810.smartpen2gun.sim

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * 「甩动开火」：原版 Gun Simulator 的招牌玩法——像端着真枪一样甩一下手机就击发。
 * 原理：低通估计重力方向，去掉重力后剩下的就是冲击加速度；超过阈值算一次甩动。
 */
class ShakeDetector(context: Context, private val onShake: () -> Unit) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gravity = FloatArray(3)
    private var armed = true
    private var lastFire = 0L

    fun start() {
        sensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        sm.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val v = event.values
        for (i in 0..2) gravity[i] = gravity[i] * 0.9f + v[i] * 0.1f
        val ax = v[0] - gravity[0]
        val ay = v[1] - gravity[1]
        val az = v[2] - gravity[2]
        val magnitude = sqrt(ax * ax + ay * ay + az * az)      // m/s²，静止时约 0
        if (armed && magnitude > THRESHOLD) {
            armed = false
            val now = SystemClock.elapsedRealtime()
            if (now - lastFire > MIN_INTERVAL_MS) {
                lastFire = now
                onShake()
            }
        } else if (!armed && magnitude < 5f) {
            armed = true     // 必须先停下来，才能触发下一次
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    companion object {
        /** 约比重力高 1.8 倍的冲击才算"甩" */
        const val THRESHOLD = 18f
        const val MIN_INTERVAL_MS = 320L
    }
}
