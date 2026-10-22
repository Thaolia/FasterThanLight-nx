/*
 * Wormhole NX jdk-extras: java.util.zip.ZipFile for the Clearwing VM runtime, still on zziplib
 * like the bundled class, but with two fixes that matter for large Slipstream mods (.ftl files are
 * zips): reads go to zziplib a block at a time (the bundled stream had only read(), one native
 * call and one zzip_file_read per byte, so a stored entry cost one SD-card read per byte), and
 * getEntry looks names up in a map instead of scanning every entry.
 *
 * Licensed under the GNU General Public License version 2 with the "Classpath" exception, as the
 * Clearwing runtime sources.
 */
package java.util.zip;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;

/*JNI
#include <zzip/lib.h>
#include "java/util/zip/ZipEntry.h"
#include "java/util/ArrayList.h"
*/

public class ZipFile implements Closeable {
    public static final int OPEN_READ = 1;
    public static final int OPEN_DELETE = 4;

    private long handle;
    private final String name;
    private final ArrayList<ZipEntry> entries = new ArrayList<>();
    private final HashMap<String, ZipEntry> byName = new HashMap<>();

    public ZipFile(String name) throws IOException {
        this(new File(name), OPEN_READ);
    }

    public ZipFile(File file) throws IOException {
        this(file, OPEN_READ);
    }

    public ZipFile(File file, int mode) throws IOException {
        this(file, mode, null);
    }

    public ZipFile(String name, Charset charset) throws IOException {
        this(new File(name), OPEN_READ, charset);
    }

    public ZipFile(File file, Charset charset) throws IOException {
        this(file, OPEN_READ, charset);
    }

    public ZipFile(File file, int mode, Charset charset) throws IOException {
        this.name = file.getPath();
        handle = open0(name, entries);
        if (handle == 0) {
            throw new ZipException("Failed to open zip file " + name);
        }
        for (ZipEntry entry : entries) {
            if (!byName.containsKey(entry.getName())) {
                byName.put(entry.getName(), entry);
            }
        }
    }

    // Lists the entries into `entries` and returns the zzip directory handle, or 0.
    private static native long open0(String path, ArrayList entries); /*
        zzip_error_t error = ZZIP_NO_ERROR;
        ZZIP_DIR *zip = zzip_dir_open(path, &error);
        if (!zip)
            return 0;
        ZZIP_DIRENT dirent;
        while (zzip_dir_read(zip, &dirent)) {
            auto entry = (java_util_zip_ZipEntry *) gcAllocProtected(ctx, &class_java_util_zip_ZipEntry);
            entry->F_name = (jref) stringFromNative(ctx, dirent.d_name);
            entry->F_csize = dirent.d_csize;
            entry->F_size = dirent.st_size;
            entry->F_method = dirent.d_compr;
            entry->F_xdostime = -1;
            entry->F_crc = -1;
            M_java_util_ArrayList_add_java_lang_Object_R_boolean(ctx, entries, (jobject) entry);
            unprotectObject((jobject) entry);
        }
        return (jlong) zip;
    */

    private static native void closeZip0(long handle); /*
        zzip_dir_close((ZZIP_DIR *) handle);
    */

    private static native long openEntry0(long handle, String name); /*
        return (jlong) zzip_file_open((ZZIP_DIR *) handle, name, 0);
    */

    private static native int readEntry0(long entry, byte[] b, int off, int len); /*
        zzip_ssize_t n = zzip_file_read((ZZIP_FILE *) entry, b + off, (zzip_size_t) len);
        return n > 0 ? (jint) n : -1;
    */

    private static native void closeEntry0(long entry); /*
        zzip_file_close((ZZIP_FILE *) entry);
    */

    private void ensureOpen() {
        if (handle == 0) {
            throw new IllegalStateException("zip file closed");
        }
    }

    public String getComment() {
        return null;
    }

    public ZipEntry getEntry(String name) {
        if (name == null) {
            throw new NullPointerException("name");
        }
        ensureOpen();
        return byName.get(name);
    }

    public InputStream getInputStream(ZipEntry entry) throws IOException {
        if (entry == null) {
            throw new NullPointerException("entry");
        }
        ensureOpen();
        return new ZipFileInputStream(entry.getName());
    }

    public String getName() {
        return name;
    }

    public Enumeration<? extends ZipEntry> entries() {
        ensureOpen();
        return Collections.enumeration(entries);
    }

    public int size() {
        ensureOpen();
        return entries.size();
    }

    public void close() throws IOException {
        if (handle != 0) {
            closeZip0(handle);
            handle = 0;
        }
    }

    public String toString() {
        return name;
    }

    private class ZipFileInputStream extends InputStream {
        private long entryHandle;
        private final byte[] single = new byte[1];

        ZipFileInputStream(String entryName) throws IOException {
            entryHandle = openEntry0(handle, entryName);
            if (entryHandle == 0) {
                throw new ZipException("Failed to open entry " + entryName + " in " + name);
            }
        }

        private void ensureStreamOpen() throws IOException {
            if (entryHandle == 0) {
                throw new IOException("Stream closed");
            }
        }

        public int read() throws IOException {
            return read(single, 0, 1) == 1 ? single[0] & 0xff : -1;
        }

        public int read(byte[] b, int off, int len) throws IOException {
            ensureStreamOpen();
            if (b == null) {
                throw new NullPointerException();
            }
            if (off < 0 || len < 0 || len > b.length - off) {
                throw new IndexOutOfBoundsException();
            }
            if (len == 0) {
                return 0;
            }
            return readEntry0(entryHandle, b, off, len);
        }

        public void close() throws IOException {
            if (entryHandle != 0) {
                closeEntry0(entryHandle);
                entryHandle = 0;
            }
        }
    }
}
