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
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Displays an image with four draggable corner handles that define a perspective warp.
 * Handle positions are in image pixel coordinates. View zoom/pan affect only this canvas —
 * they do not change the transformation matrix or fullscreen preview.
 */
public final class ImageCanvas extends JPanel {
    private static final int HANDLE_RADIUS = 8;
    private static final Color HANDLE_FILL = new Color(255, 200, 40);
    private static final Color HANDLE_STROKE = new Color(30, 30, 30);
    private static final Color QUAD_STROKE = new Color(255, 200, 40, 200);
    private static final double MIN_VIEW_SCALE = 0.02;
    private static final double MAX_VIEW_SCALE = 64.0;
    private static final double ZOOM_STEP = 1.15;

    private BufferedImage sourceImage;
    private BufferedImage warpedPreview;
    private final Point2D.Double[] handles = new Point2D.Double[4]; // TL, TR, BR, BL in image space
    private HomographyMatrix matrix = HomographyMatrix.identity();
    private int activeHandle = -1;
    private boolean dragPushedHistory;
    private boolean panning;
    private int lastPanX;
    private int lastPanY;

    /** Pixels per image unit. When {@code customView} is false, recomputed to fit. */
    private double viewScale = 1.0;
    private double viewOffsetX;
    private double viewOffsetY;
    /** When true, zoom/pan are user-controlled and not overwritten by auto-fit. */
    private boolean customView;
    private Consumer<HomographyMatrix> matrixListener;
    private Consumer<Double> zoomListener;
    private Consumer<Void> historyListener;
    private final PerspectiveHistory history = new PerspectiveHistory();

    public ImageCanvas() {
        setBackground(new Color(40, 42, 46));
        setPreferredSize(new Dimension(800, 600));
        setOpaque(true);

        addMouseWheelListener(this::onMouseWheel);

        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (sourceImage == null) {
                    return;
                }
                if (SwingUtilities.isMiddleMouseButton(e)
                        || (SwingUtilities.isLeftMouseButton(e) && e.isAltDown())) {
                    panning = true;
                    lastPanX = e.getX();
                    lastPanY = e.getY();
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                activeHandle = hitTest(e.getX(), e.getY());
                dragPushedHistory = false;
                if (activeHandle >= 0) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                activeHandle = -1;
                dragPushedHistory = false;
                panning = false;
                updateHoverCursor(e.getX(), e.getY());
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                        && activeHandle < 0 && sourceImage != null) {
                    resetView();
                }
            }
        });

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (sourceImage == null) {
                    return;
                }
                if (panning) {
                    int dx = e.getX() - lastPanX;
                    int dy = e.getY() - lastPanY;
                    lastPanX = e.getX();
                    lastPanY = e.getY();
                    viewOffsetX += dx;
                    viewOffsetY += dy;
                    customView = true;
                    notifyZoom();
                    repaint();
                    return;
                }
                if (activeHandle < 0) {
                    return;
                }
                if (!dragPushedHistory) {
                    pushHistory();
                    dragPushedHistory = true;
                }
                Point2D.Double imagePt = viewToImage(e.getX(), e.getY());
                handles[activeHandle].setLocation(imagePt.x, imagePt.y);
                recomputeMatrixAndPreview();
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                updateHoverCursor(e.getX(), e.getY());
            }
        });
    }

    public void setMatrixListener(Consumer<HomographyMatrix> listener) {
        this.matrixListener = listener;
    }

    public void setZoomListener(Consumer<Double> listener) {
        this.zoomListener = listener;
    }

    public void setHistoryListener(Consumer<Void> listener) {
        this.historyListener = listener;
    }

    public boolean canUndo() {
        return history.canUndo();
    }

    public boolean canRedo() {
        return history.canRedo();
    }

    public void undo() {
        PerspectiveHistory.Snapshot previous = history.undo(snapshot());
        if (previous == null) {
            return;
        }
        restore(previous);
    }

    public void redo() {
        PerspectiveHistory.Snapshot next = history.redo(snapshot());
        if (next == null) {
            return;
        }
        restore(next);
    }

    public HomographyMatrix getMatrix() {
        return matrix;
    }

    public BufferedImage getSourceImage() {
        return sourceImage;
    }

    /** Current view zoom relative to a fitted view (1.0 ≈ fit-to-window). */
    public double getZoomFactor() {
        if (sourceImage == null) {
            return 1.0;
        }
        double fit = computeFitScale();
        if (fit <= 0) {
            return 1.0;
        }
        return viewScale / fit;
    }

    public void setSourceImage(BufferedImage image) {
        this.sourceImage = image;
        this.cachedPreviewSource = null;
        history.clear();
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
        customView = false;
        revalidate();
        repaint();
        notifyZoom();
        notifyHistory();
    }

    public void resetHandles() {
        if (sourceImage == null) {
            return;
        }
        pushHistory();
        double w = sourceImage.getWidth();
        double h = sourceImage.getHeight();
        handles[0].setLocation(0, 0);
        handles[1].setLocation(w, 0);
        handles[2].setLocation(w, h);
        handles[3].setLocation(0, h);
        recomputeMatrixAndPreview();
        repaint();
    }

    /**
     * Applies a transformation matrix by moving the four corner handles to the
     * mapped image corners. Does not change the view zoom/pan.
     */
    public void applyMatrix(HomographyMatrix loaded) {
        if (sourceImage == null || loaded == null) {
            throw new IllegalStateException("Open an image before loading a matrix");
        }
        pushHistory();
        int w = sourceImage.getWidth();
        int h = sourceImage.getHeight();
        double[] out = new double[2];
        HomographyMatrix.Point2D[] corners = {
                new HomographyMatrix.Point2D(0, 0),
                new HomographyMatrix.Point2D(w, 0),
                new HomographyMatrix.Point2D(w, h),
                new HomographyMatrix.Point2D(0, h)
        };
        for (int i = 0; i < 4; i++) {
            loaded.transform(corners[i].x(), corners[i].y(), out);
            if (Double.isNaN(out[0]) || Double.isNaN(out[1])) {
                throw new IllegalArgumentException("Matrix maps a corner to an invalid point");
            }
            handles[i].setLocation(out[0], out[1]);
        }
        recomputeMatrixAndPreview();
        repaint();
    }

    private void pushHistory() {
        history.push(snapshot());
        notifyHistory();
    }

    private PerspectiveHistory.Snapshot snapshot() {
        Point2D.Double[] copy = new Point2D.Double[handles.length];
        for (int i = 0; i < handles.length; i++) {
            copy[i] = handles[i] == null ? null : new Point2D.Double(handles[i].x, handles[i].y);
        }
        return new PerspectiveHistory.Snapshot(copy);
    }

    private void restore(PerspectiveHistory.Snapshot snapshot) {
        Point2D.Double[] restored = snapshot.handles();
        for (int i = 0; i < handles.length; i++) {
            if (restored[i] == null) {
                handles[i] = null;
            } else if (handles[i] == null) {
                handles[i] = new Point2D.Double(restored[i].x, restored[i].y);
            } else {
                handles[i].setLocation(restored[i].x, restored[i].y);
            }
        }
        recomputeMatrixAndPreview();
        repaint();
        notifyHistory();
    }

    private void notifyHistory() {
        if (historyListener != null) {
            SwingUtilities.invokeLater(() -> historyListener.accept(null));
        }
    }

    /** Fits the transformation view to the window. Does not change the matrix. */
    public void resetView() {
        customView = false;
        repaint();
        notifyZoom();
    }

    /** Zooms the transformation view toward its center. Does not change the matrix. */
    public void zoomBy(double factor) {
        if (sourceImage == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        ensureViewInitialized();
        zoomAt(getWidth() / 2.0, getHeight() / 2.0, factor);
    }

    public void zoomIn() {
        zoomBy(ZOOM_STEP);
    }

    public void zoomOut() {
        zoomBy(1.0 / ZOOM_STEP);
    }

    private void onMouseWheel(MouseWheelEvent e) {
        if (sourceImage == null) {
            return;
        }
        ensureViewInitialized();
        double factor = e.getPreciseWheelRotation() < 0 ? ZOOM_STEP : 1.0 / ZOOM_STEP;
        zoomAt(e.getX(), e.getY(), factor);
    }

    private void zoomAt(double viewX, double viewY, double factor) {
        Point2D.Double imagePt = viewToImage(viewX, viewY);
        double newScale = clamp(viewScale * factor, MIN_VIEW_SCALE, MAX_VIEW_SCALE);
        if (Math.abs(newScale - viewScale) < 1e-12) {
            return;
        }
        viewScale = newScale;
        viewOffsetX = viewX - imagePt.x * viewScale;
        viewOffsetY = viewY - imagePt.y * viewScale;
        customView = true;
        notifyZoom();
        repaint();
    }

    private void ensureViewInitialized() {
        if (!customView) {
            applyFitTransform();
        }
    }

    private void updateHoverCursor(int x, int y) {
        if (sourceImage == null) {
            setCursor(Cursor.getDefaultCursor());
            return;
        }
        int hit = hitTest(x, y);
        setCursor(hit >= 0
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                : Cursor.getDefaultCursor());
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
            warpedPreview = null;
        }
        notifyMatrix();
    }

    private static final int PREVIEW_MAX_EDGE = 720;
    private BufferedImage cachedPreviewSource;
    private double previewPixelScale = 1.0;
    private double previewOffsetX;
    private double previewOffsetY;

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

    private static HomographyMatrix scaleHomography(HomographyMatrix h, double s) {
        double[] m = new double[9];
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

    private void notifyMatrix() {
        if (matrixListener != null) {
            HomographyMatrix snapshot = matrix;
            SwingUtilities.invokeLater(() -> matrixListener.accept(snapshot));
        }
    }

    private void notifyZoom() {
        if (zoomListener != null) {
            double zoom = getZoomFactor();
            SwingUtilities.invokeLater(() -> zoomListener.accept(zoom));
        }
    }

    private double computeFitScale() {
        ContentBounds b = contentBounds();
        if (b == null || getWidth() <= 0 || getHeight() <= 0) {
            return 1.0;
        }
        double sx = (getWidth() - 20.0) / b.width();
        double sy = (getHeight() - 20.0) / b.height();
        return Math.max(MIN_VIEW_SCALE, Math.min(sx, sy));
    }

    private void applyFitTransform() {
        ContentBounds b = contentBounds();
        if (b == null) {
            viewScale = 1;
            viewOffsetX = 0;
            viewOffsetY = 0;
            return;
        }
        viewScale = computeFitScale();
        viewOffsetX = (getWidth() - b.width() * viewScale) / 2.0 - b.minX() * viewScale;
        viewOffsetY = (getHeight() - b.height() * viewScale) / 2.0 - b.minY() * viewScale;
    }

    private ContentBounds contentBounds() {
        if (sourceImage == null) {
            return null;
        }
        // Fit to the source image only — handle drags must not reposition the view.
        double pad = 40;
        double minX = -pad;
        double minY = -pad;
        double width = sourceImage.getWidth() + pad * 2;
        double height = sourceImage.getHeight() + pad * 2;
        return new ContentBounds(minX, minY, Math.max(1, width), Math.max(1, height));
    }

    private Point2D.Double viewToImage(double vx, double vy) {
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

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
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

            if (!customView) {
                applyFitTransform();
            }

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

            g2.setStroke(new BasicStroke(1.5f));
            g2.setColor(QUAD_STROKE);
            for (int i = 0; i < 4; i++) {
                Point2D.Double a = imageToView(handles[i].x, handles[i].y);
                Point2D.Double b = imageToView(handles[(i + 1) % 4].x, handles[(i + 1) % 4].y);
                g2.draw(new Line2D.Double(a.x, a.y, b.x, b.y));
            }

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

    private record ContentBounds(double minX, double minY, double width, double height) {
    }
}
