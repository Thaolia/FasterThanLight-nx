package java.nio.file;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Wormhole NX jdk-extras: string-based Path with '/' separators. Device prefixes such as
 * "sdmc:" or "romfs:" (libnx) are kept as the root so "sdmc:/switch/wormhole" round-trips.
 * There is no default FileSystem in the Clearwing runtime; getFileSystem() is unsupported.
 */
public final class UnixPath implements Path {
    private final String path;

    UnixPath(String path) {
        this.path = normalizeSeparators(path);
    }

    private static String normalizeSeparators(String p) {
        String s = p.replace('\\', '/');
        // collapse duplicate separators, keep a leading "//"-free form
        while (s.contains("//")) {
            s = s.replace("//", "/");
        }
        if (s.length() > 1 && s.endsWith("/") && !s.endsWith(":/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    /** "sdmc:/" , "/" or "" for relative paths. */
    private String rootString() {
        int colon = path.indexOf(':');
        if (colon > 0 && path.length() > colon + 1 && path.charAt(colon + 1) == '/' && path.indexOf('/') == colon + 1) {
            return path.substring(0, colon + 2);
        }
        return path.startsWith("/") ? "/" : "";
    }

    private String[] segments() {
        String rest = path.substring(rootString().length());
        if (rest.isEmpty()) {
            return new String[0];
        }
        return rest.split("/");
    }

    @Override
    public FileSystem getFileSystem() {
        throw new UnsupportedOperationException("No default FileSystem in the Clearwing runtime");
    }

    @Override
    public boolean isAbsolute() {
        return !rootString().isEmpty();
    }

    @Override
    public Path getRoot() {
        String root = rootString();
        return root.isEmpty() ? null : new UnixPath(root);
    }

    @Override
    public Path getFileName() {
        String[] segs = segments();
        if (segs.length == 0) {
            return null;
        }
        return new UnixPath(segs[segs.length - 1]);
    }

    @Override
    public Path getParent() {
        String[] segs = segments();
        if (segs.length == 0) {
            return null;
        }
        if (segs.length == 1) {
            String root = rootString();
            return root.isEmpty() ? null : new UnixPath(root);
        }
        int cut = path.lastIndexOf('/');
        return new UnixPath(path.substring(0, cut));
    }

    @Override
    public int getNameCount() {
        return segments().length;
    }

    @Override
    public Path getName(int index) {
        return new UnixPath(segments()[index]);
    }

    @Override
    public Path subpath(int beginIndex, int endIndex) {
        String[] segs = segments();
        StringBuilder sb = new StringBuilder();
        for (int i = beginIndex; i < endIndex; i++) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(segs[i]);
        }
        return new UnixPath(sb.toString());
    }

    @Override
    public boolean startsWith(Path other) {
        UnixPath o = (UnixPath) other;
        if (!rootString().equals(o.rootString())) {
            return false;
        }
        String[] a = segments();
        String[] b = o.segments();
        if (b.length > a.length) {
            return false;
        }
        for (int i = 0; i < b.length; i++) {
            if (!a[i].equals(b[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean endsWith(Path other) {
        UnixPath o = (UnixPath) other;
        if (o.isAbsolute()) {
            return equals(o);
        }
        String[] a = segments();
        String[] b = o.segments();
        if (b.length > a.length) {
            return false;
        }
        for (int i = 0; i < b.length; i++) {
            if (!a[a.length - b.length + i].equals(b[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Path normalize() {
        String[] segs = segments();
        List<String> out = new ArrayList<String>();
        for (String s : segs) {
            if (s.equals(".") || s.isEmpty()) {
                continue;
            }
            if (s.equals("..")) {
                if (!out.isEmpty() && !out.get(out.size() - 1).equals("..")) {
                    out.remove(out.size() - 1);
                    continue;
                }
                if (isAbsolute()) {
                    continue;
                }
            }
            out.add(s);
        }
        StringBuilder sb = new StringBuilder(rootString());
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) {
                sb.append('/');
            }
            sb.append(out.get(i));
        }
        return new UnixPath(sb.toString());
    }

    @Override
    public Path resolve(Path other) {
        UnixPath o = (UnixPath) other;
        if (o.isAbsolute()) {
            return o;
        }
        if (o.path.isEmpty()) {
            return this;
        }
        if (path.isEmpty()) {
            return o;
        }
        if (path.endsWith("/")) {
            return new UnixPath(path + o.path);
        }
        return new UnixPath(path + "/" + o.path);
    }

    @Override
    public Path resolve(String other) {
        return resolve(new UnixPath(other));
    }

    @Override
    public Path relativize(Path other) {
        UnixPath o = (UnixPath) other;
        if (isAbsolute() != o.isAbsolute()) {
            throw new IllegalArgumentException("'other' is different type of Path");
        }
        String[] a = segments();
        String[] b = o.segments();
        int common = 0;
        while (common < a.length && common < b.length && a[common].equals(b[common])) {
            common++;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = common; i < a.length; i++) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append("..");
        }
        for (int i = common; i < b.length; i++) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(b[i]);
        }
        return new UnixPath(sb.toString());
    }

    @Override
    public URI toUri() {
        return new File(path).toURI();
    }

    @Override
    public Path toAbsolutePath() {
        if (isAbsolute()) {
            return this;
        }
        return new UnixPath(new File(path).getAbsolutePath());
    }

    @Override
    public Path toRealPath(LinkOption... options) throws IOException {
        Path absolute = toAbsolutePath().normalize();
        if (!new File(absolute.toString()).exists()) {
            throw new NoSuchFileException(absolute.toString());
        }
        return absolute;
    }

    @Override
    public File toFile() {
        return new File(path);
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
        throw new UnsupportedOperationException("WatchService");
    }

    @Override
    public Iterator<Path> iterator() {
        String[] segs = segments();
        List<Path> names = new ArrayList<Path>(segs.length);
        for (String s : segs) {
            names.add(new UnixPath(s));
        }
        return names.iterator();
    }

    @Override
    public int compareTo(Path other) {
        return path.compareTo(other.toString());
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof UnixPath && ((UnixPath) obj).path.equals(path);
    }

    @Override
    public int hashCode() {
        return path.hashCode();
    }

    @Override
    public String toString() {
        return path;
    }
}
