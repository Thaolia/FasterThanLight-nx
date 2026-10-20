package com.pocketwormhole.nx

import org.newdawn.slick.util.Log

/** Routes the engine's logging to the native log (stdout / nxlink and sdmc:/switch/wormhole/log.txt). */
object NativeLogSink : Log.Sink {
    override fun log(level: Log.Level, message: String, e: Throwable?) {
        SwitchNative.log("[" + level + "] " + message)
        var cause: Throwable? = e
        var depth = 0
        while (cause != null && depth < 4) {
            SwitchNative.log((if (depth == 0) "  " else "  caused by: ") + cause)
            for (frame in cause.stackTrace) {
                SwitchNative.log("    at " + frame.className + "." + frame.methodName + ":" + frame.lineNumber)
            }
            cause = cause.cause
            depth++
        }
    }
}
