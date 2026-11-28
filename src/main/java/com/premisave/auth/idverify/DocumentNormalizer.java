package com.premisave.auth.idverify;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the card or page in a photo, cuts it out, stands it upright and straightens it, so the checks and the text reader
 * work on the document itself and not on the table around it. Plain image processing in Java, no model and no library:
 * the document is the big light (or dark) shape that differs from its surroundings, its four corners are found, and the
 * shape between them is stretched back to a rectangle. That fixes a card photographed small in the frame, sideways,
 * upside down, tilted, or from an angle.
 *
 * When nothing card shaped is found (the document fills the whole frame, or the background is as light as the card), the
 * picture is returned unchanged and the usual checks apply to the whole picture. This class never throws.
 */
final class DocumentNormalizer {

    /** The picture is searched at this size at most; the cut itself is made from the original pixels. */
    private static final int ANALYSIS_SIDE = 800;
    /** The shape must cover this share of the frame: less is a stray patch, more means the document fills the frame. */
    private static final double MIN_AREA = 0.06;
    private static final double MAX_AREA = 0.94;
    /** How much of its corners' quadrilateral, or failing that of its bounding rectangle, the shape fills. A card is close to 1; a hand holding it or a shadow is not. */
    private static final double MIN_FILL_QUAD = 0.9;
    private static final double MIN_FILL_RECT = 0.78;
    /** Long side over short side. An ID card is 1.59, a passport page 1.42. */
    private static final double MIN_ASPECT = 1.15;
    private static final double MAX_ASPECT = 2.1;
    private static final int MAX_OUTPUT_LONG_SIDE = 3200;
    /** The cut is made a little wider than the found edge, so the print right at the edge is not lost. */
    private static final double MARGIN = 1.012;

    private DocumentNormalizer() {
    }

    /**
     * @param image     the document upright and straight, or the original picture when no document was found
     * @param cardFound true when a document was cut out
     */
    record Result(BufferedImage image, boolean cardFound) {
    }

    static Result normalize(BufferedImage source) {
        try {
            Result found = find(source);
            if (found != null) {
                return found;
            }
        } catch (RuntimeException | OutOfMemoryError e) {
            // Any surprise means: use the picture as it came.
        }
        return new Result(source, false);
    }

    // ====================== FINDING THE DOCUMENT ======================

    private static Result find(BufferedImage source) {
        BufferedImage rgb = source.getType() == BufferedImage.TYPE_INT_RGB ? source : ImageAnalysis.flatten(source);
        int w = rgb.getWidth();
        int h = rgb.getHeight();
        double scale = Math.min(1.0, (double) ANALYSIS_SIDE / Math.max(w, h));
        BufferedImage small = ImageAnalysis.grey(rgb, Math.max(1, (int) Math.round(w * scale)));
        int aw = small.getWidth();
        int ah = small.getHeight();
        if (aw < 40 || ah < 40) {
            return null;
        }
        byte[] grey = ((java.awt.image.DataBufferByte) small.getRaster().getDataBuffer()).getData();

        boolean[] mask = shapeMask(grey, aw, ah);
        int k = Math.max(3, (int) Math.round(Math.max(aw, ah) * 0.03)) | 1;
        int ko = Math.max(3, (int) Math.round(Math.max(aw, ah) * 0.012)) | 1;
        // Close small gaps (print and the photo on the card are darker than the card), then drop thin strands and specks.
        mask = erode(dilate(mask, aw, ah, k), aw, ah, k);
        mask = dilate(erode(mask, aw, ah, ko), aw, ah, ko);

        Component c = largest(mask, aw, ah);
        if (c == null) {
            return null;
        }
        double share = (double) c.size / ((double) aw * ah);
        if (share < MIN_AREA || share > MAX_AREA) {
            return null;
        }

        List<double[]> hull = hull(c.edge);
        if (hull.size() < 4) {
            return null;
        }
        Rect rect = minRect(hull);
        double rectArea = rect.width() * rect.height();
        if (rectArea <= 0) {
            return null;
        }
        double[][] corners = rect.corners();
        double[][] quad = cornerPoints(hull, rect);
        // A photo taken at an angle makes a trapezoid, so the real corners are used when they form a sane convex shape
        // that the document fills; otherwise the straight rectangle around it.
        boolean skewed = convex(quad) && Math.abs(area(quad)) >= 0.6 * rectArea && c.size / Math.abs(area(quad)) >= MIN_FILL_QUAD;
        if (!skewed) {
            if (c.size / rectArea < MIN_FILL_RECT) {
                return null;
            }
            quad = corners;
        }
        if (area(quad) < 0) {
            quad = new double[][] {quad[0], quad[3], quad[2], quad[1]};
        }
        double top = dist(quad[0], quad[1]);
        double bottom = dist(quad[3], quad[2]);
        double left = dist(quad[0], quad[3]);
        double right = dist(quad[1], quad[2]);
        if ((top + bottom) / 2 < (left + right) / 2) {
            // The long edge goes on top, so the card ends up landscape.
            quad = new double[][] {quad[1], quad[2], quad[3], quad[0]};
            double t = top;
            top = right;
            right = bottom;
            bottom = left;
            left = t;
        }
        double outW = (top + bottom) / 2 / scale;
        double outH = (left + right) / 2 / scale;
        double aspect = outW / outH;
        if (aspect < MIN_ASPECT || aspect > MAX_ASPECT || outH < 20) {
            return null;
        }
        double cap = Math.min(1.0, MAX_OUTPUT_LONG_SIDE / outW);
        int ow = Math.max(2, (int) Math.round(outW * cap));
        int oh = Math.max(2, (int) Math.round(outH * cap));

        // Back to the original pixels, a little wider than the found edge.
        double cx = 0;
        double cy = 0;
        for (double[] p : quad) {
            cx += p[0] / 4;
            cy += p[1] / 4;
        }
        double[][] src = new double[4][];
        for (int i = 0; i < 4; i++) {
            src[i] = new double[] {(cx + (quad[i][0] - cx) * MARGIN) / scale, (cy + (quad[i][1] - cy) * MARGIN) / scale};
        }
        BufferedImage out = warp(rgb, src, ow, oh);
        return out == null ? null : new Result(out, true);
    }

    /** Light shape against a dark surround, or the other way round: whichever side the border of the picture belongs to. */
    private static boolean[] shapeMask(byte[] g, int w, int h) {
        int[] hist = new int[256];
        for (byte b : g) {
            hist[b & 0xFF]++;
        }
        int threshold = otsu(hist, g.length);
        int ring = Math.max(2, Math.min(w, h) / 30);
        long sum = 0;
        long n = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x < ring || y < ring || x >= w - ring || y >= h - ring) {
                    sum += g[y * w + x] & 0xFF;
                    n++;
                }
            }
        }
        boolean surroundIsDark = n == 0 || (double) sum / n <= threshold;
        boolean[] mask = new boolean[g.length];
        for (int i = 0; i < g.length; i++) {
            int v = g[i] & 0xFF;
            mask[i] = surroundIsDark ? v > threshold : v <= threshold;
        }
        return mask;
    }

    private static int otsu(int[] hist, int total) {
        double sumAll = 0;
        for (int i = 0; i < 256; i++) {
            sumAll += (double) i * hist[i];
        }
        double sumB = 0;
        long wB = 0;
        double best = -1;
        int threshold = 127;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) {
                continue;
            }
            long wF = total - wB;
            if (wF == 0) {
                break;
            }
            sumB += (double) t * hist[t];
            double mB = sumB / wB;
            double mF = (sumAll - sumB) / wF;
            double between = (double) wB * wF * (mB - mF) * (mB - mF);
            if (between > best) {
                best = between;
                threshold = t;
            }
        }
        return threshold;
    }

    // ====================== SHAPE OPERATIONS ======================

    /** Grows the true area by k pixels in a square window (counted with a summed area table). */
    private static boolean[] dilate(boolean[] m, int w, int h, int k) {
        if (k <= 1) {
            return m;
        }
        int[] sat = summed(m, w, h);
        int r = k / 2;
        boolean[] out = new boolean[m.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out[y * w + x] = window(sat, w, x - r, y - r, x + r, y + r, h) > 0;
            }
        }
        return out;
    }

    /** Shrinks the true area; the outside of the picture counts as true, so a shape at the edge is not eaten there. */
    private static boolean[] erode(boolean[] m, int w, int h, int k) {
        if (k <= 1) {
            return m;
        }
        int[] sat = summed(m, w, h);
        int r = k / 2;
        boolean[] out = new boolean[m.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int x0 = Math.max(0, x - r);
                int y0 = Math.max(0, y - r);
                int x1 = Math.min(w - 1, x + r);
                int y1 = Math.min(h - 1, y + r);
                int area = (x1 - x0 + 1) * (y1 - y0 + 1);
                out[y * w + x] = window(sat, w, x0, y0, x1, y1, h) == area;
            }
        }
        return out;
    }

    private static int[] summed(boolean[] m, int w, int h) {
        int[] sat = new int[(w + 1) * (h + 1)];
        for (int y = 0; y < h; y++) {
            int rowSum = 0;
            for (int x = 0; x < w; x++) {
                rowSum += m[y * w + x] ? 1 : 0;
                sat[(y + 1) * (w + 1) + x + 1] = sat[y * (w + 1) + x + 1] + rowSum;
            }
        }
        return sat;
    }

    private static int window(int[] sat, int w, int x0, int y0, int x1, int y1, int h) {
        x0 = Math.max(0, x0);
        y0 = Math.max(0, y0);
        x1 = Math.min(w - 1, x1);
        y1 = Math.min(h - 1, y1);
        int s = w + 1;
        return sat[(y1 + 1) * s + x1 + 1] - sat[y0 * s + x1 + 1] - sat[(y1 + 1) * s + x0] + sat[y0 * s + x0];
    }

    /** The biggest connected area of true pixels, with the pixels on its edge. */
    private record Component(int size, List<double[]> edge) {
    }

    private static Component largest(boolean[] mask, int w, int h) {
        int[] label = new int[mask.length];
        int[] stack = new int[mask.length];
        int next = 0;
        int bestLabel = 0;
        int bestSize = 0;
        for (int start = 0; start < mask.length; start++) {
            if (!mask[start] || label[start] != 0) {
                continue;
            }
            next++;
            int size = 0;
            int sp = 0;
            stack[sp++] = start;
            label[start] = next;
            while (sp > 0) {
                int p = stack[--sp];
                size++;
                int x = p % w;
                int y = p / w;
                if (x > 0 && mask[p - 1] && label[p - 1] == 0) {
                    label[p - 1] = next;
                    stack[sp++] = p - 1;
                }
                if (x < w - 1 && mask[p + 1] && label[p + 1] == 0) {
                    label[p + 1] = next;
                    stack[sp++] = p + 1;
                }
                if (y > 0 && mask[p - w] && label[p - w] == 0) {
                    label[p - w] = next;
                    stack[sp++] = p - w;
                }
                if (y < h - 1 && mask[p + w] && label[p + w] == 0) {
                    label[p + w] = next;
                    stack[sp++] = p + w;
                }
            }
            if (size > bestSize) {
                bestSize = size;
                bestLabel = next;
            }
        }
        if (bestLabel == 0) {
            return null;
        }
        List<double[]> edge = new ArrayList<>();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = y * w + x;
                if (label[p] != bestLabel) {
                    continue;
                }
                boolean border = x == 0 || y == 0 || x == w - 1 || y == h - 1
                        || label[p - 1] != bestLabel || label[p + 1] != bestLabel || label[p - w] != bestLabel || label[p + w] != bestLabel;
                if (border) {
                    edge.add(new double[] {x, y});
                }
            }
        }
        return new Component(bestSize, edge);
    }

    // ====================== GEOMETRY ======================

    /** Convex hull by the monotone chain. */
    private static List<double[]> hull(List<double[]> points) {
        List<double[]> p = new ArrayList<>(points);
        p.sort(Comparator.<double[]>comparingDouble(a -> a[0]).thenComparingDouble(a -> a[1]));
        int n = p.size();
        if (n < 3) {
            return p;
        }
        double[][] h = new double[2 * n][];
        int k = 0;
        for (int i = 0; i < n; i++) {
            while (k >= 2 && cross(h[k - 2], h[k - 1], p.get(i)) <= 0) {
                k--;
            }
            h[k++] = p.get(i);
        }
        for (int i = n - 2, t = k + 1; i >= 0; i--) {
            while (k >= t && cross(h[k - 2], h[k - 1], p.get(i)) <= 0) {
                k--;
            }
            h[k++] = p.get(i);
        }
        return new ArrayList<>(Arrays.asList(h).subList(0, k - 1));
    }

    private static double cross(double[] o, double[] a, double[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    /** The smallest rectangle, at any angle, that holds the hull: one side lies along some hull edge. */
    private record Rect(double ux, double uy, double minU, double maxU, double minV, double maxV) {
        double width() {
            return maxU - minU;
        }

        double height() {
            return maxV - minV;
        }

        /** Corners in a fixed cyclic order. */
        double[][] corners() {
            double vx = -uy;
            double vy = ux;
            return new double[][] {
                    {minU * ux + minV * vx, minU * uy + minV * vy},
                    {maxU * ux + minV * vx, maxU * uy + minV * vy},
                    {maxU * ux + maxV * vx, maxU * uy + maxV * vy},
                    {minU * ux + maxV * vx, minU * uy + maxV * vy}};
        }
    }

    private static Rect minRect(List<double[]> hull) {
        Rect best = null;
        double bestArea = Double.MAX_VALUE;
        int n = hull.size();
        for (int i = 0; i < n; i++) {
            double[] a = hull.get(i);
            double[] b = hull.get((i + 1) % n);
            double dx = b[0] - a[0];
            double dy = b[1] - a[1];
            double len = Math.hypot(dx, dy);
            if (len == 0) {
                continue;
            }
            double ux = dx / len;
            double uy = dy / len;
            double vx = -uy;
            double vy = ux;
            double minU = Double.MAX_VALUE;
            double maxU = -Double.MAX_VALUE;
            double minV = Double.MAX_VALUE;
            double maxV = -Double.MAX_VALUE;
            for (double[] p : hull) {
                double pu = p[0] * ux + p[1] * uy;
                double pv = p[0] * vx + p[1] * vy;
                minU = Math.min(minU, pu);
                maxU = Math.max(maxU, pu);
                minV = Math.min(minV, pv);
                maxV = Math.max(maxV, pv);
            }
            double area = (maxU - minU) * (maxV - minV);
            if (area < bestArea) {
                bestArea = area;
                best = new Rect(ux, uy, minU, maxU, minV, maxV);
            }
        }
        return best == null ? new Rect(1, 0, 0, 1, 0, 1) : best;
    }

    /**
     * The four corners of the shape: in the rectangle's own directions, the hull point furthest toward each diagonal. Works
     * for a straight card and for a trapezoid from a photo taken at an angle. Same cyclic order as {@link Rect#corners()}.
     */
    private static double[][] cornerPoints(List<double[]> hull, Rect r) {
        double vx = -r.uy();
        double vy = r.ux();
        double[] c0 = null;
        double[] c1 = null;
        double[] c2 = null;
        double[] c3 = null;
        double m0 = Double.MAX_VALUE;
        double m1 = -Double.MAX_VALUE;
        double m2 = -Double.MAX_VALUE;
        double m3 = Double.MAX_VALUE;
        for (double[] p : hull) {
            double pu = p[0] * r.ux() + p[1] * r.uy();
            double pv = p[0] * vx + p[1] * vy;
            if (pu + pv < m0) {
                m0 = pu + pv;
                c0 = p;
            }
            if (pu - pv > m1) {
                m1 = pu - pv;
                c1 = p;
            }
            if (pu + pv > m2) {
                m2 = pu + pv;
                c2 = p;
            }
            if (pu - pv < m3) {
                m3 = pu - pv;
                c3 = p;
            }
        }
        return new double[][] {c0, c1, c2, c3};
    }

    private static double area(double[][] q) {
        double s = 0;
        for (int i = 0; i < 4; i++) {
            double[] a = q[i];
            double[] b = q[(i + 1) % 4];
            s += a[0] * b[1] - b[0] * a[1];
        }
        return s / 2;
    }

    private static boolean convex(double[][] q) {
        boolean pos = false;
        boolean neg = false;
        for (int i = 0; i < 4; i++) {
            double c = cross(q[i], q[(i + 1) % 4], q[(i + 2) % 4]);
            if (c > 0) {
                pos = true;
            } else if (c < 0) {
                neg = true;
            }
        }
        return pos != neg;
    }

    private static double dist(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    // ====================== STRAIGHTENING ======================

    /**
     * Stretches the four corners (top left, top right, bottom right, bottom left, in original pixels) onto a w by h
     * rectangle, sampling with bilinear smoothing. A perspective mapping, so a card seen from the side comes out square.
     */
    private static BufferedImage warp(BufferedImage rgb, double[][] q, int w, int h) {
        double[][] dst = {{0, 0}, {w - 1, 0}, {w - 1, h - 1}, {0, h - 1}};
        double[] m = homography(dst, q);
        if (m == null) {
            return null;
        }
        int sw = rgb.getWidth();
        int sh = rgb.getHeight();
        int[] src = ((DataBufferInt) rgb.getRaster().getDataBuffer()).getData();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] px = ((DataBufferInt) out.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double d = m[6] * x + m[7] * y + 1;
                double sx = (m[0] * x + m[1] * y + m[2]) / d;
                double sy = (m[3] * x + m[4] * y + m[5]) / d;
                px[y * w + x] = bilinear(src, sw, sh, sx, sy);
            }
        }
        return out;
    }

    private static int bilinear(int[] src, int w, int h, double x, double y) {
        x = Math.max(0, Math.min(w - 1.001, x));
        y = Math.max(0, Math.min(h - 1.001, y));
        int x0 = (int) x;
        int y0 = (int) y;
        double fx = x - x0;
        double fy = y - y0;
        int a = src[y0 * w + x0];
        int b = src[y0 * w + x0 + 1];
        int c = src[(y0 + 1) * w + x0];
        int d = src[(y0 + 1) * w + x0 + 1];
        int rgb = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            double top = ((a >> shift) & 0xFF) * (1 - fx) + ((b >> shift) & 0xFF) * fx;
            double bottom = ((c >> shift) & 0xFF) * (1 - fx) + ((d >> shift) & 0xFF) * fx;
            int v = (int) Math.round(top * (1 - fy) + bottom * fy);
            rgb |= Math.max(0, Math.min(255, v)) << shift;
        }
        return rgb;
    }

    /** The 3x3 mapping (last entry 1) that sends each dst point to the matching src point. Null when the corners are degenerate. */
    private static double[] homography(double[][] dst, double[][] src) {
        double[][] a = new double[8][9];
        for (int i = 0; i < 4; i++) {
            double x = dst[i][0];
            double y = dst[i][1];
            double u = src[i][0];
            double v = src[i][1];
            a[2 * i] = new double[] {x, y, 1, 0, 0, 0, -x * u, -y * u, u};
            a[2 * i + 1] = new double[] {0, 0, 0, x, y, 1, -x * v, -y * v, v};
        }
        for (int col = 0; col < 8; col++) {
            int pivot = col;
            for (int r = col + 1; r < 8; r++) {
                if (Math.abs(a[r][col]) > Math.abs(a[pivot][col])) {
                    pivot = r;
                }
            }
            if (Math.abs(a[pivot][col]) < 1e-9) {
                return null;
            }
            double[] t = a[col];
            a[col] = a[pivot];
            a[pivot] = t;
            for (int r = 0; r < 8; r++) {
                if (r == col) {
                    continue;
                }
                double f = a[r][col] / a[col][col];
                for (int c = col; c < 9; c++) {
                    a[r][c] -= f * a[col][c];
                }
            }
        }
        double[] m = new double[8];
        for (int i = 0; i < 8; i++) {
            m[i] = a[i][8] / a[i][i];
        }
        return m;
    }

    // ====================== FOR READING ======================

    /**
     * A copy that is easier for the text reader: brightness stretched to the full range, then a light sharpening so thin
     * print stands out. Only used for reading; the quality checks look at the picture as it came.
     */
    static BufferedImage enhance(BufferedImage image) {
        try {
            BufferedImage rgb = image.getType() == BufferedImage.TYPE_INT_RGB ? image : ImageAnalysis.flatten(image);
            int w = rgb.getWidth();
            int h = rgb.getHeight();
            int[] src = ((DataBufferInt) rgb.getRaster().getDataBuffer()).getData();
            int[] hist = new int[256];
            for (int p : src) {
                hist[(int) (0.299 * ((p >> 16) & 0xFF) + 0.587 * ((p >> 8) & 0xFF) + 0.114 * (p & 0xFF))]++;
            }
            int lo = percentile(hist, src.length, 0.01);
            int hi = percentile(hist, src.length, 0.99);
            double gain = hi - lo >= 30 ? 255.0 / (hi - lo) : 1.0;
            int[] stretched = new int[src.length];
            for (int i = 0; i < src.length; i++) {
                int p = src[i];
                int r = clamp((((p >> 16) & 0xFF) - (gain == 1.0 ? 0 : lo)) * gain);
                int g = clamp((((p >> 8) & 0xFF) - (gain == 1.0 ? 0 : lo)) * gain);
                int b = clamp(((p & 0xFF) - (gain == 1.0 ? 0 : lo)) * gain);
                stretched[i] = (r << 16) | (g << 8) | b;
            }
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            int[] px = ((DataBufferInt) out.getRaster().getDataBuffer()).getData();
            // Unsharp mask with a 3x3 blur: result = original + 0.6 * (original - blurred).
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int rgbOut = 0;
                    for (int shift = 16; shift >= 0; shift -= 8) {
                        double blur = 0;
                        int count = 0;
                        for (int dy = -1; dy <= 1; dy++) {
                            int yy = y + dy;
                            if (yy < 0 || yy >= h) {
                                continue;
                            }
                            for (int dx = -1; dx <= 1; dx++) {
                                int xx = x + dx;
                                if (xx < 0 || xx >= w) {
                                    continue;
                                }
                                blur += (stretched[yy * w + xx] >> shift) & 0xFF;
                                count++;
                            }
                        }
                        double v = (stretched[y * w + x] >> shift) & 0xFF;
                        rgbOut |= clamp(v + 0.6 * (v - blur / count)) << shift;
                    }
                    px[y * w + x] = rgbOut;
                }
            }
            return out;
        } catch (RuntimeException | OutOfMemoryError e) {
            return image;
        }
    }

    private static int percentile(int[] hist, int total, double p) {
        long target = (long) (total * p);
        long run = 0;
        for (int i = 0; i < hist.length; i++) {
            run += hist[i];
            if (run >= target) {
                return i;
            }
        }
        return 255;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
