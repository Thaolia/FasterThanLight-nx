package java.nio.file;

/*JNI
#include <cstdio>
*/

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Wormhole NX jdk-extras: java.nio.file.Files over java.io.File and the native file streams of the
 * Clearwing runtime. Covers what the engine, Slipstream and kotlin.io.path use.
 */
public final class Files {
    private Files() {
    }

    private static native boolean rename0(String from, String to); /*
        return rename(from, to) == 0;
    */

    private static File f(Path path) {
        return new File(path.toString());
    }

    private static boolean has(Object[] options, Object option) {
        if (options == null) {
            return false;
        }
        for (Object o : options) {
            if (o == option) {
                return true;
            }
        }
        return false;
    }

    public static boolean exists(Path path, LinkOption... options) {
        return f(path).exists();
    }

    public static boolean notExists(Path path, LinkOption... options) {
        return !f(path).exists();
    }

    public static boolean isRegularFile(Path path, LinkOption... options) {
        // The runtime's File.isFile() is !isDirectory(), true for missing files: check existence.
        File file = f(path);
        return file.exists() && !file.isDirectory();
    }

    public static boolean isDirectory(Path path, LinkOption... options) {
        return f(path).isDirectory();
    }

    public static boolean isReadable(Path path) {
        return f(path).exists();
    }

    public static boolean isWritable(Path path) {
        return f(path).exists();
    }

    public static boolean isSameFile(Path a, Path b) {
        return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
    }

    public static long size(Path path) throws IOException {
        File file = f(path);
        if (!file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        return file.length();
    }

    public static FileTime getLastModifiedTime(Path path, LinkOption... options) throws IOException {
        File file = f(path);
        if (!file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        return FileTime.fromMillis(file.lastModified());
    }

    public static Path createFile(Path path, FileAttribute<?>... attrs) throws IOException {
        File file = f(path);
        if (file.exists()) {
            throw new FileAlreadyExistsException(path.toString());
        }
        if (!file.createNewFile()) {
            throw new IOException("Could not create " + path);
        }
        return path;
    }

    public static Path createDirectory(Path path, FileAttribute<?>... attrs) throws IOException {
        File file = f(path);
        if (file.exists()) {
            throw new FileAlreadyExistsException(path.toString());
        }
        if (!file.mkdir()) {
            throw new IOException("Could not create directory " + path);
        }
        return path;
    }

    public static Path createDirectories(Path path, FileAttribute<?>... attrs) throws IOException {
        File file = f(path);
        if (file.isDirectory()) {
            return path;
        }
        if (file.exists()) {
            throw new FileAlreadyExistsException(path.toString());
        }
        if (!file.mkdirs() && !file.isDirectory()) {
            throw new IOException("Could not create directories " + path);
        }
        return path;
    }

    public static void delete(Path path) throws IOException {
        File file = f(path);
        if (!file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        if (file.isDirectory()) {
            String[] children = file.list();
            if (children != null && children.length > 0) {
                throw new DirectoryNotEmptyException(path.toString());
            }
        }
        if (!file.delete()) {
            throw new IOException("Could not delete " + path);
        }
    }

    public static boolean deleteIfExists(Path path) throws IOException {
        if (!f(path).exists()) {
            return false;
        }
        delete(path);
        return true;
    }

    public static Path move(Path source, Path target, CopyOption... options) throws IOException {
        File from = f(source);
        File to = f(target);
        if (!from.exists()) {
            throw new NoSuchFileException(source.toString());
        }
        if (to.exists()) {
            if (!has(options, StandardCopyOption.REPLACE_EXISTING)) {
                throw new FileAlreadyExistsException(target.toString());
            }
            if (!to.delete()) {
                throw new IOException("Could not replace " + target);
            }
        }
        // The Clearwing runtime's File.renameTo() always returns false; rename(2) keeps the move
        // atomic (and a still-open writer keeps pointing at the moved file, as on a JVM).
        if (rename0(from.getPath(), to.getPath())) {
            return target;
        }
        // Cross-device or unsupported rename: copy then delete.
        copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        if (!from.delete()) {
            throw new IOException("Could not remove " + source + " after copying");
        }
        return target;
    }

    public static Path copy(Path source, Path target, CopyOption... options) throws IOException {
        File from = f(source);
        File to = f(target);
        if (!from.exists()) {
            throw new NoSuchFileException(source.toString());
        }
        if (to.exists() && !has(options, StandardCopyOption.REPLACE_EXISTING)) {
            throw new FileAlreadyExistsException(target.toString());
        }
        if (from.isDirectory()) {
            if (!to.isDirectory() && !to.mkdir()) {
                throw new IOException("Could not create directory " + target);
            }
            return target;
        }
        InputStream in = new FileInputStream(from);
        try {
            copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            in.close();
        }
        return target;
    }

    public static long copy(InputStream in, Path target, CopyOption... options) throws IOException {
        File to = f(target);
        if (to.exists() && !has(options, StandardCopyOption.REPLACE_EXISTING)) {
            throw new FileAlreadyExistsException(target.toString());
        }
        OutputStream out = new FileOutputStream(to);
        long total = 0;
        try {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                total += n;
            }
        } finally {
            out.close();
        }
        return total;
    }

    public static InputStream newInputStream(Path path, OpenOption... options) throws IOException {
        File file = f(path);
        if (!file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        return new FileInputStream(file);
    }

    public static OutputStream newOutputStream(Path path, OpenOption... options) throws IOException {
        File file = f(path);
        boolean append = has(options, StandardOpenOption.APPEND);
        if (has(options, StandardOpenOption.CREATE_NEW) && file.exists()) {
            throw new FileAlreadyExistsException(path.toString());
        }
        if (options != null && options.length > 0 && !has(options, StandardOpenOption.CREATE)
                && !has(options, StandardOpenOption.CREATE_NEW) && !file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        return new FileOutputStream(file, append);
    }

    public static BufferedReader newBufferedReader(Path path) throws IOException {
        return newBufferedReader(path, Charset.forName("UTF-8"));
    }

    public static BufferedReader newBufferedReader(Path path, Charset cs) throws IOException {
        return new BufferedReader(new InputStreamReader(newInputStream(path), cs));
    }

    public static BufferedWriter newBufferedWriter(Path path, OpenOption... options) throws IOException {
        return newBufferedWriter(path, Charset.forName("UTF-8"), options);
    }

    public static BufferedWriter newBufferedWriter(Path path, Charset cs, OpenOption... options) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(newOutputStream(path, options), cs));
    }

    public static byte[] readAllBytes(Path path) throws IOException {
        InputStream in = newInputStream(path);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(1024, (int) Math.min(f(path).length(), Integer.MAX_VALUE)));
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) {
                bos.write(buffer, 0, n);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    public static String readString(Path path) throws IOException {
        return readString(path, Charset.forName("UTF-8"));
    }

    public static String readString(Path path, Charset cs) throws IOException {
        return new String(readAllBytes(path), cs.name());
    }

    public static List<String> readAllLines(Path path) throws IOException {
        return readAllLines(path, Charset.forName("UTF-8"));
    }

    public static List<String> readAllLines(Path path, Charset cs) throws IOException {
        BufferedReader reader = newBufferedReader(path, cs);
        try {
            List<String> lines = new ArrayList<String>();
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
            return lines;
        } finally {
            reader.close();
        }
    }

    public static Stream<String> lines(Path path) throws IOException {
        return Stream.fromList(readAllLines(path));
    }

    public static Path write(Path path, byte[] bytes, OpenOption... options) throws IOException {
        OutputStream out = newOutputStream(path, options);
        try {
            out.write(bytes);
        } finally {
            out.close();
        }
        return path;
    }

    public static Path write(Path path, Iterable<? extends CharSequence> lines, OpenOption... options) throws IOException {
        return write(path, lines, Charset.forName("UTF-8"), options);
    }

    public static Path write(Path path, Iterable<? extends CharSequence> lines, Charset cs, OpenOption... options)
            throws IOException {
        BufferedWriter writer = newBufferedWriter(path, cs, options);
        try {
            for (CharSequence line : lines) {
                writer.write(line.toString());
                writer.write("\n");
            }
        } finally {
            writer.close();
        }
        return path;
    }

    public static Path writeString(Path path, CharSequence csq, OpenOption... options) throws IOException {
        return write(path, csq.toString().getBytes(Charset.forName("UTF-8")), options);
    }

    public static Stream<Path> list(Path dir) throws IOException {
        File file = f(dir);
        if (!file.isDirectory()) {
            throw new NoSuchFileException(dir.toString());
        }
        String[] names = file.list();
        List<Path> out = new ArrayList<Path>();
        if (names != null) {
            for (String name : names) {
                out.add(dir.resolve(name));
            }
        }
        return Stream.fromList(out);
    }

    public static Stream<Path> walk(Path start, FileVisitOption... options) throws IOException {
        return walk(start, Integer.MAX_VALUE, options);
    }

    public static Stream<Path> walk(Path start, int maxDepth, FileVisitOption... options) throws IOException {
        if (!f(start).exists()) {
            throw new NoSuchFileException(start.toString());
        }
        List<Path> out = new ArrayList<Path>();
        walkInto(start, 0, maxDepth, out);
        return Stream.fromList(out);
    }

    private static void walkInto(Path path, int depth, int maxDepth, List<Path> out) {
        out.add(path);
        File file = f(path);
        if (depth >= maxDepth || !file.isDirectory()) {
            return;
        }
        String[] names = file.list();
        if (names == null) {
            return;
        }
        for (String name : names) {
            walkInto(path.resolve(name), depth + 1, maxDepth, out);
        }
    }

    @SuppressWarnings("unchecked")
    public static <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options)
            throws IOException {
        final File file = f(path);
        if (!file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        final long modified = file.lastModified();
        final boolean directory = file.isDirectory();
        final long length = file.length();
        final String key = file.getAbsolutePath();
        return (A) new BasicFileAttributes() {
            @Override
            public FileTime lastModifiedTime() {
                return FileTime.fromMillis(modified);
            }

            @Override
            public FileTime lastAccessTime() {
                return FileTime.fromMillis(modified);
            }

            @Override
            public FileTime creationTime() {
                return FileTime.fromMillis(modified);
            }

            @Override
            public boolean isRegularFile() {
                return !directory;
            }

            @Override
            public boolean isDirectory() {
                return directory;
            }

            @Override
            public boolean isSymbolicLink() {
                return false;
            }

            @Override
            public boolean isOther() {
                return false;
            }

            @Override
            public long size() {
                return length;
            }

            @Override
            public Object fileKey() {
                return key;
            }
        };
    }
}
