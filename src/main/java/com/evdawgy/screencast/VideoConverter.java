package com.evdawgy.screencast;

import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Downloads (if needed) and converts a video into a .scv sized for a screen. Runs off the main thread. */
final class VideoConverter {
    private VideoConverter() {}

    /** Turns common share links into direct-download links. */
    static String directLink(String url) {
        if (url.contains("dropbox.com")) {
            return url.replace("?dl=0", "?dl=1").replace("&dl=0", "&dl=1")
                    + (url.contains("dl=") ? "" : (url.contains("?") ? "&dl=1" : "?dl=1"));
        }
        if (url.contains("drive.google.com") || url.contains("docs.google.com")) {
            Matcher m = Pattern.compile("/d/([A-Za-z0-9_-]+)").matcher(url);
            Matcher q = Pattern.compile("[?&]id=([A-Za-z0-9_-]+)").matcher(url);
            String id = m.find() ? m.group(1) : q.find() ? q.group(1) : null;
            // drive.usercontent + confirm=t skips the "can't scan this file for viruses" page on big files.
            if (id != null) return "https://drive.usercontent.google.com/download?id=" + id + "&export=download&confirm=t";
        }
        return url;
    }

    static String hash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    static File download(String url, File dest, long maxBytes, Consumer<String> progress) throws IOException, InterruptedException {
        if (dest.isFile() && dest.length() > 0) return dest;
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "Mozilla/5.0 ScreenCast")
                .GET().build();
        HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() / 100 != 2) throw new IOException("Download failed: HTTP " + res.statusCode());
        String type = res.headers().firstValue("content-type").orElse("");
        if (type.startsWith("text/html")) {
            if (url.contains("google.com")) {
                throw new IOException("Google Drive sent a web page instead of the video. Set the file's sharing to "
                        + "'Anyone with the link' (General access), then try again.");
            }
            throw new IOException("That link gives a web page, not a video file. Use a direct download link.");
        }
        File tmp = new File(dest.getPath() + ".part");
        long total = 0, nextReport = 25L << 20;
        try (InputStream in = res.body(); OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
                if (total > maxBytes) throw new IOException("Video is bigger than max-download-mb.");
                if (total >= nextReport) {
                    progress.accept("Downloaded " + (total >> 20) + " MB...");
                    nextReport += 25L << 20;
                }
            }
        }
        if (!tmp.renameTo(dest)) throw new IOException("Couldn't save the download.");
        return dest;
    }

    static void convert(File input, File output, int width, int height, int fps, boolean dither,
                        Consumer<String> progress) throws Exception {
        Palette.init();
        File tmp = new File(output.getPath() + ".part");
        try (FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(input)) {
            grabber.start();
            long lengthUs = Math.max(1, grabber.getLengthInTime());
            Java2DFrameConverter converter = new Java2DFrameConverter();
            BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            int[] argb = new int[width * height];
            double stepUs = 1_000_000.0 / fps;
            double nextUs = 0;
            int lastPercent = -1;
            byte[] last = null;

            try (Scv.Writer writer = new Scv.Writer(tmp, fps, width, height)) {
                Frame frame;
                while ((frame = grabber.grabImage()) != null) {
                    long ts = grabber.getTimestamp();
                    if (ts + 1 < nextUs && last != null) continue;
                    BufferedImage img = converter.convert(frame);
                    if (img == null) continue;
                    drawFitted(canvas, img);
                    canvas.getRGB(0, 0, width, height, argb, 0, width);
                    last = Palette.convert(argb, width, height, dither);
                    // Write this picture for every output frame it covers (handles low-fps sources).
                    do {
                        writer.write(last);
                        nextUs += stepUs;
                    } while (nextUs <= ts);

                    int percent = (int) Math.min(100, ts * 100 / lengthUs);
                    if (percent / 10 != lastPercent / 10) {
                        progress.accept("Converting... " + percent + "%");
                        lastPercent = percent;
                    }
                }
            }
            grabber.stop();
        }
        if (output.exists() && !output.delete()) throw new IOException("Couldn't replace old cache file.");
        if (!tmp.renameTo(output)) throw new IOException("Couldn't save the converted video.");
    }

    /** Scales the video to fit the screen, keeping its shape, with black bars. */
    private static void drawFitted(BufferedImage canvas, BufferedImage img) {
        int cw = canvas.getWidth(), ch = canvas.getHeight();
        double scale = Math.min((double) cw / img.getWidth(), (double) ch / img.getHeight());
        int w = (int) Math.round(img.getWidth() * scale), h = (int) Math.round(img.getHeight() * scale);
        Graphics2D g = canvas.createGraphics();
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, cw, ch);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, (cw - w) / 2, (ch - h) / 2, w, h, null);
        g.dispose();
    }
}
