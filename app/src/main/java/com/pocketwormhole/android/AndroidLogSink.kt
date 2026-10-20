package com.pocketwormhole.android

import org.newdawn.slick.util.Log

/** Routes the engine's Slick-style logging to logcat. */
object AndroidLogSink : Log.Sink {
    private const val TAG = "XFTL"

    override fun log(level: Log.Level, message: String, e: Throwable?) {
        when (level) {
            Log.Level.DEBUG -> android.util.Log.d(TAG, message, e)
            Log.Level.INFO -> android.util.Log.i(TAG, message, e)
            Log.Level.WARN -> android.util.Log.w(TAG, message, e)
            Log.Level.ERROR -> android.util.Log.e(TAG, message, e)
        }
    }
}
