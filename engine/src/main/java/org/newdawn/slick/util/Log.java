package org.newdawn.slick.util;

/**
 * Minimal replacement for Slick's logging. Messages go to a pluggable {@link Sink}; the default
 * prints to the standard streams (desktop, Switch via nxlink / log file), Android installs a
 * logcat sink from its activity.
 */
public final class Log {
    public enum Level { DEBUG, INFO, WARN, ERROR }

    public interface Sink {
        void log(Level level, String message, Throwable e);
    }

    private static Sink sink = new Sink() {
        @Override
        public void log(Level level, String message, Throwable e) {
            java.io.PrintStream out = level == Level.ERROR || level == Level.WARN ? System.err : System.out;
            out.println("[XFTL " + level + "] " + message);
            if (e != null) {
                e.printStackTrace(out);
            }
            out.flush();
        }
    };

    private static boolean debugEnabled = false;

    private Log() {
    }

    public static void setSink(Sink newSink) {
        sink = newSink;
    }

    /** Verbose audio/asset tracing (was SoftAL.isDumping() on Android). */
    public static boolean isDebugEnabled() {
        return debugEnabled;
    }

    public static void setDebugEnabled(boolean enabled) {
        debugEnabled = enabled;
    }

    public static void info(String message) {
        sink.log(Level.INFO, message, null);
    }

    public static void info(String message, Throwable e) {
        sink.log(Level.INFO, message, e);
    }

    public static void info(Throwable e) {
        sink.log(Level.INFO, "", e);
    }

    public static void warn(String message) {
        sink.log(Level.WARN, message, null);
    }

    public static void warn(String message, Throwable e) {
        sink.log(Level.WARN, message, e);
    }

    public static void warn(Throwable e) {
        sink.log(Level.WARN, "", e);
    }

    public static void error(String message) {
        sink.log(Level.ERROR, message, null);
    }

    public static void error(String message, Throwable e) {
        sink.log(Level.ERROR, message, e);
    }

    public static void error(Throwable e) {
        sink.log(Level.ERROR, "", e);
    }

    public static void debug(String message) {
        sink.log(Level.DEBUG, message, null);
    }

    public static void debug(String message, Throwable e) {
        sink.log(Level.DEBUG, message, e);
    }

    public static void debug(Throwable e) {
        sink.log(Level.DEBUG, "", e);
    }
}
