/*
 * Wormhole NX jdk-extras: a working RandomAccessFile for the Clearwing VM runtime (whose bundled
 * class only throws UnsupportedOperationException). Backed by a C stdio FILE* kept in the `file`
 * field, with Clearwing inline natives (this source directory is passed to the transpiler with
 * --source). The engine reads ftl.dat through seek()/readFully().
 *
 * Licensed under the GNU General Public License version 2 with the "Classpath" exception, as the
 * Clearwing runtime sources.
 */
package java.io;

/*JNI
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstring>
#include "java/io/RandomAccessFile.h"

// Read statistics for the platform's `perf:` log line (SwitchNative.cpp): ftl.dat is read through
// this class, so these show whether loading time is spent in SD-card reads.
std::atomic<int64_t> wormholeIoReads{0}, wormholeIoBytes{0}, wormholeIoNanos{0};
*/

public class RandomAccessFile implements Closeable {
    private long file;
    private final String path;

    public RandomAccessFile(String name, String mode) throws FileNotFoundException {
        this(new File(name), mode);
    }

    public RandomAccessFile(File file, String mode) throws FileNotFoundException {
        if (file == null) {
            throw new NullPointerException("file");
        }
        boolean writable;
        if (mode.equals("r")) {
            writable = false;
        } else if (mode.equals("rw") || mode.equals("rws") || mode.equals("rwd")) {
            writable = true;
        } else {
            throw new IllegalArgumentException("Illegal mode \"" + mode + "\"");
        }
        this.path = file.getPath();
        if (!open0(path, writable)) {
            throw new FileNotFoundException(path + " (" + (writable ? "cannot open for writing" : "no such file") + ")");
        }
    }

    private native boolean open0(String name, boolean writable); /*
        FILE *f = fopen(name, writable ? "r+b" : "rb");
        if (!f && writable)
            f = fopen(name, "w+b");
        if (!f)
            return false;
        ((java_io_RandomAccessFile *) self)->F_file = (jlong) f;
        return true;
    */

    private void ensureOpen() throws IOException {
        if (file == 0) {
            throw new IOException("Stream Closed");
        }
    }

    public int read() throws IOException {
        ensureOpen();
        return read0();
    }

    private native int read0(); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        int c = fgetc(f);
        return c == EOF ? -1 : c;
    */

    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    public int read(byte[] b, int off, int len) throws IOException {
        ensureOpen();
        if (b == null) {
            throw new NullPointerException();
        }
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        if (len == 0) {
            return 0;
        }
        return readBytes0(b, off, len);
    }

    private native int readBytes0(byte[] b, int off, int len); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        auto start = std::chrono::steady_clock::now();
        size_t n = fread(b + off, 1, (size_t) len, f);
        wormholeIoNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
        wormholeIoReads++;
        wormholeIoBytes += (int64_t) n;
        if (n == 0)
            return -1;
        return (jint) n;
    */

    public final void readFully(byte[] b) throws IOException {
        readFully(b, 0, b.length);
    }

    public final void readFully(byte[] b, int off, int len) throws IOException {
        int n = 0;
        while (n < len) {
            int count = read(b, off + n, len - n);
            if (count < 0) {
                throw new EOFException();
            }
            n += count;
        }
    }

    public int skipBytes(int n) throws IOException {
        if (n <= 0) {
            return 0;
        }
        long pos = getFilePointer();
        long len = length();
        long newpos = Math.min(pos + n, len);
        seek(newpos);
        return (int) (newpos - pos);
    }

    public final int readInt() throws IOException {
        int ch1 = read();
        int ch2 = read();
        int ch3 = read();
        int ch4 = read();
        if ((ch1 | ch2 | ch3 | ch4) < 0) {
            throw new EOFException();
        }
        return (ch1 << 24) + (ch2 << 16) + (ch3 << 8) + ch4;
    }

    public final int readUnsignedByte() throws IOException {
        int ch = read();
        if (ch < 0) {
            throw new EOFException();
        }
        return ch;
    }

    public final short readShort() throws IOException {
        int ch1 = read();
        int ch2 = read();
        if ((ch1 | ch2) < 0) {
            throw new EOFException();
        }
        return (short) ((ch1 << 8) + ch2);
    }

    public final int readUnsignedShort() throws IOException {
        int ch1 = read();
        int ch2 = read();
        if ((ch1 | ch2) < 0) {
            throw new EOFException();
        }
        return (ch1 << 8) + ch2;
    }

    public final byte readByte() throws IOException {
        int ch = read();
        if (ch < 0) {
            throw new EOFException();
        }
        return (byte) ch;
    }

    public final long readLong() throws IOException {
        return ((long) readInt() << 32) + (readInt() & 0xFFFFFFFFL);
    }

    public void write(int b) throws IOException {
        ensureOpen();
        write0(b);
    }

    private native void write0(int b); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        fputc(b & 0xFF, f);
    */

    public void write(byte[] b) throws IOException {
        write(b, 0, b.length);
    }

    public void write(byte[] b, int off, int len) throws IOException {
        ensureOpen();
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        if (len == 0) {
            return;
        }
        if (!writeBytes0(b, off, len)) {
            throw new IOException("Write failed: " + path);
        }
    }

    private native boolean writeBytes0(byte[] b, int off, int len); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        return fwrite(b + off, 1, (size_t) len, f) == (size_t) len;
    */

    public final void writeInt(int v) throws IOException {
        write((v >>> 24) & 0xFF);
        write((v >>> 16) & 0xFF);
        write((v >>> 8) & 0xFF);
        write(v & 0xFF);
    }

    public long getFilePointer() throws IOException {
        ensureOpen();
        return tell0();
    }

    private native long tell0(); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        return (jlong) ftell(f);
    */

    public void seek(long pos) throws IOException {
        ensureOpen();
        if (pos < 0) {
            throw new IOException("Negative seek offset");
        }
        if (!seek0(pos)) {
            throw new IOException("Seek failed: " + path);
        }
    }

    private native boolean seek0(long pos); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        return fseek(f, (long) pos, SEEK_SET) == 0;
    */

    public long length() throws IOException {
        ensureOpen();
        return length0();
    }

    private native long length0(); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        long pos = ftell(f);
        fseek(f, 0, SEEK_END);
        long len = ftell(f);
        fseek(f, pos, SEEK_SET);
        return (jlong) len;
    */

    public void setLength(long newLength) throws IOException {
        throw new IOException("setLength is not supported");
    }

    public final java.nio.channels.FileChannel getChannel() {
        return null;
    }

    @Override
    public void close() throws IOException {
        if (file != 0) {
            close0();
            file = 0;
        }
    }

    private native void close0(); /*
        FILE *f = (FILE *) ((java_io_RandomAccessFile *) self)->F_file;
        if (f)
            fclose(f);
        ((java_io_RandomAccessFile *) self)->F_file = 0;
    */
}
