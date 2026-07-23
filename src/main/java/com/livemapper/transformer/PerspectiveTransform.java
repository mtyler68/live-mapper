package com.livemapper.transformer;

import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * A 3×3 perspective (projective) transform in the style of {@code java.awt.geom}.
 *
 * <pre>
 *   [ x' ]   [ m00  m01  m02 ] [ x ]
 *   [ y' ] = [ m10  m11  m12 ] [ y ]
 *   [ w' ]   [ m20  m21  m22 ] [ 1 ]
 *
 *   X = x' / w' ,  Y = y' / w'
 * </pre>
 *
 * <p>Coefficients are stored in row-major order:
 * {@code m00,m01,m02, m10,m11,m12, m20,m21,m22}.
 */
public final class PerspectiveTransform {

    private static final double W_EPSILON = 1e-12;

    private final double m00;
    private final double m01;
    private final double m02;
    private final double m10;
    private final double m11;
    private final double m12;
    private final double m20;
    private final double m21;
    private final double m22;

    private PerspectiveTransform(
            double m00, double m01, double m02,
            double m10, double m11, double m12,
            double m20, double m21, double m22) {
        this.m00 = m00;
        this.m01 = m01;
        this.m02 = m02;
        this.m10 = m10;
        this.m11 = m11;
        this.m12 = m12;
        this.m20 = m20;
        this.m21 = m21;
        this.m22 = m22;
    }

    /**
     * Creates a transform from a flat matrix.
     *
     * <ul>
     *   <li>9 values — row-major perspective coefficients</li>
     *   <li>6 values — {@link java.awt.geom.AffineTransform} order
     *       {@code m00,m10,m01,m11,m02,m12}, embedded as a perspective matrix</li>
     * </ul>
     */
    public static PerspectiveTransform fromMatrix(double[] matrix) {
        Objects.requireNonNull(matrix, "matrix");
        if (matrix.length == 9) {
            return new PerspectiveTransform(
                    matrix[0], matrix[1], matrix[2],
                    matrix[3], matrix[4], matrix[5],
                    matrix[6], matrix[7], matrix[8]);
        }
        if (matrix.length == 6) {
            // AffineTransform flat order: m00 m10 m01 m11 m02 m12
            return new PerspectiveTransform(
                    matrix[0], matrix[2], matrix[4],
                    matrix[1], matrix[3], matrix[5],
                    0.0, 0.0, 1.0);
        }
        throw new IllegalArgumentException(
                "Expected 9 perspective values (row-major) or 6 affine values, got " + matrix.length);
    }

    public static PerspectiveTransform getTranslateInstance(double tx, double ty) {
        return new PerspectiveTransform(1, 0, tx, 0, 1, ty, 0, 0, 1);
    }

    /** Returns {@code this × other} (apply {@code other} first, then {@code this}). */
    public PerspectiveTransform concatenate(PerspectiveTransform other) {
        return multiply(this, other);
    }

    public PerspectiveTransform createInverse() throws NoninvertibleTransformException {
        double det =
                m00 * (m11 * m22 - m12 * m21)
                        - m01 * (m10 * m22 - m12 * m20)
                        + m02 * (m10 * m21 - m11 * m20);
        if (Math.abs(det) < W_EPSILON) {
            throw new NoninvertibleTransformException("Perspective matrix determinant is zero");
        }
        double invDet = 1.0 / det;
        return new PerspectiveTransform(
                (m11 * m22 - m12 * m21) * invDet,
                (m02 * m21 - m01 * m22) * invDet,
                (m01 * m12 - m02 * m11) * invDet,
                (m12 * m20 - m10 * m22) * invDet,
                (m00 * m22 - m02 * m20) * invDet,
                (m02 * m10 - m00 * m12) * invDet,
                (m10 * m21 - m11 * m20) * invDet,
                (m01 * m20 - m00 * m21) * invDet,
                (m00 * m11 - m01 * m10) * invDet);
    }

    public Point2D transform(Point2D src, Point2D dst) {
        double x = src.getX();
        double y = src.getY();
        double xp = m00 * x + m01 * y + m02;
        double yp = m10 * x + m11 * y + m12;
        double wp = m20 * x + m21 * y + m22;
        if (Math.abs(wp) < W_EPSILON) {
            throw new IllegalArgumentException("Perspective divide by zero at (" + x + "," + y + ")");
        }
        double invW = 1.0 / wp;
        if (dst == null) {
            dst = new Point2D.Double();
        }
        dst.setLocation(xp * invW, yp * invW);
        return dst;
    }

    /**
     * Inverse-maps a destination point into source space.
     *
     * @return {@code false} if the homogeneous coordinate is degenerate
     */
    public boolean inverseMap(double x, double y, Point2D.Double out) {
        double xp = m00 * x + m01 * y + m02;
        double yp = m10 * x + m11 * y + m12;
        double wp = m20 * x + m21 * y + m22;
        if (Math.abs(wp) < W_EPSILON) {
            return false;
        }
        double invW = 1.0 / wp;
        out.x = xp * invW;
        out.y = yp * invW;
        return Double.isFinite(out.x) && Double.isFinite(out.y);
    }

    public Rectangle2D transformedBounds(double width, double height) {
        Point2D[] corners = {
                new Point2D.Double(0, 0),
                new Point2D.Double(width, 0),
                new Point2D.Double(0, height),
                new Point2D.Double(width, height)
        };
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        Point2D.Double mapped = new Point2D.Double();
        for (Point2D corner : corners) {
            transform(corner, mapped);
            minX = Math.min(minX, mapped.x);
            maxX = Math.max(maxX, mapped.x);
            minY = Math.min(minY, mapped.y);
            maxY = Math.max(maxY, mapped.y);
        }
        return new Rectangle2D.Double(minX, minY, maxX - minX, maxY - minY);
    }

    public double[] rowMajor() {
        return new double[] {m00, m01, m02, m10, m11, m12, m20, m21, m22};
    }

    public boolean isAffine() {
        return Math.abs(m20) < W_EPSILON && Math.abs(m21) < W_EPSILON && Math.abs(m22 - 1.0) < 1e-9;
    }

    public String formatCoefficients() {
        double[] m = rowMajor();
        String[] parts = new String[m.length];
        for (int i = 0; i < m.length; i++) {
            parts[i] = formatCoeff(m[i]);
        }
        return String.join(", ", parts);
    }

    @Override
    public String toString() {
        return "PerspectiveTransform[" + formatCoefficients() + "]";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PerspectiveTransform that)) {
            return false;
        }
        return Arrays.equals(rowMajor(), that.rowMajor());
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(rowMajor());
    }

    private static PerspectiveTransform multiply(PerspectiveTransform a, PerspectiveTransform b) {
        return new PerspectiveTransform(
                a.m00 * b.m00 + a.m01 * b.m10 + a.m02 * b.m20,
                a.m00 * b.m01 + a.m01 * b.m11 + a.m02 * b.m21,
                a.m00 * b.m02 + a.m01 * b.m12 + a.m02 * b.m22,
                a.m10 * b.m00 + a.m11 * b.m10 + a.m12 * b.m20,
                a.m10 * b.m01 + a.m11 * b.m11 + a.m12 * b.m21,
                a.m10 * b.m02 + a.m11 * b.m12 + a.m12 * b.m22,
                a.m20 * b.m00 + a.m21 * b.m10 + a.m22 * b.m20,
                a.m20 * b.m01 + a.m21 * b.m11 + a.m22 * b.m21,
                a.m20 * b.m02 + a.m21 * b.m12 + a.m22 * b.m22);
    }

    private static String formatCoeff(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.6g", value);
    }
}
