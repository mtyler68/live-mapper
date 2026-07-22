package com.livemapper;

/**
 * 3×3 perspective (homography) matrix.
 * Stored in column-major order: M00, M10, M20, M01, M11, M21, M02, M12, M22.
 */
public final class HomographyMatrix {
    private final double[] m; // length 9, column-major

    public HomographyMatrix(double[] columnMajor) {
        if (columnMajor == null || columnMajor.length != 9) {
            throw new IllegalArgumentException("Matrix must have 9 elements");
        }
        this.m = columnMajor.clone();
    }

    public static HomographyMatrix identity() {
        return new HomographyMatrix(new double[]{
                1, 0, 0,
                0, 1, 0,
                0, 0, 1
        });
    }

    public double get(int row, int col) {
        return m[col * 3 + row];
    }

    public double[] columnMajor() {
        return m.clone();
    }

    /** CSV in row-major order: M00, M01, M02, M10, M11, M12, M20, M21, M22. */
    public String toCsv() {
        StringBuilder sb = new StringBuilder();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                if (row > 0 || col > 0) {
                    sb.append(',');
                }
                sb.append(format(get(row, col)));
            }
        }
        return sb.toString();
    }

    /**
     * Parses a row-major CSV string: M00, M01, M02, M10, M11, M12, M20, M21, M22.
     * Extra whitespace and blank lines are ignored.
     */
    public static HomographyMatrix fromCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            throw new IllegalArgumentException("Matrix CSV is empty");
        }
        String[] parts = csv.trim().split("[,\\s]+");
        if (parts.length != 9) {
            throw new IllegalArgumentException(
                    "Expected 9 comma-separated values (row-major), found " + parts.length);
        }
        double[] rowMajor = new double[9];
        for (int i = 0; i < 9; i++) {
            try {
                rowMajor[i] = Double.parseDouble(parts[i]);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid number at index " + i + ": " + parts[i], ex);
            }
        }
        // Convert row-major to column-major storage
        return new HomographyMatrix(new double[]{
                rowMajor[0], rowMajor[3], rowMajor[6],
                rowMajor[1], rowMajor[4], rowMajor[7],
                rowMajor[2], rowMajor[5], rowMajor[8]
        });
    }

    public HomographyMatrix inverse() {
        double a00 = get(0, 0), a01 = get(0, 1), a02 = get(0, 2);
        double a10 = get(1, 0), a11 = get(1, 1), a12 = get(1, 2);
        double a20 = get(2, 0), a21 = get(2, 1), a22 = get(2, 2);

        double c00 = a11 * a22 - a12 * a21;
        double c01 = a02 * a21 - a01 * a22;
        double c02 = a01 * a12 - a02 * a11;
        double c10 = a12 * a20 - a10 * a22;
        double c11 = a00 * a22 - a02 * a20;
        double c12 = a02 * a10 - a00 * a12;
        double c20 = a10 * a21 - a11 * a20;
        double c21 = a01 * a20 - a00 * a21;
        double c22 = a00 * a11 - a01 * a10;

        double det = a00 * c00 + a01 * c10 + a02 * c20;
        if (Math.abs(det) < 1e-12) {
            throw new IllegalStateException("Homography is not invertible");
        }
        double invDet = 1.0 / det;

        return new HomographyMatrix(new double[]{
                c00 * invDet, c10 * invDet, c20 * invDet,
                c01 * invDet, c11 * invDet, c21 * invDet,
                c02 * invDet, c12 * invDet, c22 * invDet
        });
    }

    /** Maps source point (x, y) to destination; writes into out[0], out[1]. */
    public void transform(double x, double y, double[] out) {
        double X = get(0, 0) * x + get(0, 1) * y + get(0, 2);
        double Y = get(1, 0) * x + get(1, 1) * y + get(1, 2);
        double W = get(2, 0) * x + get(2, 1) * y + get(2, 2);
        if (Math.abs(W) < 1e-12) {
            out[0] = Double.NaN;
            out[1] = Double.NaN;
            return;
        }
        out[0] = X / W;
        out[1] = Y / W;
    }

    /**
     * Computes the homography mapping src corners to dst corners.
     * Each array is length 4: TL, TR, BR, BL.
     */
    public static HomographyMatrix fromCorrespondences(Point2D[] src, Point2D[] dst) {
        if (src.length != 4 || dst.length != 4) {
            throw new IllegalArgumentException("Need exactly 4 correspondences");
        }

        // Solve Ah = b for h = [h00,h01,h02,h10,h11,h12,h20,h21]^T with h22 = 1
        // Using Direct Linear Transform (DLT) with normalization h22 = 1
        double[][] a = new double[8][8];
        double[] b = new double[8];

        for (int i = 0; i < 4; i++) {
            double x = src[i].x();
            double y = src[i].y();
            double u = dst[i].x();
            double v = dst[i].y();

            int r0 = i * 2;
            int r1 = i * 2 + 1;

            a[r0][0] = x;
            a[r0][1] = y;
            a[r0][2] = 1;
            a[r0][3] = 0;
            a[r0][4] = 0;
            a[r0][5] = 0;
            a[r0][6] = -x * u;
            a[r0][7] = -y * u;
            b[r0] = u;

            a[r1][0] = 0;
            a[r1][1] = 0;
            a[r1][2] = 0;
            a[r1][3] = x;
            a[r1][4] = y;
            a[r1][5] = 1;
            a[r1][6] = -x * v;
            a[r1][7] = -y * v;
            b[r1] = v;
        }

        double[] h = solveLinearSystem(a, b);

        // Column-major: M00, M10, M20, M01, M11, M21, M02, M12, M22
        // Row layout of H:
        // h00 h01 h02
        // h10 h11 h12
        // h20 h21 1
        return new HomographyMatrix(new double[]{
                h[0], h[3], h[6],  // col 0: M00, M10, M20
                h[1], h[4], h[7],  // col 1: M01, M11, M21
                h[2], h[5], 1.0    // col 2: M02, M12, M22
        });
    }

    /** Gaussian elimination with partial pivoting for an 8×8 system. */
    private static double[] solveLinearSystem(double[][] a, double[] b) {
        int n = 8;
        double[][] m = new double[n][n + 1];
        for (int i = 0; i < n; i++) {
            System.arraycopy(a[i], 0, m[i], 0, n);
            m[i][n] = b[i];
        }

        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(m[row][col]) > Math.abs(m[pivot][col])) {
                    pivot = row;
                }
            }
            double[] tmp = m[col];
            m[col] = m[pivot];
            m[pivot] = tmp;

            if (Math.abs(m[col][col]) < 1e-12) {
                throw new IllegalStateException("Singular correspondence set");
            }

            double div = m[col][col];
            for (int j = col; j <= n; j++) {
                m[col][j] /= div;
            }

            for (int row = 0; row < n; row++) {
                if (row == col) {
                    continue;
                }
                double factor = m[row][col];
                for (int j = col; j <= n; j++) {
                    m[row][j] -= factor * m[col][j];
                }
            }
        }

        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = m[i][n];
        }
        return x;
    }

    private static String format(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return String.valueOf(v);
        }
        // Trim trailing zeros for readability while keeping precision
        String s = String.format(java.util.Locale.US, "%.10f", v);
        if (s.indexOf('.') >= 0) {
            s = s.replaceAll("0+$", "").replaceAll("\\.$", ".0");
        }
        return s;
    }

    public record Point2D(double x, double y) {
    }
}
