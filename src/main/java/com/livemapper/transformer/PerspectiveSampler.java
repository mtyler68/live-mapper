package com.livemapper.transformer;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.geom.Point2D;

/**
 * Inverse-maps destination pixels through a {@link PerspectiveTransform} and
 * samples the source with bilinear interpolation.
 */
final class PerspectiveSampler {

    private PerspectiveSampler() {
    }

    static void warp(
            BufferedImage source,
            BufferedImage destination,
            PerspectiveTransform inverse,
            int destX,
            int destY,
            int width,
            int height) {
        int srcW = source.getWidth();
        int srcH = source.getHeight();
        int srcType = source.getType();
        int dstType = destination.getType();

        if (srcType == BufferedImage.TYPE_INT_RGB || srcType == BufferedImage.TYPE_INT_ARGB) {
            if (dstType == srcType) {
                warpInt(source, destination, inverse, destX, destY, width, height, srcW, srcH);
                return;
            }
        }
        if (srcType == BufferedImage.TYPE_3BYTE_BGR && dstType == BufferedImage.TYPE_3BYTE_BGR) {
            warpBgr(source, destination, inverse, destX, destY, width, height, srcW, srcH);
            return;
        }
        warpGeneral(source, destination, inverse, destX, destY, width, height, srcW, srcH);
    }

    private static void warpInt(
            BufferedImage source,
            BufferedImage destination,
            PerspectiveTransform inverse,
            int destX,
            int destY,
            int width,
            int height,
            int srcW,
            int srcH) {
        int[] src = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
        int[] dst = ((DataBufferInt) destination.getRaster().getDataBuffer()).getData();
        int srcScan = source.getRaster().getWidth();
        int dstScan = destination.getRaster().getWidth();
        boolean hasAlpha = source.getColorModel().hasAlpha();
        Point2D.Double srcPt = new Point2D.Double();

        for (int y = 0; y < height; y++) {
            int dy = destY + y;
            int dstRow = dy * dstScan + destX;
            for (int x = 0; x < width; x++) {
                if (!inverse.inverseMap(destX + x + 0.5, dy + 0.5, srcPt)) {
                    continue;
                }
                dst[dstRow + x] = sampleInt(src, srcScan, srcW, srcH, srcPt.x, srcPt.y, hasAlpha);
            }
        }
    }

    private static void warpBgr(
            BufferedImage source,
            BufferedImage destination,
            PerspectiveTransform inverse,
            int destX,
            int destY,
            int width,
            int height,
            int srcW,
            int srcH) {
        byte[] src = ((DataBufferByte) source.getRaster().getDataBuffer()).getData();
        byte[] dst = ((DataBufferByte) destination.getRaster().getDataBuffer()).getData();
        int srcScan = source.getRaster().getWidth() * 3;
        int dstScan = destination.getRaster().getWidth() * 3;
        Point2D.Double srcPt = new Point2D.Double();

        for (int y = 0; y < height; y++) {
            int dy = destY + y;
            int dstRow = dy * dstScan + destX * 3;
            for (int x = 0; x < width; x++) {
                if (!inverse.inverseMap(destX + x + 0.5, dy + 0.5, srcPt)) {
                    continue;
                }
                int sample = sampleBgr(src, srcScan, srcW, srcH, srcPt.x, srcPt.y);
                if (sample >= 0) {
                    int i = dstRow + x * 3;
                    dst[i] = (byte) (sample & 0xFF);
                    dst[i + 1] = (byte) ((sample >> 8) & 0xFF);
                    dst[i + 2] = (byte) ((sample >> 16) & 0xFF);
                }
            }
        }
    }

    private static void warpGeneral(
            BufferedImage source,
            BufferedImage destination,
            PerspectiveTransform inverse,
            int destX,
            int destY,
            int width,
            int height,
            int srcW,
            int srcH) {
        Point2D.Double srcPt = new Point2D.Double();
        for (int y = 0; y < height; y++) {
            int dy = destY + y;
            for (int x = 0; x < width; x++) {
                if (!inverse.inverseMap(destX + x + 0.5, dy + 0.5, srcPt)) {
                    continue;
                }
                destination.setRGB(destX + x, dy, sampleRgb(source, srcW, srcH, srcPt.x, srcPt.y));
            }
        }
    }

    private static int sampleInt(
            int[] data, int scan, int width, int height, double x, double y, boolean hasAlpha) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int x1 = x0 + 1;
        int y1 = y0 + 1;
        if (x1 < 0 || y1 < 0 || x0 >= width || y0 >= height) {
            return 0;
        }

        double dx = x - x0;
        double dy = y - y0;
        int c00 = peekInt(data, scan, width, height, x0, y0);
        int c10 = peekInt(data, scan, width, height, x1, y0);
        int c01 = peekInt(data, scan, width, height, x0, y1);
        int c11 = peekInt(data, scan, width, height, x1, y1);

        if (!hasAlpha) {
            return lerpRgb(c00, c10, c01, c11, dx, dy) | 0xFF000000;
        }
        return lerpArgb(c00, c10, c01, c11, dx, dy);
    }

    private static int sampleBgr(byte[] data, int scan, int width, int height, double x, double y) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int x1 = x0 + 1;
        int y1 = y0 + 1;
        if (x1 < 0 || y1 < 0 || x0 >= width || y0 >= height) {
            return -1;
        }

        double dx = x - x0;
        double dy = y - y0;
        int c00 = peekBgr(data, scan, width, height, x0, y0);
        int c10 = peekBgr(data, scan, width, height, x1, y0);
        int c01 = peekBgr(data, scan, width, height, x0, y1);
        int c11 = peekBgr(data, scan, width, height, x1, y1);
        if (c00 < 0 && c10 < 0 && c01 < 0 && c11 < 0) {
            return -1;
        }
        return lerpRgb(Math.max(c00, 0), Math.max(c10, 0), Math.max(c01, 0), Math.max(c11, 0), dx, dy);
    }

    private static int sampleRgb(BufferedImage source, int width, int height, double x, double y) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        int x1 = x0 + 1;
        int y1 = y0 + 1;
        if (x1 < 0 || y1 < 0 || x0 >= width || y0 >= height) {
            return 0;
        }
        double dx = x - x0;
        double dy = y - y0;
        int c00 = peekRgb(source, width, height, x0, y0);
        int c10 = peekRgb(source, width, height, x1, y0);
        int c01 = peekRgb(source, width, height, x0, y1);
        int c11 = peekRgb(source, width, height, x1, y1);
        if (source.getColorModel().hasAlpha()) {
            return lerpArgb(c00, c10, c01, c11, dx, dy);
        }
        return lerpRgb(c00, c10, c01, c11, dx, dy) | 0xFF000000;
    }

    private static int peekInt(int[] data, int scan, int width, int height, int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            return 0;
        }
        return data[y * scan + x];
    }

    private static int peekBgr(byte[] data, int scan, int width, int height, int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            return -1;
        }
        int i = y * scan + x * 3;
        return (data[i] & 0xFF) | ((data[i + 1] & 0xFF) << 8) | ((data[i + 2] & 0xFF) << 16);
    }

    private static int peekRgb(BufferedImage source, int width, int height, int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            return 0;
        }
        return source.getRGB(x, y);
    }

    private static int lerpRgb(int c00, int c10, int c01, int c11, double dx, double dy) {
        double w00 = (1 - dx) * (1 - dy);
        double w10 = dx * (1 - dy);
        double w01 = (1 - dx) * dy;
        double w11 = dx * dy;
        int r = clamp((int) Math.round(
                w00 * ((c00 >> 16) & 0xFF)
                        + w10 * ((c10 >> 16) & 0xFF)
                        + w01 * ((c01 >> 16) & 0xFF)
                        + w11 * ((c11 >> 16) & 0xFF)));
        int g = clamp((int) Math.round(
                w00 * ((c00 >> 8) & 0xFF)
                        + w10 * ((c10 >> 8) & 0xFF)
                        + w01 * ((c01 >> 8) & 0xFF)
                        + w11 * ((c11 >> 8) & 0xFF)));
        int b = clamp((int) Math.round(
                w00 * (c00 & 0xFF)
                        + w10 * (c10 & 0xFF)
                        + w01 * (c01 & 0xFF)
                        + w11 * (c11 & 0xFF)));
        return (r << 16) | (g << 8) | b;
    }

    private static int lerpArgb(int c00, int c10, int c01, int c11, double dx, double dy) {
        double w00 = (1 - dx) * (1 - dy);
        double w10 = dx * (1 - dy);
        double w01 = (1 - dx) * dy;
        double w11 = dx * dy;
        int a = clamp((int) Math.round(
                w00 * ((c00 >>> 24) & 0xFF)
                        + w10 * ((c10 >>> 24) & 0xFF)
                        + w01 * ((c01 >>> 24) & 0xFF)
                        + w11 * ((c11 >>> 24) & 0xFF)));
        return (a << 24) | lerpRgb(c00, c10, c01, c11, dx, dy);
    }

    private static int clamp(int value) {
        if (value < 0) {
            return 0;
        }
        if (value > 255) {
            return 255;
        }
        return value;
    }
}
