package com.livemapper;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Displays an image with four draggable corner handles that define a perspective warp.
 * Handle positions are in image pixel coordinates.
 */
public final class ImageCanvas extends JPanel {
    private static final int HANDLE_RADIUS = 8;
    private static final Color HANDLE_FILL = new Color(255, 200, 40);
    private static final Color HANDLE_STROKE = new Color(30, 30, 30);
    private static final Color QUAD_STROKE = new Color(255, 200, 40, 200);

    private BufferedImage sourceImage;
    private BufferedImage warpedPreview;
    private final Point2D.Double[] handles = new Point2D.Double[4]; // TL, TR, BR, BL in image space
    private HomographyMatrix matrix = HomographyMatrix.identity();
    private int activeHandle = -1;
    private double viewScale = 1.0;
    private double viewOffsetX;
    private double viewOffsetY;
    private Consumer<HomographyMatrix> matrixListener;

    public ImageCanvas() {
        setBackground(new Color(40, 42, 46));
        setPreferredSize(new Dimension(800, 600));
        setOpaque(true);

        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (sourceImage == null) {
                    return;
                }
                activeHandle = hitTest(e.getX(), e.getY());
                if (activeHandle >= 0) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                activeHandle = -1;
                setCursor(Cursor.getDefaultCursor());
            }
        });

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (activeHandle < 0 || sourceImage == null) {
                    return;
                }
                Point2D.Double imagePt = viewToImage(e.getX(), e.getY());
                handles[activeHandle].setLocation(imagePt.x, imagePt.y);
                recomputeMatrixAndPreview();
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                if (sourceImage == null) {
                    return;
                }
                int hit = hitTest(e.getX(), e.getY());
                setCursor(hit >= 0
                        ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                        : Cursor.getDefaultCursor());
            }
        });
    }

    public void setMatrixListener(Consumer<HomographyMatrix> listener) {
        this.matrixListener = listener;
    }

    public HomographyMatrix getMatrix() {
        return matrix;
    }

    public BufferedImage getSourceImage() {
        return sourceImage;
    }

    public void setSourceImage(BufferedImage image) {
        this.sourceImage = image;
        this.cachedPreviewSource = null;
        if (image != null) {
            double w = image.getWidth();
            double h = image.getHeight();
            handles[0] = new Point2D.Double(0, 0);
            handles[1] = new Point2D.Double(w, 0);
            handles[2] = new Point2D.Double(w, h);
            handles[3] = new Point2D.Double(0, h);
            recomputeMatrixAndPreview();
        } else {
            Arrays.fill(handles, null);
            warpedPreview = null;
            matrix = HomographyMatrix.identity();
            notifyMatrix();
        }
        revalidate();
        repaint();
    }

    public void resetHandles() {
        if (sourceImage == null) {
            return;
        }
        setSourceImage(sourceImage);
    }

    private void recomputeMatrixAndPreview() {
        if (sourceImage == null) {
            return;
        }
        int w = sourceImage.getWidth();
        int h = sourceImage.getHeight();
        HomographyMatrix.Point2D[] src = {
                new HomographyMatrix.Point2D(0, 0),
                new HomographyMatrix.Point2D(w, 0),
                new HomographyMatrix.Point2D(w, h),
                new HomographyMatrix.Point2D(0, h)
        };
        HomographyMatrix.Point2D[] dst = {
                new HomographyMatrix.Point2D(handles[0].x, handles[0].y),
                new HomographyMatrix.Point2D(handles[1].x, handles[1].y),
                new HomographyMatrix.Point2D(handles[2].x, handles[2].y),
                new HomographyMatrix.Point2D(handles[3].x, handles[3].y)
        };
        try {
            matrix = HomographyMatrix.fromCorrespondences(src, dst);
            // Interactive preview: warp a downscaled copy for responsiveness
            BufferedImage previewSource = previewSourceImage();
            double scale = (double) previewSource.getWidth() / w;
            HomographyMatrix scaledMatrix = scaleHomography(matrix, scale);
            PerspectiveWarper.WarpResult result =
                    PerspectiveWarper.warpToBounds(previewSource, scaledMatrix);
            warpedPreview = result.image();
            previewOffsetX = result.offsetX() / scale;
            previewOffsetY = result.offsetY() / scale;
            previewPixelScale = scale;
        } catch (RuntimeException ex) {
            // Keep previous matrix on degenerate handle configs
            warpedPreview = null;
        }
        notifyMatrix();
    }

    private static final int PREVIEW_MAX_EDGE = 720;
    private BufferedImage cachedPreviewSource;
    private double previewPixelScale = 1.0;

    private BufferedImage previewSourceImage() {
        int w = sourceImage.getWidth();
        int h = sourceImage.getHeight();
        int maxEdge = Math.max(w, h);
        if (maxEdge <= PREVIEW_MAX_EDGE) {
            return sourceImage;
        }
        if (cachedPreviewSource != null
                && cachedPreviewSource.getWidth() == Math.round(w * (PREVIEW_MAX_EDGE / (double) maxEdge))) {
            return cachedPreviewSource;
        }
        double scale = PREVIEW_MAX_EDGE / (double) maxEdge;
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        BufferedImage scaled = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(sourceImage, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        cachedPreviewSource = scaled;
        return scaled;
    }

    /** Maps a full-resolution homography into the coordinate space of a scaled image. */
    private static HomographyMatrix scaleHomography(HomographyMatrix h, double s) {
        // H' = S * H * S^-1  where S scales coordinates by s
        // For mapping src' -> dst' when src' = s*src and we want dst' = s*dst:
        // dst' = s * H * (src'/s) = (S H S^-1) src'
        double[] m = new double[9];
        // S H S^-1:
        // row0: h00, h01, h02*s
        // row1: h10, h11, h12*s
        // row2: h20/s, h21/s, h22
        m[0] = h.get(0, 0);
        m[1] = h.get(1, 0);
        m[2] = h.get(2, 0) / s;
        m[3] = h.get(0, 1);
        m[4] = h.get(1, 1);
        m[5] = h.get(2, 1) / s;
        m[6] = h.get(0, 2) * s;
        m[7] = h.get(1, 2) * s;
        m[8] = h.get(2, 2);
        return new HomographyMatrix(m);
    }

    private double previewOffsetX;
    private double previewOffsetY;

    private void notifyMatrix() {
        if (matrixListener != null) {
            HomographyMatrix snapshot = matrix;
            SwingUtilities.invokeLater(() -> matrixListener.accept(snapshot));
        }
    }

    private void updateViewTransform() {
        if (sourceImage == null) {
            viewScale = 1;
            viewOffsetX = 0;
            viewOffsetY = 0;
            return;
        }

        // Fit a generous bounding box of source + handles into the panel
        double minX = 0, minY = 0, maxX = sourceImage.getWidth(), maxY = sourceImage.getHeight();
        for (Point2D.Double handle : handles) {
            if (handle == null) {
                continue;
            }
            minX = Math.min(minX, handle.x);
            minY = Math.min(minY, handle.y);
            maxX = Math.max(maxX, handle.x);
            maxY = Math.max(maxY, handle.y);
        }
        double pad = 40;
        minX -= pad;
        minY -= pad;
        maxX += pad;
        maxY += pad;

        double contentW = Math.max(1, maxX - minX);
        double contentH = Math.max(1, maxY - minY);
        double sx = (getWidth() - 20.0) / contentW;
        double sy = (getHeight() - 20.0) / contentH;
        viewScale = Math.max(0.05, Math.min(sx, sy));
        viewOffsetX = (getWidth() - contentW * viewScale) / 2.0 - minX * viewScale;
        viewOffsetY = (getHeight() - contentH * viewScale) / 2.0 - minY * viewScale;
    }

    private Point2D.Double viewToImage(int vx, int vy) {
        return new Point2D.Double(
                (vx - viewOffsetX) / viewScale,
                (vy - viewOffsetY) / viewScale
        );
    }

    private Point2D.Double imageToView(double ix, double iy) {
        return new Point2D.Double(
                ix * viewScale + viewOffsetX,
                iy * viewScale + viewOffsetY
        );
    }

    private int hitTest(int vx, int vy) {
        for (int i = 0; i < handles.length; i++) {
            if (handles[i] == null) {
                continue;
            }
            Point2D.Double v = imageToView(handles[i].x, handles[i].y);
            double dx = v.x - vx;
            double dy = v.y - vy;
            if (dx * dx + dy * dy <= (HANDLE_RADIUS + 4) * (HANDLE_RADIUS + 4)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            if (sourceImage == null) {
                g2.setColor(new Color(180, 180, 185));
                String msg = "Open an image to begin";
                int tw = g2.getFontMetrics().stringWidth(msg);
                g2.drawString(msg, (getWidth() - tw) / 2, getHeight() / 2);
                return;
            }

            updateViewTransform();

            if (warpedPreview != null) {
                Point2D.Double topLeft = imageToView(previewOffsetX, previewOffsetY);
                double drawScale = viewScale / previewPixelScale;
                int dw = Math.max(1, (int) Math.round(warpedPreview.getWidth() * drawScale));
                int dh = Math.max(1, (int) Math.round(warpedPreview.getHeight() * drawScale));
                g2.drawImage(warpedPreview, (int) Math.round(topLeft.x), (int) Math.round(topLeft.y),
                        dw, dh, null);
            } else {
                Point2D.Double origin = imageToView(0, 0);
                int dw = Math.max(1, (int) Math.round(sourceImage.getWidth() * viewScale));
                int dh = Math.max(1, (int) Math.round(sourceImage.getHeight() * viewScale));
                g2.drawImage(sourceImage, (int) Math.round(origin.x), (int) Math.round(origin.y),
                        dw, dh, null);
            }

            // Quad outline
            g2.setStroke(new BasicStroke(1.5f));
            g2.setColor(QUAD_STROKE);
            for (int i = 0; i < 4; i++) {
                Point2D.Double a = imageToView(handles[i].x, handles[i].y);
                Point2D.Double b = imageToView(handles[(i + 1) % 4].x, handles[(i + 1) % 4].y);
                g2.draw(new Line2D.Double(a.x, a.y, b.x, b.y));
            }

            // Handles
            for (int i = 0; i < 4; i++) {
                Point2D.Double v = imageToView(handles[i].x, handles[i].y);
                Ellipse2D.Double circle = new Ellipse2D.Double(
                        v.x - HANDLE_RADIUS, v.y - HANDLE_RADIUS,
                        HANDLE_RADIUS * 2.0, HANDLE_RADIUS * 2.0);
                g2.setColor(HANDLE_FILL);
                g2.fill(circle);
                g2.setColor(HANDLE_STROKE);
                g2.setStroke(new BasicStroke(1.5f));
                g2.draw(circle);
            }
        } finally {
            g2.dispose();
        }
    }
}
