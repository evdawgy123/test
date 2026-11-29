package com.evdawgy.screencast;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** Streams frames from a .scv file on a background thread; the main thread shows them on time. */
final class Playback {
    private static final byte[] END = new byte[0];

    final File file;
    final String audioSource;
    final String audioId;
    final boolean loop;
    final int fps;
    private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(48);
    private final Thread loader;
    private volatile boolean stopped;
    long startMillis;
    private long shownIndex = -1;
    volatile boolean finished;
    FrameSender sender;
    Thread senderThread;

    Playback(File file, String audioSource, String screenName, boolean loop) throws IOException {
        this.file = file;
        this.audioSource = audioSource;
        this.audioId = "screencast-" + screenName.toLowerCase();
        this.loop = loop;
        try (Scv.Reader r = new Scv.Reader(file)) {
            this.fps = Math.max(1, r.fps);
        }
        loader = new Thread(this::load, "ScreenCast-" + screenName);
        loader.setDaemon(true);
    }

    void start() {
        startMillis = System.currentTimeMillis();
        loader.start();
    }

    private void load() {
        try {
            do {
                try (Scv.Reader r = new Scv.Reader(file)) {
                    byte[] f;
                    while (!stopped && (f = r.next()) != null) {
                        while (!stopped && !queue.offer(f, 100, TimeUnit.MILLISECONDS)) { /* wait for space */ }
                    }
                }
            } while (loop && !stopped);
            while (!stopped && !queue.offer(END, 100, TimeUnit.MILLISECONDS)) { /* wait */ }
        } catch (IOException | InterruptedException e) {
            queue.offer(END);
        }
    }

    /**
     * Called every tick. Returns the frame to show now (dropping any we're behind on), or null if nothing new.
     */
    byte[] poll() {
        if (finished) return null;
        long due = (System.currentTimeMillis() - startMillis) * fps / 1000;
        byte[] latest = null;
        while (shownIndex < due) {
            byte[] f = queue.poll();
            if (f == null) break; // loader is behind; try again next tick
            if (f == END) {
                finished = true;
                break;
            }
            latest = f;
            shownIndex++;
        }
        return latest;
    }

    long elapsedMillis() {
        return System.currentTimeMillis() - startMillis;
    }

    boolean isStopped() {
        return stopped;
    }

    void stop() {
        stopped = true;
        loader.interrupt();
        if (senderThread != null) senderThread.interrupt();
    }
}
