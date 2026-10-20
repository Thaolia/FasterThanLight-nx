package org.slf4j;

import org.newdawn.slick.util.Log;

/** SLF4J stand-in routing Slipstream's logging to the engine's Log facade. */
public final class LoggerFactory {
    private LoggerFactory() {
    }

    public static Logger getLogger(Class<?> clazz) {
        return getLogger(clazz.getName());
    }

    public static Logger getLogger(String name) {
        return new SimpleLogger(name);
    }

    private static final class SimpleLogger implements Logger {
        private final String name;

        SimpleLogger(String name) {
            this.name = name;
        }

        private String prefix(String msg) {
            return name + ": " + msg;
        }

        /** Expands SLF4J "{}" placeholders. */
        private static String format(String format, Object[] args) {
            if (args == null || args.length == 0 || format == null) {
                return format;
            }
            StringBuilder sb = new StringBuilder();
            int argIndex = 0;
            int i = 0;
            while (i < format.length()) {
                int brace = format.indexOf("{}", i);
                if (brace < 0 || argIndex >= args.length) {
                    sb.append(format, i, format.length());
                    break;
                }
                sb.append(format, i, brace);
                sb.append(args[argIndex++]);
                i = brace + 2;
            }
            return sb.toString();
        }

        private static Throwable trailingThrowable(Object[] args) {
            if (args != null && args.length > 0 && args[args.length - 1] instanceof Throwable) {
                return (Throwable) args[args.length - 1];
            }
            return null;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public boolean isTraceEnabled() {
            return false;
        }

        @Override
        public boolean isDebugEnabled() {
            return Log.isDebugEnabled();
        }

        @Override
        public boolean isInfoEnabled() {
            return true;
        }

        @Override
        public boolean isWarnEnabled() {
            return true;
        }

        @Override
        public boolean isErrorEnabled() {
            return true;
        }

        @Override
        public void trace(String msg) {
        }

        @Override
        public void trace(String format, Object arg) {
        }

        @Override
        public void trace(String format, Object arg1, Object arg2) {
        }

        @Override
        public void trace(String format, Object... arguments) {
        }

        @Override
        public void trace(String msg, Throwable t) {
        }

        @Override
        public void debug(String msg) {
            if (Log.isDebugEnabled()) {
                Log.debug(prefix(msg));
            }
        }

        @Override
        public void debug(String format, Object arg) {
            debug(format, new Object[] {arg});
        }

        @Override
        public void debug(String format, Object arg1, Object arg2) {
            debug(format, new Object[] {arg1, arg2});
        }

        @Override
        public void debug(String format, Object... arguments) {
            if (Log.isDebugEnabled()) {
                Log.debug(prefix(format(format, arguments)), trailingThrowable(arguments));
            }
        }

        @Override
        public void debug(String msg, Throwable t) {
            if (Log.isDebugEnabled()) {
                Log.debug(prefix(msg), t);
            }
        }

        @Override
        public void info(String msg) {
            Log.info(prefix(msg));
        }

        @Override
        public void info(String format, Object arg) {
            info(format, new Object[] {arg});
        }

        @Override
        public void info(String format, Object arg1, Object arg2) {
            info(format, new Object[] {arg1, arg2});
        }

        @Override
        public void info(String format, Object... arguments) {
            Log.info(prefix(format(format, arguments)), trailingThrowable(arguments));
        }

        @Override
        public void info(String msg, Throwable t) {
            Log.info(prefix(msg), t);
        }

        @Override
        public void warn(String msg) {
            Log.warn(prefix(msg));
        }

        @Override
        public void warn(String format, Object arg) {
            warn(format, new Object[] {arg});
        }

        @Override
        public void warn(String format, Object arg1, Object arg2) {
            warn(format, new Object[] {arg1, arg2});
        }

        @Override
        public void warn(String format, Object... arguments) {
            Log.warn(prefix(format(format, arguments)), trailingThrowable(arguments));
        }

        @Override
        public void warn(String msg, Throwable t) {
            Log.warn(prefix(msg), t);
        }

        @Override
        public void error(String msg) {
            Log.error(prefix(msg));
        }

        @Override
        public void error(String format, Object arg) {
            error(format, new Object[] {arg});
        }

        @Override
        public void error(String format, Object arg1, Object arg2) {
            error(format, new Object[] {arg1, arg2});
        }

        @Override
        public void error(String format, Object... arguments) {
            Log.error(prefix(format(format, arguments)), trailingThrowable(arguments));
        }

        @Override
        public void error(String msg, Throwable t) {
            Log.error(prefix(msg), t);
        }
    }
}
