package com.premisave.auth.idverify;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Measures how good a photo of a document is: big enough, sharp, neither dark nor washed out. Pure Java, no libraries.
 * All measures are taken on a grey copy scaled down to at most 1000 pixels wide, so a 12 megapixel photo and a 2
 * megapixel photo of the same card give similar numbers.
 */
final class ImageAnalysis {

    private static final int WORKING_WIDTH = 1000;

    private ImageAnalysis() {
    }

    record Metrics(int width, int height, double sharpness, double brightness, double contrast, double glareShare) {
        int shortSide() {
            return Math.min(width, height);
        }
    }

    static boolean isJpeg(byte[] d) {
        return d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF;
    }

    static boolean isPng(byte[] d) {
        return d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G'
                && d[4] == 0x0D && d[5] == 0x0A && d[6] == 0x1A && d[7] == 0x0A;
    }

    /** Decodes a JPEG or PNG by its first bytes, not its name. Throws IllegalArgumentException for anything else. */
    static BufferedImage decode(byte[] data, long maxPixels) {
        if (!isJpeg(data) && !isPng(data)) {
            throw new IllegalArgumentException("Only JPEG and PNG pictures are accepted.");
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("The file is not a readable picture.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > maxPixels) {
                    throw new IllegalArgumentException("The picture is too large.");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new IllegalArgumentException("The file is not a readable picture.");
                }
                // Phones often store a portrait photo sideways and add a note saying how to turn it: follow the note.
                return flatten(applyOrientation(image, isJpeg(data) ? exifOrientation(data) : 1));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException iae) {
                throw iae;
            }
            throw new IllegalArgumentException("The file is not a readable picture.");
        }
    }

    /** Draws onto white as plain RGB, which removes transparency. */
    static BufferedImage flatten(BufferedImage source) {
        BufferedImage target = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, target.getWidth(), target.getHeight());
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    static Metrics measure(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        BufferedImage grey = grey(image, WORKING_WIDTH);
        int gw = grey.getWidth();
        int gh = grey.getHeight();
        byte[] px = ((DataBufferByte) grey.getRaster().getDataBuffer()).getData();

        double sum = 0;
        double sumSq = 0;
        long glare = 0;
        for (byte b : px) {
            int v = b & 0xFF;
            sum += v;
            sumSq += (double) v * v;
            if (v >= 250) {
                glare++;
            }
        }
        double n = px.length;
        double mean = sum / n;
        double contrast = Math.sqrt(Math.max(0, sumSq / n - mean * mean));

        // Variance of the Laplacian: a sharp page has strong edges, a blurred one has almost none.
        double lSum = 0;
        double lSumSq = 0;
        long count = 0;
        for (int y = 1; y < gh - 1; y++) {
            int row = y * gw;
            for (int x = 1; x < gw - 1; x++) {
                int i = row + x;
                double lap = (px[i - 1] & 0xFF) + (px[i + 1] & 0xFF) + (px[i - gw] & 0xFF) + (px[i + gw] & 0xFF) - 4.0 * (px[i] & 0xFF);
                lSum += lap;
                lSumSq += lap * lap;
                count++;
            }
        }
        double lMean = count == 0 ? 0 : lSum / count;
        double sharpness = count == 0 ? 0 : lSumSq / count - lMean * lMean;
        return new Metrics(w, h, sharpness, mean, contrast, glare / n);
    }

    /** A grey copy no wider than maxWidth. Never scaled up. */
    static BufferedImage grey(BufferedImage image, int maxWidth) {
        int w = image.getWidth();
        int h = image.getHeight();
        int tw = Math.min(w, maxWidth);
        int th = Math.max(1, (int) Math.round((double) h * tw / w));
        BufferedImage current = image;
        // Halve while far larger than the target; one big jump aliases thin strokes away.
        while (current.getWidth() / 2 >= tw && current.getWidth() / 2 >= 2) {
            current = scale(current, current.getWidth() / 2, Math.max(1, current.getHeight() / 2), BufferedImage.TYPE_INT_RGB);
        }
        return scale(current, tw, th, BufferedImage.TYPE_BYTE_GRAY);
    }

    private static BufferedImage scale(BufferedImage source, int width, int height, int type) {
        BufferedImage target = new BufferedImage(width, height, type);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    /** Turns or flips the picture the way the EXIF orientation tag (1 to 8) says, so a photo taken in portrait stands upright. */
    static BufferedImage applyOrientation(BufferedImage src, int orientation) {
        if (orientation < 2 || orientation > 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        AffineTransform t = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            default -> new AffineTransform(0, -1, 1, 0, 0, w);
        };
        BufferedImage target = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    /** Reads the orientation tag from a JPEG's EXIF block. Returns 1 (upright) when there is none. */
    static int exifOrientation(byte[] d) {
        try {
            int pos = 2;
            while (pos + 4 < d.length) {
                if ((d[pos] & 0xFF) != 0xFF) {
                    return 1;
                }
                int marker = d[pos + 1] & 0xFF;
                if (marker == 0xDA || marker == 0xD9) {
                    return 1;
                }
                int length = ((d[pos + 2] & 0xFF) << 8) | (d[pos + 3] & 0xFF);
                if (marker == 0xE1 && length >= 16 && d[pos + 4] == 'E' && d[pos + 5] == 'x'
                        && d[pos + 6] == 'i' && d[pos + 7] == 'f') {
                    return orientationFromTiff(d, pos + 10, pos + 2 + length);
                }
                pos += 2 + length;
            }
        } catch (RuntimeException e) {
            return 1;
        }
        return 1;
    }

    private static int orientationFromTiff(byte[] d, int tiff, int end) {
        boolean little = d[tiff] == 'I';
        int ifd = tiff + (int) readInt(d, tiff + 4, 4, little);
        if (ifd + 2 > end) {
            return 1;
        }
        int entries = (int) readInt(d, ifd, 2, little);
        for (int i = 0; i < entries; i++) {
            int entry = ifd + 2 + i * 12;
            if (entry + 12 > end) {
                return 1;
            }
            if (readInt(d, entry, 2, little) == 0x0112) {
                int value = (int) readInt(d, entry + 8, 2, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    private static long readInt(byte[] d, int offset, int bytes, boolean little) {
        long value = 0;
        for (int i = 0; i < bytes; i++) {
            value = (value << 8) | (d[offset + (little ? bytes - 1 - i : i)] & 0xFF);
        }
        return value;
    }
}
