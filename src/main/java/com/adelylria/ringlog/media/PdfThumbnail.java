package com.adelylria.ringlog.media;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import javax.swing.SwingUtilities;

/** Shared first-page thumbnails for record cards and their attachment galleries. */
public final class PdfThumbnail {
    public static final int MAX_WIDTH = 320;
    public static final int MAX_HEIGHT = 240;

    private static final long MAX_CACHE_BYTES = 4L * 1024 * 1024;
    private static final int MAX_CACHE_ENTRIES = 48;
    private static final Map<FileVersion, Cached> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    // Let only one thumbnail contend for the shared PDF rendering slot at a time.
    private static final ReentrantLock THUMBNAIL_RENDER = new ReentrantLock(true);
    private static long cacheBytes;

    private PdfThumbnail() { }

    /** Returns a shared read-only bitmap, or null if unavailable. Call off the EDT and never flush it. */
    public static BufferedImage load(Path file) {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("La miniatura del PDF debe cargarse fuera del hilo de la interfaz.");
        }
        if (Thread.currentThread().isInterrupted()) return null;

        Path path = file.toAbsolutePath().normalize();
        FileVersion version;
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            if (!attributes.isRegularFile()) return null;
            version = new FileVersion(path, attributes.fileKey(), attributes.lastModifiedTime(), attributes.size());
        } catch (IOException | SecurityException unavailable) {
            return null;
        }

        Cached hit = cached(version);
        if (hit != null) return hit.image();
        try {
            THUMBNAIL_RENDER.lockInterruptibly();
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            return null;
        }
        try {
            hit = cached(version);
            if (hit != null) return hit.image();
            BufferedImage image = null;
            try {
                image = PdfAttachmentPreview.render(path, 0, MAX_WIDTH, MAX_HEIGHT).image();
            } catch (InterruptedIOException cancelled) {
                return null;
            } catch (IOException unavailable) {
                if (Thread.currentThread().isInterrupted() || unavailable.getCause() instanceof OutOfMemoryError) return null;
                // Remember an unreadable version so repainting or reopening does not parse it again.
            }
            remember(version, new Cached(image));
            return image;
        } finally {
            THUMBNAIL_RENDER.unlock();
        }
    }

    private static Cached cached(FileVersion version) {
        synchronized (CACHE) {
            return CACHE.get(version);
        }
    }

    private static void remember(FileVersion version, Cached entry) {
        synchronized (CACHE) {
            CACHE.put(version, entry);
            cacheBytes += entry.bytes();
            var oldest = CACHE.values().iterator();
            while (cacheBytes > MAX_CACHE_BYTES || CACHE.size() > MAX_CACHE_ENTRIES) {
                cacheBytes -= oldest.next().bytes();
                oldest.remove();
            }
        }
    }

    private record FileVersion(Path path, Object fileKey, FileTime modified, long size) { }

    private record Cached(BufferedImage image) {
        long bytes() {
            return image == null ? 0 : (long) image.getWidth() * image.getHeight() * Integer.BYTES;
        }
    }
}
