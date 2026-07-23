package com.livemapper.transformer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Collectors;

/** Parses row-major perspective (9) or affine (6) matrix CSV, matching image-transformer CLI. */
public final class MatrixCsv {
    private MatrixCsv() {
    }

    public static double[] readFile(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        if (!Files.isRegularFile(absolute)) {
            throw new IOException("Matrix file not found: " + absolute);
        }
        String content = Files.readString(absolute, StandardCharsets.UTF_8);
        String normalized = Arrays.stream(content.split("[,\\s]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.joining(","));
        if (normalized.isEmpty()) {
            throw new IOException("Matrix file is empty: " + absolute);
        }
        return parse(normalized);
    }

    public static double[] parse(String value) {
        String[] parts = Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        if (parts.length != 9 && parts.length != 6) {
            throw new IllegalArgumentException(
                    "Matrix requires 9 perspective values "
                            + "(m00,m01,m02,m10,m11,m12,m20,m21,m22) or 6 affine values, got "
                            + parts.length);
        }
        double[] matrix = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                matrix[i] = Double.parseDouble(parts[i]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid matrix value at position " + (i + 1) + ": '" + parts[i] + "'", e);
            }
        }
        return matrix;
    }
}
