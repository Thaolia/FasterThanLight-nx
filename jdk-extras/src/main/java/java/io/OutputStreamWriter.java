/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

package java.io;

import java.nio.charset.Charset;

/**
 * Clearwing VM runtime class (v3.1.3) extended for Wormhole NX with the
 * {@link #OutputStreamWriter(OutputStream, Charset)} constructor, which kotlin-stdlib
 * (File.writer / OutputStream.writer) and java.nio.file.Files.newBufferedWriter use.
 * Overrides the bundled runtime class through the transpiler --input (last definition wins).
 */
public class OutputStreamWriter extends Writer {
    private OutputStream os;
    private String enc;

    public OutputStreamWriter(OutputStream os) {
        this.os = os;
        enc = "UTF-8";
    }

    public OutputStreamWriter(OutputStream os, String enc) throws UnsupportedEncodingException {
        this.os = os;
        this.enc = enc;
    }

    public OutputStreamWriter(OutputStream os, Charset charset) {
        this.os = os;
        this.enc = charset.displayName();
    }

    public OutputStreamWriter(OutputStream os, java.nio.charset.CharsetEncoder encoder) {
        this.os = os;
        this.enc = encoder.charset().displayName();
    }

    public void close() throws IOException {
        os.close();
    }

    public void flush() throws IOException {
        os.flush();
    }

    public void write(char[] cbuf, int off, int len) throws IOException {
        write(new String(cbuf, off, len));
    }

    public void write(int c) throws IOException {
        write(new String(new char[] {(char) c}));
    }

    public void write(String str, int off, int len) throws IOException {
        if (off > 0 || len != str.length()) {
            str = str.substring(off, off + len);
        }
        os.write(str.getBytes(enc));
    }

    public void write(CharSequence csq) throws IOException {
        write(csq.toString());
    }
}
