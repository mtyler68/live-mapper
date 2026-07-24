package com.livemapper.transformer;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/** Detects media kind and builds {@code _transformed} output paths. */
public final class MediaFiles {

    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "m4v", "mov");

    private MediaFiles() {
    }

    public static boolean isVideo(Path path) {
        return VIDEO_EXTENSIONS.contains(extension(path));
    }

    public static Path outputPathFor(Path inputPath) {
        String fileName = inputPath.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        String extension = dot > 0 ? fileName.substring(dot) : "";
        return inputPath.resolveSibling(stem + "_transformed" + extension);
    }

    /**
     * Default output file for {@code inputPath}, placed in {@code outputDirectory} when non-null,
     * otherwise next to the input.
     */
    public static Path defaultOutputPath(Path inputPath, Path outputDirectory) {
        Path named = outputPathFor(inputPath);
        if (outputDirectory == null) {
            return named;
        }
        return outputDirectory.resolve(named.getFileName()).normalize();
    }

    public static String extension(Path path) {
        String fileName = path.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
