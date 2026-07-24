package com.livemapper.transformer;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Applies a 3×3 perspective transformation matrix to an image and writes the result
 * next to the input with a {@code _transformed} suffix.
 *
 * <p>Large images are processed in parallel destination tiles so work stays
 * cache-friendly and peak temporary buffers stay bounded by tile size rather
 * than the full output area.
 */
public final class ImageTransformer {

    /** Default destination tile edge length in pixels. */
    public static final int DEFAULT_TILE_SIZE = 1024;

    /** Soft upper bound to catch runaway transforms before OOM. */
    public static final long DEFAULT_MAX_OUTPUT_PIXELS = 200_000_000L;

    private static final int INTERPOLATION_PAD = 2;

    private ImageTransformer() {
    }

    public static Path transform(Path inputPath, double[] matrix) throws IOException {
        return transform(inputPath, matrix, DEFAULT_TILE_SIZE, DEFAULT_MAX_OUTPUT_PIXELS, null);
    }

    public static Path transform(Path inputPath, double[] matrix, Path outputPath) throws IOException {
        return transform(inputPath, matrix, DEFAULT_TILE_SIZE, DEFAULT_MAX_OUTPUT_PIXELS, outputPath);
    }

    /**
     * Transforms {@code inputPath} with the given matrix using
     * {@link #DEFAULT_TILE_SIZE} tiles.
     */
    public static Path transform(
            Path inputPath, double[] matrix, int tileSize, long maxOutputPixels) throws IOException {
        return transform(inputPath, matrix, tileSize, maxOutputPixels, null);
    }

    /**
     * Transforms {@code inputPath} with the given matrix and writes the result
     * to a sibling file named {@code <stem>_transformed.<ext>}, unless {@code outputPath} is set.
     *
     * @param inputPath       path to the source image
     * @param matrix          9 row-major perspective coefficients, or 6 affine values
     * @param tileSize        destination tile edge length (pixels); clamped to {@code >= 64}
     * @param maxOutputPixels refuse to allocate an output larger than this many pixels
     * @param outputPath      destination file, or {@code null} for {@code <stem>_transformed.<ext>} next to input
     * @return path of the written transformed image
     */
    public static Path transform(
            Path inputPath,
            double[] matrix,
            int tileSize,
            long maxOutputPixels,
            Path outputPath) throws IOException {
        PerspectiveTransform transform = PerspectiveTransform.fromMatrix(matrix);
        if (maxOutputPixels < 1) {
            throw new IllegalArgumentException("maxOutputPixels must be >= 1");
        }

        long startedNanos = System.nanoTime();
        int effectiveTileSize = Math.max(64, tileSize);
        Path absoluteInput = inputPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(absoluteInput)) {
            throw new IOException("Input image not found: " + absoluteInput);
        }

        ConsoleLog.info("Reading image: %s", absoluteInput);
        BufferedImage source = readImage(absoluteInput);
        ConsoleLog.info(
                "Loaded %dx%d image (%s pixels)",
                source.getWidth(),
                source.getHeight(),
                formatCount((long) source.getWidth() * source.getHeight()));

        ConsoleLog.info("Applying perspective matrix [%s]", transform.formatCoefficients());

        BufferedImage result = apply(source, transform, effectiveTileSize, maxOutputPixels);
        source = null;

        Path resolvedOutput = outputPath != null
                ? outputPath.toAbsolutePath().normalize()
                : MediaFiles.outputPathFor(absoluteInput);
        String format = formatName(absoluteInput);
        ConsoleLog.info("Writing %s image: %s", format, resolvedOutput);
        writeImage(result, format, resolvedOutput);

        double seconds = (System.nanoTime() - startedNanos) / 1_000_000_000.0;
        ConsoleLog.info("Done in %.2fs -> %s", seconds, resolvedOutput);
        return resolvedOutput;
    }

    /** Width/height of the output raster — always matches the source. */
    public record OutputSize(int width, int height) {
    }

    public static OutputSize outputSize(
            int sourceWidth,
            int sourceHeight,
            PerspectiveTransform transform,
            long maxOutputPixels) {
        Objects.requireNonNull(transform, "transform");
        if (sourceWidth < 1 || sourceHeight < 1) {
            throw new IllegalArgumentException(
                    "Invalid source dimensions: " + sourceWidth + "x" + sourceHeight);
        }
        long outputPixels = (long) sourceWidth * (long) sourceHeight;
        if (outputPixels > maxOutputPixels) {
            throw new IllegalArgumentException(
                    "Output would be " + sourceWidth + "x" + sourceHeight + " (" + outputPixels
                            + " pixels), exceeding limit of " + maxOutputPixels);
        }
        return new OutputSize(sourceWidth, sourceHeight);
    }

    public static BufferedImage apply(BufferedImage source, PerspectiveTransform transform) {
        return apply(source, transform, DEFAULT_TILE_SIZE, DEFAULT_MAX_OUTPUT_PIXELS, true);
    }

    public static BufferedImage apply(
            BufferedImage source,
            PerspectiveTransform transform,
            int tileSize,
            long maxOutputPixels) {
        return apply(source, transform, tileSize, maxOutputPixels, true);
    }

    public static BufferedImage apply(
            BufferedImage source,
            PerspectiveTransform transform,
            int tileSize,
            long maxOutputPixels,
            boolean logDetails) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(transform, "transform");

        BufferedImage workingSource = ensureWorkingType(source);
        if (logDetails && workingSource != source) {
            ConsoleLog.info("Converted source raster to a draw-friendly pixel format");
        }

        OutputSize size = outputSize(
                workingSource.getWidth(), workingSource.getHeight(), transform, maxOutputPixels);
        int outWidth = size.width();
        int outHeight = size.height();
        long outputPixels = (long) outWidth * (long) outHeight;

        if (logDetails) {
            ConsoleLog.info(
                    "Output size %dx%d (%s pixels, same as input)",
                    outWidth, outHeight, formatCount(outputPixels));
        }

        int destType = destinationType(workingSource);
        BufferedImage destination = new BufferedImage(outWidth, outHeight, destType);

        PerspectiveTransform inverse;
        try {
            inverse = transform.createInverse();
        } catch (NoninvertibleTransformException e) {
            throw new IllegalArgumentException("Transformation matrix is not invertible", e);
        }

        boolean useTiles = logDetails && outputPixels >= 4_000_000L;
        if (useTiles) {
            renderTiled(workingSource, destination, inverse, tileSize, true);
        } else {
            PerspectiveSampler.warp(
                    workingSource, destination, inverse, 0, 0, outWidth, outHeight);
        }
        if (logDetails) {
            ConsoleLog.info("Transform complete");
        }
        return destination;
    }

    private static void renderTiled(
            BufferedImage source,
            BufferedImage destination,
            PerspectiveTransform inverse,
            int tileSize,
            boolean logDetails) {
        int outWidth = destination.getWidth();
        int outHeight = destination.getHeight();
        int tilesX = (outWidth + tileSize - 1) / tileSize;
        int tilesY = (outHeight + tileSize - 1) / tileSize;
        int tileCount = tilesX * tilesY;

        int threads = Math.min(tileCount, Runtime.getRuntime().availableProcessors());
        if (logDetails) {
            ConsoleLog.info(
                    "Rendering %d tile%s (%dx%d grid, tile size %d) on %d thread%s",
                    tileCount,
                    tileCount == 1 ? "" : "s",
                    tilesX,
                    tilesY,
                    tileSize,
                    threads,
                    threads == 1 ? "" : "s");
        }

        AtomicInteger completedTiles = new AtomicInteger();
        int progressStep = Math.max(1, tileCount / 10);

        ThreadFactory factory = new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger();

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "image-transform-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads), factory);
        try {
            Future<?>[] futures = IntStream.range(0, tileCount)
                    .mapToObj(tileIndex -> pool.submit(() -> {
                        int tileCol = tileIndex % tilesX;
                        int tileRow = tileIndex / tilesX;
                        int dx = tileCol * tileSize;
                        int dy = tileRow * tileSize;
                        int tw = Math.min(tileSize, outWidth - dx);
                        int th = Math.min(tileSize, outHeight - dy);
                        if (sourceIntersectsTile(
                                source.getWidth(), source.getHeight(), inverse, dx, dy, tw, th)) {
                            PerspectiveSampler.warp(source, destination, inverse, dx, dy, tw, th);
                        }
                        if (logDetails) {
                            int done = completedTiles.incrementAndGet();
                            if (done == tileCount || done % progressStep == 0) {
                                ConsoleLog.info(
                                        "Progress: %d/%d tiles (%d%%)",
                                        done, tileCount, done * 100 / tileCount);
                            }
                        }
                    }))
                    .toArray(Future[]::new);

            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while transforming image tile", e);
                } catch (Exception e) {
                    throw new IllegalStateException("Failed while transforming image tile", e);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static boolean sourceIntersectsTile(
            int sourceWidth,
            int sourceHeight,
            PerspectiveTransform inverse,
            int dx,
            int dy,
            int tw,
            int th) {
        Point2D.Double mapped = new Point2D.Double();
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double[] xs = {dx, dx + tw, dx, dx + tw};
        double[] ys = {dy, dy, dy + th, dy + th};
        for (int i = 0; i < 4; i++) {
            if (!inverse.inverseMap(xs[i], ys[i], mapped)) {
                return true;
            }
            minX = Math.min(minX, mapped.x);
            maxX = Math.max(maxX, mapped.x);
            minY = Math.min(minY, mapped.y);
            maxY = Math.max(maxY, mapped.y);
        }
        minX -= INTERPOLATION_PAD;
        maxX += INTERPOLATION_PAD;
        minY -= INTERPOLATION_PAD;
        maxY += INTERPOLATION_PAD;
        return maxX >= 0 && maxY >= 0 && minX < sourceWidth && minY < sourceHeight;
    }

    private static BufferedImage readImage(Path path) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null) {
                throw new IOException("Could not open image input stream: " + path);
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException("Unsupported or unreadable image format: " + path);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * (long) height > DEFAULT_MAX_OUTPUT_PIXELS * 2) {
                    throw new IOException(
                            "Input image is too large (" + width + "x" + height + ")");
                }
                BufferedImage image = reader.read(0, reader.getDefaultReadParam());
                if (image == null) {
                    throw new IOException("Failed to decode image: " + path);
                }
                return image;
            } finally {
                reader.dispose();
            }
        }
    }

    private static void writeImage(BufferedImage image, String format, Path outputPath)
            throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(format);
        if (!writers.hasNext()) {
            throw new IOException("No ImageIO writer for format '" + format + "'");
        }
        ImageWriter writer = writers.next();
        Path parent = outputPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (ImageOutputStream output = ImageIO.createImageOutputStream(outputPath.toFile())) {
            if (output == null) {
                throw new IOException("Could not open image output stream: " + outputPath);
            }
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed() && "jpeg".equalsIgnoreCase(format)) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.92f);
            }
            writer.write(null, new IIOImage(image, null, null), param);
            output.flush();
        } finally {
            writer.dispose();
        }
    }

    private static BufferedImage ensureWorkingType(BufferedImage source) {
        int type = source.getType();
        if (isWorkingType(type)) {
            return source;
        }
        int target = source.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_3BYTE_BGR;
        BufferedImage converted = new BufferedImage(source.getWidth(), source.getHeight(), target);
        Graphics2D g = converted.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return converted;
    }

    private static boolean isWorkingType(int type) {
        return type == BufferedImage.TYPE_INT_RGB
                || type == BufferedImage.TYPE_INT_ARGB
                || type == BufferedImage.TYPE_3BYTE_BGR
                || type == BufferedImage.TYPE_4BYTE_ABGR
                || type == BufferedImage.TYPE_BYTE_GRAY
                || type == BufferedImage.TYPE_USHORT_GRAY;
    }

    private static int destinationType(BufferedImage source) {
        ColorModel colorModel = source.getColorModel();
        if (!colorModel.hasAlpha()) {
            return source.getType() == BufferedImage.TYPE_BYTE_GRAY
                    || source.getType() == BufferedImage.TYPE_USHORT_GRAY
                    ? source.getType()
                    : BufferedImage.TYPE_3BYTE_BGR;
        }
        return BufferedImage.TYPE_INT_ARGB;
    }

    static Path outputPathFor(Path inputPath) {
        return MediaFiles.outputPathFor(inputPath);
    }

    private static String formatName(Path inputPath) {
        String fileName = inputPath.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "png";
        }
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (ext) {
            case "jpg" -> "jpeg";
            case "tif" -> "tiff";
            default -> ext;
        };
    }

    private static String formatCount(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
