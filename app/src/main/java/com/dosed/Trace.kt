package com.dosed

import android.util.Log

/**
 * One tag for everything worth watching from a device: `adb logcat -s Dosed`.
 *
 * The camera and the walkthrough are the two places where what went wrong cannot be worked out
 * from the screen: a photograph either processed or it did not, and the screen afterwards looks
 * the same either way (user, 2026-12-07). So the chain says so out loud, step by step, with the
 * timings, and one filter catches all of it.
 *
 * Nothing here is reported to anyone or kept anywhere: it is `logcat` and it ends when the phone
 * is unplugged. It never carries a medicine's name off the device.
 */
const val TAG = "Dosed"

fun trace(message: String) {
    Log.i(TAG, message)
}

fun traceWarn(message: String, error: Throwable? = null) {
    if (error == null) Log.w(TAG, message) else Log.w(TAG, message, error)
}
