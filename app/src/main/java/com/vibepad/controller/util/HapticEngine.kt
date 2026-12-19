package com.vibepad.controller.util

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class HapticEngine(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun pttDown() = oneShot(22L, 180)

    fun pttUp() = oneShot(10L, 100)

    fun confirm() = oneShot(16L, 150)

    fun reject() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val timings = longArrayOf(0L, 14L, 32L, 18L)
        val amps = intArrayOf(0, 140, 0, 170)
        runCatching {
            v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        }
    }


    fun agentAlert() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val timings = longArrayOf(0L, 65L, 70L, 65L, 70L, 110L)
        val amps = intArrayOf(0, 220, 0, 220, 0, 255)
        runCatching {
            v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        }
    }

    fun scrollTick() = oneShot(6L, 65)

    fun cursorTick() = oneShot(8L, 85)

    private fun oneShot(ms: Long, amplitude: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(ms, amplitude.coerceIn(1, 255)))
        }
    }
}
