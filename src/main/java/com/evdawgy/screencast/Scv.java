package com.evdawgy.screencast;

import java.io.*;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * ".scv" = ScreenCast video: a tiny format of compressed map-colour frames.
 * Header: "SCV1", fps, width px, height px, frame count. Then per frame: length + deflated bytes.
 */
final class Scv {
    private static final int MAGIC = 0x53435631; // "SCV1"

    private Scv() {}

    static final class Writer implements Closeable {
        private final File file;
        private final DataOutputStream out;
        private final Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        private final byte[] buffer;
        private int frames;

        Writer(File file, int fps, int width, int height) throws IOException {
            this.file = file;
            this.out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 1 << 16));
            this.buffer = new byte[width * height + 1024];
            out.writeInt(MAGIC);
            out.writeInt(fps);
            out.writeInt(width);
            out.writeInt(height);
            out.writeInt(0); // frame count, patched on close
        }

        void write(byte[] frame) throws IOException {
            deflater.reset();
            deflater.setInput(frame);
            deflater.finish();
            int len = deflater.deflate(buffer);
            out.writeInt(len);
            out.write(buffer, 0, len);
            frames++;
        }

        @Override
        public void close() throws IOException {
            out.close();
            deflater.end();
            try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
                raf.seek(16);
                raf.writeInt(frames);
            }
        }
    }

    static final class Reader implements Closeable {
        final int fps, width, height, frameCount;
        private final DataInputStream in;
        private final Inflater inflater = new Inflater();
        private byte[] compressed = new byte[1 << 16];

        Reader(File file) throws IOException {
            in = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 1 << 16));
            if (in.readInt() != MAGIC) throw new IOException("Not a ScreenCast video: " + file.getName());
            fps = in.readInt();
            width = in.readInt();
            height = in.readInt();
            frameCount = in.readInt();
        }

        /** Next frame, or null at the end. */
        byte[] next() throws IOException {
            int len;
            try {
                len = in.readInt();
            } catch (EOFException e) {
                return null;
            }
            if (compressed.length < len) compressed = new byte[len];
            in.readFully(compressed, 0, len);
            byte[] frame = new byte[width * height];
            inflater.reset();
            inflater.setInput(compressed, 0, len);
            try {
                inflater.inflate(frame);
            } catch (DataFormatException e) {
                throw new IOException("Corrupt frame", e);
            }
            return frame;
        }

        @Override
        public void close() throws IOException {
            in.close();
            inflater.end();
        }
    }
}
