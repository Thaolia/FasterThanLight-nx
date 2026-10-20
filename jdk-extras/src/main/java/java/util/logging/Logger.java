package java.util.logging;

/** Wormhole NX jdk-extras: minimal java.util.logging routed to the standard streams. */
public class Logger {
    private final String name;
    private Level level = Level.INFO;

    protected Logger(String name) {
        this.name = name;
    }

    public static Logger getLogger(String name) {
        return new Logger(name);
    }

    public static Logger getGlobal() {
        return new Logger("global");
    }

    public String getName() {
        return name;
    }

    public void setLevel(Level newLevel) {
        level = newLevel;
    }

    public Level getLevel() {
        return level;
    }

    public boolean isLoggable(Level l) {
        return l.intValue() >= level.intValue();
    }

    public void log(Level l, String msg) {
        log(l, msg, (Throwable) null);
    }

    public void log(Level l, String msg, Object param) {
        log(l, msg + " " + param, (Throwable) null);
    }

    public void log(Level l, String msg, Throwable thrown) {
        if (!isLoggable(l)) {
            return;
        }
        java.io.PrintStream out = l.intValue() >= Level.WARNING.intValue() ? System.err : System.out;
        out.println("[" + l + "] " + name + ": " + msg);
        if (thrown != null) {
            thrown.printStackTrace(out);
        }
    }

    public void severe(String msg) {
        log(Level.SEVERE, msg);
    }

    public void warning(String msg) {
        log(Level.WARNING, msg);
    }

    public void info(String msg) {
        log(Level.INFO, msg);
    }

    public void config(String msg) {
        log(Level.CONFIG, msg);
    }

    public void fine(String msg) {
        log(Level.FINE, msg);
    }

    public void finer(String msg) {
        log(Level.FINER, msg);
    }

    public void finest(String msg) {
        log(Level.FINEST, msg);
    }
}
