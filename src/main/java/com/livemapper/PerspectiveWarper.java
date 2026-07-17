package com.livemapper;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Warps a source image through a perspective homography using inverse mapping
 * and bilinear sampling.
 */
public final class PerspectiveWarper {
    private PerspectiveWarper() {
    }

    /**
     * Warps {@code source} so that its four corners map according to {@code matrix}
     * (source → destination). The output image size matches {@code outWidth} × {@code outHeight}.
     * Pixels outside the mapped region remain transparent (alpha 0).
     */
    public static BufferedImage warp(BufferedImage source, HomographyMatrix matrix,
                                     int outWidth, int outHeight) {
        if (source == null || outWidth <= 0 || outHeight <= 0) {
            throw new IllegalArgumentException("Invalid warp arguments");
        }

        HomographyMatrix inverse = matrix.inverse();
        BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);

        int srcW = source.getWidth();
        int srcH = source.getHeight();
        double[] sample = new double[2];

        for (int y = 0; y < outHeight; y++) {
            for (int x = 0; x < outWidth; x++) {
                inverse.transform(x + 0.5, y + 0.5, sample);
                double sx = sample[0] - 0.5;
                double sy = sample[1] - 0.5;

                if (Double.isNaN(sx) || Double.isNaN(sy)) {
                    continue;
                }
                if (sx < -0.5 || sy < -0.5 || sx >= srcW - 0.5 || sy >= srcH - 0.5) {
                    continue;
                }

                int argb = sampleBilinear(source, sx, sy, srcW, srcH);
                if ((argb >>> 24) != 0) {
                    out.setRGB(x, y, argb);
                }
            }
        }
        return out;
    }

    /**
     * Warps the source into a destination that tightly bounds the transformed corner quad,
     * returning both the image and the top-left offset of that bounding box in destination space.
     */
    public static WarpResult warpToBounds(BufferedImage source, HomographyMatrix matrix) {
        int w = source.getWidth();
        int h = source.getHeight();
        HomographyMatrix.Point2D[] corners = {
                new HomographyMatrix.Point2D(0, 0),
                new HomographyMatrix.Point2D(w, 0),
                new HomographyMatrix.Point2D(w, h),
                new HomographyMatrix.Point2D(0, h)
        };

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double[] p = new double[2];
        for (HomographyMatrix.Point2D c : corners) {
            matrix.transform(c.x(), c.y(), p);
            minX = Math.min(minX, p[0]);
            minY = Math.min(minY, p[1]);
            maxX = Math.max(maxX, p[0]);
            maxY = Math.max(maxY, p[1]);
        }

        int outW = Math.max(1, (int) Math.ceil(maxX - minX));
        int outH = Math.max(1, (int) Math.ceil(maxY - minY));

        // Translate so the bounding box starts at (0,0)
        HomographyMatrix translated = composeTranslation(-minX, -minY, matrix);
        BufferedImage warped = warp(source, translated, outW, outH);
        return new WarpResult(warped, minX, minY);
    }

    /** Builds an image fitted into {@code targetW}×{@code targetH} with black letterboxing. */
    public static BufferedImage fitOnBlack(BufferedImage warped, int targetW, int targetH) {
        BufferedImage canvas = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setColor(java.awt.Color.BLACK);
            g.fillRect(0, 0, targetW, targetH);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY);

            double scale = Math.min(
                    (double) targetW / warped.getWidth(),
                    (double) targetH / warped.getHeight());
            int dw = Math.max(1, (int) Math.round(warped.getWidth() * scale));
            int dh = Math.max(1, (int) Math.round(warped.getHeight() * scale));
            int dx = (targetW - dw) / 2;
            int dy = (targetH - dh) / 2;
            g.drawImage(warped, dx, dy, dw, dh, null);
        } finally {
            g.dispose();
        }
        return canvas;
    }

    private static HomographyMatrix composeTranslation(double tx, double ty, HomographyMatrix h) {
        // T * H
        double[] r = new double[9];
        // T = |1 0 tx|
        //     |0 1 ty|
        //     |0 0  1|
        for (int col = 0; col < 3; col++) {
            double h0 = h.get(0, col);
            double h1 = h.get(1, col);
            double h2 = h.get(2, col);
            r[col * 3] = h0 + tx * h2;       // row 0
            r[col * 3 + 1] = h1 + ty * h2;   // row 1
            r[col * 3 + 2] = h2;             // row 2
        }
        return new HomographyMatrix(r);
    }

    private static int sampleBilinear(BufferedImage src, double x, double y, int w, int h) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int x1 = x0 + 1;
        int y1 = y0 + 1;

        double fx = x - x0;
        double fy = y - y0;

        int c00 = getClamped(src, x0, y0, w, h);
        int c10 = getClamped(src, x1, y0, w, h);
        int c01 = getClamped(src, x0, y1, w, h);
        int c11 = getClamped(src, x1, y1, w, h);

        return lerpArgb(lerpArgb(c00, c10, fx), lerpArgb(c01, c11, fx), fy);
    }

    private static int getClamped(BufferedImage src, int x, int y, int w, int h) {
        if (x < 0 || y < 0 || x >= w || y >= h) {
            return 0;
        }
        return src.getRGB(x, y);
    }

    private static int lerpArgb(int c0, int c1, double t) {
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = (int) Math.round(a0 + (a1 - a0) * t);
        int r = (int) Math.round(r0 + (r1 - r0) * t);
        int g = (int) Math.round(g0 + (g1 - g0) * t);
        int b = (int) Math.round(b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public record WarpResult(BufferedImage image, double offsetX, double offsetY) {
    }
}
