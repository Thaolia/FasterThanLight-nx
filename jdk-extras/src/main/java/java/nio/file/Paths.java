package java.nio.file;

import java.net.URI;

/** Wormhole NX jdk-extras: Path factory over {@link UnixPath}. */
public final class Paths {
    private Paths() {
    }

    public static Path get(String first, String... more) {
        if (more == null || more.length == 0) {
            return new UnixPath(first);
        }
        StringBuilder sb = new StringBuilder(first);
        for (String segment : more) {
            if (segment.isEmpty()) {
                continue;
            }
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '/') {
                sb.append('/');
            }
            sb.append(segment);
        }
        return new UnixPath(sb.toString());
    }

    public static Path get(URI uri) {
        return new UnixPath(uri.getPath());
    }
}
