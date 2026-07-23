package com.livemapper.mask;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Collection of mask polygons plus image dimensions. Serialization is a simple
 * line-oriented text format so masks can be saved/loaded without extra libraries.
 *
 * <pre>
 * LIVE_MASK 1
 * WIDTH &lt;w&gt;
 * HEIGHT &lt;h&gt;
 * POLYGON KEEP_INSIDE|REMOVE_INSIDE
 * POINT &lt;x&gt; &lt;y&gt;
 * ...
 * END
 * </pre>
 */
public final class ImageMask {
    private int width;
    private int height;
    private final List<MaskPolygon> polygons = new ArrayList<>();

    public ImageMask() {
    }

    public ImageMask(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public void setSize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public List<MaskPolygon> getPolygons() {
        return polygons;
    }

    public MaskPolygon addPolygon() {
        MaskPolygon polygon = new MaskPolygon();
        polygons.add(polygon);
        return polygon;
    }

    public void removePolygon(MaskPolygon polygon) {
        polygons.remove(polygon);
    }

    public void clear() {
        polygons.clear();
    }

    /** Deep copy including open (in-progress) polygons. */
    public ImageMask copy() {
        ImageMask copy = new ImageMask(width, height);
        for (MaskPolygon polygon : polygons) {
            copy.polygons.add(polygon.copy());
        }
        return copy;
    }

    /** Scales all polygon vertices by {@code sx}/{@code sy} and updates mask dimensions. */
    public void scaleTo(int newWidth, int newHeight) {
        if (width <= 0 || height <= 0) {
            setSize(newWidth, newHeight);
            return;
        }
        double sx = (double) newWidth / width;
        double sy = (double) newHeight / height;
        for (MaskPolygon polygon : polygons) {
            for (int i = 0; i < polygon.size(); i++) {
                var p = polygon.get(i);
                polygon.set(i, p.x * sx, p.y * sy);
            }
        }
        setSize(newWidth, newHeight);
    }

    /**
     * Builds a grayscale mask: white (255) where pixels are kept, black (0) where removed.
     * <ol>
     *   <li>If any Keep Inside polygons exist, start empty and union their interiors;
     *       otherwise start with everything kept.</li>
     *   <li>Then apply Remove Inside polygons, clearing their interiors.</li>
     * </ol>
     */
    public BufferedImage toAlphaMask() {
        BufferedImage mask = new BufferedImage(Math.max(1, width), Math.max(1, height),
                BufferedImage.TYPE_BYTE_GRAY);
        byte[] data = ((java.awt.image.DataBufferByte) mask.getRaster().getDataBuffer()).getData();
        int w = mask.getWidth();
        int h = mask.getHeight();

        List<MaskPolygon> closed = polygons.stream()
                .filter(p -> p.isClosed() && p.size() >= 3)
                .toList();
        if (closed.isEmpty()) {
            java.util.Arrays.fill(data, (byte) 255);
            return mask;
        }

        List<MaskPolygon> keepInside = closed.stream()
                .filter(p -> p.getMode() == MaskPolygon.Mode.KEEP_INSIDE)
                .toList();
        List<MaskPolygon> removeInside = closed.stream()
                .filter(p -> p.getMode() == MaskPolygon.Mode.REMOVE_INSIDE)
                .toList();

        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                double px = x + 0.5;
                double py = y + 0.5;
                boolean keep;
                if (keepInside.isEmpty()) {
                    keep = true;
                } else {
                    keep = false;
                    for (MaskPolygon polygon : keepInside) {
                        if (polygon.contains(px, py)) {
                            keep = true;
                            break;
                        }
                    }
                }
                if (keep) {
                    for (MaskPolygon polygon : removeInside) {
                        if (polygon.contains(px, py)) {
                            keep = false;
                            break;
                        }
                    }
                }
                data[row + x] = keep ? (byte) 255 : 0;
            }
        }
        return mask;
    }

    /**
     * Creates a black-and-white mask image (same dimensions as this mask):
     * white = kept, black = removed.
     */
    public BufferedImage toMaskImage() {
        BufferedImage gray = toAlphaMask();
        int w = gray.getWidth();
        int h = gray.getHeight();
        BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        byte[] data = ((java.awt.image.DataBufferByte) gray.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xFF;
            int y = i / w;
            int x = i % w;
            rgb.setRGB(x, y, (v << 16) | (v << 8) | v);
        }
        return rgb;
    }

    /** Applies this mask to {@code source}, producing an ARGB image with transparent background. */
    public BufferedImage applyTo(BufferedImage source) {
        int w = Math.min(source.getWidth(), Math.max(1, width));
        int h = Math.min(source.getHeight(), Math.max(1, height));
        BufferedImage alphaMask = toAlphaMask();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        byte[] alpha = ((java.awt.image.DataBufferByte) alphaMask.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((alpha[y * alphaMask.getWidth() + x] & 0xFF) == 0) {
                    out.setRGB(x, y, 0);
                } else {
                    int rgb = source.getRGB(x, y);
                    out.setRGB(x, y, 0xFF000000 | (rgb & 0x00FFFFFF));
                }
            }
        }
        return out;
    }

    public void save(Path path) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("LIVE_MASK 1\n");
        sb.append("WIDTH ").append(width).append('\n');
        sb.append("HEIGHT ").append(height).append('\n');
        for (MaskPolygon polygon : polygons) {
            if (!polygon.isClosed() || polygon.size() < 3) {
                continue;
            }
            sb.append("POLYGON ").append(polygon.getMode().name()).append('\n');
            for (var p : polygon.getPoints()) {
                sb.append(String.format(Locale.US, "POINT %.6f %.6f%n", p.x, p.y));
            }
            sb.append("END\n");
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    public static ImageMask load(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        ImageMask mask = new ImageMask();
        MaskPolygon current = null;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            String key = parts[0].toUpperCase(Locale.ROOT);
            switch (key) {
                case "LIVE_MASK" -> {
                    // version marker
                }
                case "WIDTH" -> mask.width = Integer.parseInt(parts[1]);
                case "HEIGHT" -> mask.height = Integer.parseInt(parts[1]);
                case "POLYGON" -> {
                    current = mask.addPolygon();
                    current.setMode(parseMode(parts[1]));
                    current.setClosed(true);
                }
                case "POINT" -> {
                    if (current == null) {
                        throw new IOException("POINT without POLYGON in " + path);
                    }
                    current.add(Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
                }
                case "END" -> current = null;
                default -> throw new IOException("Unknown mask token: " + key);
            }
        }
        return mask;
    }

    private static MaskPolygon.Mode parseMode(String raw) {
        String value = raw.toUpperCase(Locale.ROOT);
        return switch (value) {
            case "KEEP_INSIDE", "INSIDE" -> MaskPolygon.Mode.KEEP_INSIDE;
            case "REMOVE_INSIDE", "OUTSIDE" -> MaskPolygon.Mode.REMOVE_INSIDE;
            default -> throw new IllegalArgumentException("Unknown polygon mode: " + raw);
        };
    }
}
