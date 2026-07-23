package com.livemapper.mask;

import javax.swing.ButtonGroup;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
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
import java.util.List;
import java.util.function.Consumer;

/**
 * Canvas for drawing and editing mask polygons over an image.
 * Supports undo/redo, vertex/edge context menus, and in-progress point undo via right-click.
 */
public final class MaskCanvas extends JPanel {
    private static final int HANDLE_RADIUS = 6;
    private static final double EDGE_HIT_PX = 8;
    private static final double ZOOM_STEP = 1.15;
    private static final double MIN_SCALE = 0.05;
    private static final double MAX_SCALE = 32;

    private BufferedImage image;
    private ImageMask mask = new ImageMask();
    private MaskPolygon activePolygon;
    private int selectedPolygonIndex = -1;
    private int dragVertex = -1;
    private boolean drawing;
    private boolean dragPushedHistory;

    private double viewScale = 1;
    private double viewOffsetX;
    private double viewOffsetY;
    private boolean customView;
    private boolean panning;
    private int lastPanX;
    private int lastPanY;

    private final MaskHistory history = new MaskHistory();
    private Consumer<Void> changeListener;
    private Runnable viewChangeListener;

    public MaskCanvas() {
        setBackground(new Color(40, 42, 46));
        setPreferredSize(new Dimension(900, 640));
        setOpaque(true);

        addMouseWheelListener(this::onWheel);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (image == null) {
                    return;
                }
                if (javax.swing.SwingUtilities.isMiddleMouseButton(e)
                        || (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.isAltDown())) {
                    panning = true;
                    lastPanX = e.getX();
                    lastPanY = e.getY();
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    return;
                }
                if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    handleRightClick(e);
                    return;
                }
                if (!javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }

                VertexHit vertexHit = hitTestVertex(e.getX(), e.getY());
                // Clicking the starting handle while drawing closes the polygon
                if (drawing && activePolygon != null && !activePolygon.isClosed()
                        && vertexHit != null
                        && mask.getPolygons().get(vertexHit.polygonIndex()) == activePolygon
                        && vertexHit.vertexIndex() == 0
                        && activePolygon.size() >= 3) {
                    closeActivePolygon();
                    return;
                }

                if (vertexHit != null) {
                    MaskPolygon hitPoly = mask.getPolygons().get(vertexHit.polygonIndex());
                    boolean drawingActiveOpen = drawing && activePolygon != null
                            && !activePolygon.isClosed()
                            && hitPoly == activePolygon;
                    if (!drawingActiveOpen) {
                        selectedPolygonIndex = vertexHit.polygonIndex();
                        dragVertex = vertexHit.vertexIndex();
                        dragPushedHistory = false;
                        drawing = false;
                        activePolygon = hitPoly;
                        notifyChange();
                        repaint();
                        return;
                    }
                }

                Point2D.Double img = viewToImage(e.getX(), e.getY());
                if (drawing && activePolygon != null) {
                    if (e.getClickCount() >= 2 && activePolygon.size() >= 3) {
                        closeActivePolygon();
                    } else {
                        pushHistory();
                        activePolygon.add(img.x, img.y);
                        notifyChange();
                        repaint();
                    }
                    return;
                }

                if (activePolygon != null && !activePolygon.isClosed()) {
                    pushHistory();
                    activePolygon.add(img.x, img.y);
                    drawing = true;
                    notifyChange();
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragVertex = -1;
                dragPushedHistory = false;
                panning = false;
                setCursor(Cursor.getDefaultCursor());
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)
                        && !drawing && image != null && dragVertex < 0) {
                    resetView();
                }
            }
        });

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (panning) {
                    viewOffsetX += e.getX() - lastPanX;
                    viewOffsetY += e.getY() - lastPanY;
                    lastPanX = e.getX();
                    lastPanY = e.getY();
                    customView = true;
                    repaint();
                    return;
                }
                if (dragVertex >= 0 && activePolygon != null) {
                    if (!dragPushedHistory) {
                        pushHistory();
                        dragPushedHistory = true;
                    }
                    Point2D.Double img = viewToImage(e.getX(), e.getY());
                    activePolygon.set(dragVertex, img.x, img.y);
                    notifyChange();
                    repaint();
                }
            }
        });
    }

    private void handleRightClick(MouseEvent e) {
        // While drawing: remove only the last point
        if (drawing && activePolygon != null && !activePolygon.isClosed()) {
            if (activePolygon.size() > 0) {
                pushHistory();
                activePolygon.remove(activePolygon.size() - 1);
                if (activePolygon.size() == 0) {
                    mask.removePolygon(activePolygon);
                    activePolygon = null;
                    selectedPolygonIndex = -1;
                    drawing = false;
                }
                notifyChange();
                repaint();
            }
            return;
        }

        VertexHit vertexHit = hitTestVertex(e.getX(), e.getY());
        if (vertexHit != null) {
            MaskPolygon poly = mask.getPolygons().get(vertexHit.polygonIndex());
            if (poly.isClosed()) {
                selectedPolygonIndex = vertexHit.polygonIndex();
                activePolygon = poly;
                showDeleteVertexMenu(e, vertexHit);
                notifyChange();
                repaint();
            }
            return;
        }

        EdgeHit edgeHit = hitTestEdge(e.getX(), e.getY());
        if (edgeHit != null) {
            MaskPolygon poly = mask.getPolygons().get(edgeHit.polygonIndex());
            if (poly.isClosed()) {
                selectedPolygonIndex = edgeHit.polygonIndex();
                activePolygon = poly;
                showAddVertexMenu(e, edgeHit);
                notifyChange();
                repaint();
            }
        }
    }

    private void showDeleteVertexMenu(MouseEvent e, VertexHit hit) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem deletePoint = new JMenuItem("Delete point");
        deletePoint.addActionListener(ev -> {
            MaskPolygon poly = mask.getPolygons().get(hit.polygonIndex());
            if (poly.size() <= 3) {
                pushHistory();
                mask.removePolygon(poly);
                activePolygon = null;
                selectedPolygonIndex = -1;
                drawing = false;
            } else {
                pushHistory();
                poly.remove(hit.vertexIndex());
                selectedPolygonIndex = hit.polygonIndex();
                activePolygon = poly;
            }
            notifyChange();
            repaint();
        });
        menu.add(deletePoint);
        addModeMenuItems(menu, hit.polygonIndex());
        JMenuItem deletePolygon = new JMenuItem("Delete Polygon");
        deletePolygon.addActionListener(ev -> deletePolygonAt(hit.polygonIndex()));
        menu.add(deletePolygon);
        menu.show(this, e.getX(), e.getY());
    }

    private void showAddVertexMenu(MouseEvent e, EdgeHit hit) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem add = new JMenuItem("Add point");
        add.addActionListener(ev -> {
            MaskPolygon poly = mask.getPolygons().get(hit.polygonIndex());
            pushHistory();
            poly.insert(hit.insertIndex(), hit.imageX(), hit.imageY());
            selectedPolygonIndex = hit.polygonIndex();
            activePolygon = poly;
            notifyChange();
            repaint();
        });
        menu.add(add);
        addModeMenuItems(menu, hit.polygonIndex());
        JMenuItem deletePolygon = new JMenuItem("Delete Polygon");
        deletePolygon.addActionListener(ev -> deletePolygonAt(hit.polygonIndex()));
        menu.add(deletePolygon);
        menu.show(this, e.getX(), e.getY());
    }

    private void addModeMenuItems(JPopupMenu menu, int polygonIndex) {
        MaskPolygon poly = mask.getPolygons().get(polygonIndex);
        menu.addSeparator();
        ButtonGroup modeGroup = new ButtonGroup();
        JRadioButtonMenuItem keepInside = new JRadioButtonMenuItem(
                "Keep Inside", poly.getMode() == MaskPolygon.Mode.KEEP_INSIDE);
        JRadioButtonMenuItem removeInside = new JRadioButtonMenuItem(
                "Remove Inside", poly.getMode() == MaskPolygon.Mode.REMOVE_INSIDE);
        modeGroup.add(keepInside);
        modeGroup.add(removeInside);
        keepInside.addActionListener(ev -> setPolygonMode(polygonIndex, MaskPolygon.Mode.KEEP_INSIDE));
        removeInside.addActionListener(ev -> setPolygonMode(polygonIndex, MaskPolygon.Mode.REMOVE_INSIDE));
        menu.add(keepInside);
        menu.add(removeInside);
        menu.addSeparator();
    }

    private void setPolygonMode(int polygonIndex, MaskPolygon.Mode mode) {
        if (polygonIndex < 0 || polygonIndex >= mask.getPolygons().size()) {
            return;
        }
        MaskPolygon poly = mask.getPolygons().get(polygonIndex);
        if (poly.getMode() == mode) {
            return;
        }
        pushHistory();
        poly.setMode(mode);
        selectedPolygonIndex = polygonIndex;
        activePolygon = poly;
        notifyChange();
        repaint();
    }

    private void deletePolygonAt(int polygonIndex) {
        if (polygonIndex < 0 || polygonIndex >= mask.getPolygons().size()) {
            return;
        }
        MaskPolygon poly = mask.getPolygons().get(polygonIndex);
        pushHistory();
        mask.removePolygon(poly);
        activePolygon = null;
        selectedPolygonIndex = -1;
        drawing = false;
        notifyChange();
        repaint();
    }

    private VertexHit hitTestVertex(int viewX, int viewY) {
        double threshold = (HANDLE_RADIUS + 3) * (HANDLE_RADIUS + 3);
        for (int p = 0; p < mask.getPolygons().size(); p++) {
            MaskPolygon poly = mask.getPolygons().get(p);
            for (int v = 0; v < poly.size(); v++) {
                Point2D.Double pt = poly.get(v);
                Point2D.Double vp = imageToView(pt.x, pt.y);
                double dx = vp.x - viewX;
                double dy = vp.y - viewY;
                if (dx * dx + dy * dy <= threshold) {
                    return new VertexHit(p, v);
                }
            }
        }
        return null;
    }

    private EdgeHit hitTestEdge(int viewX, int viewY) {
        double bestDist = EDGE_HIT_PX;
        EdgeHit best = null;
        for (int p = 0; p < mask.getPolygons().size(); p++) {
            MaskPolygon poly = mask.getPolygons().get(p);
            if (!poly.isClosed() || poly.size() < 2) {
                continue;
            }
            int n = poly.size();
            for (int v = 0; v < n; v++) {
                Point2D.Double a = poly.get(v);
                Point2D.Double b = poly.get((v + 1) % n);
                Point2D.Double va = imageToView(a.x, a.y);
                Point2D.Double vb = imageToView(b.x, b.y);
                ClosestPoint closest = closestPointOnSegment(viewX, viewY, va.x, va.y, vb.x, vb.y);
                if (closest.distance() < bestDist) {
                    // Reject if too close to an existing vertex (prefer vertex menu)
                    if (closest.t() > 0.05 && closest.t() < 0.95) {
                        Point2D.Double img = viewToImage(closest.x(), closest.y());
                        bestDist = closest.distance();
                        best = new EdgeHit(p, v + 1, img.x, img.y);
                    }
                }
            }
        }
        return best;
    }

    private static ClosestPoint closestPointOnSegment(
            double px, double py, double ax, double ay, double bx, double by) {
        double abx = bx - ax;
        double aby = by - ay;
        double len2 = abx * abx + aby * aby;
        double t = len2 < 1e-12 ? 0 : ((px - ax) * abx + (py - ay) * aby) / len2;
        t = Math.max(0, Math.min(1, t));
        double cx = ax + t * abx;
        double cy = ay + t * aby;
        double dx = px - cx;
        double dy = py - cy;
        return new ClosestPoint(cx, cy, Math.sqrt(dx * dx + dy * dy), t);
    }

    public void setChangeListener(Consumer<Void> listener) {
        this.changeListener = listener;
    }

    public ImageMask getMask() {
        return mask;
    }

    public BufferedImage getImage() {
        return image;
    }

    public boolean canUndo() {
        return history.canUndo();
    }

    public boolean canRedo() {
        return history.canRedo();
    }

    public MaskPolygon getSelectedPolygon() {
        if (selectedPolygonIndex >= 0 && selectedPolygonIndex < mask.getPolygons().size()) {
            return mask.getPolygons().get(selectedPolygonIndex);
        }
        return activePolygon != null && !activePolygon.isClosed() ? activePolygon : null;
    }

    public void setImage(BufferedImage image) {
        this.image = image;
        this.mask = image == null ? new ImageMask() : new ImageMask(image.getWidth(), image.getHeight());
        this.activePolygon = null;
        this.selectedPolygonIndex = -1;
        this.drawing = false;
        this.customView = false;
        history.clear();
        notifyChange();
        repaint();
    }

    public void resizeImage(int newWidth, int newHeight) {
        if (image == null) {
            throw new IllegalStateException("No image loaded");
        }
        if (newWidth < 1 || newHeight < 1) {
            throw new IllegalArgumentException("Size must be at least 1×1 pixels");
        }
        if (newWidth == image.getWidth() && newHeight == image.getHeight()) {
            return;
        }
        pushHistory();
        BufferedImage resized = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = resized.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, newWidth, newHeight, null);
        } finally {
            g.dispose();
        }
        mask.scaleTo(newWidth, newHeight);
        image = resized;
        customView = false;
        notifyChange();
        repaint();
    }

    public void setMask(ImageMask loaded) {
        pushHistory();
        this.mask = loaded == null ? new ImageMask() : loaded;
        if (image != null) {
            mask.setSize(image.getWidth(), image.getHeight());
        }
        activePolygon = null;
        selectedPolygonIndex = mask.getPolygons().isEmpty() ? -1 : 0;
        drawing = false;
        notifyChange();
        repaint();
    }

    public void startNewPolygon() {
        if (image == null) {
            return;
        }
        if (activePolygon != null && !activePolygon.isClosed()) {
            // Keep current open polygon if present
            return;
        }
        pushHistory();
        activePolygon = mask.addPolygon();
        selectedPolygonIndex = mask.getPolygons().size() - 1;
        drawing = true;
        notifyChange();
        repaint();
    }

    public void closeActivePolygon() {
        if (activePolygon == null) {
            return;
        }
        pushHistory();
        if (activePolygon.size() < 3) {
            mask.removePolygon(activePolygon);
            activePolygon = null;
            selectedPolygonIndex = -1;
            drawing = false;
            notifyChange();
            repaint();
            return;
        }
        activePolygon.setClosed(true);
        drawing = false;
        notifyChange();
        repaint();
    }

    public void deleteSelectedPolygon() {
        MaskPolygon selected = getSelectedPolygon();
        if (selected == null) {
            return;
        }
        pushHistory();
        mask.removePolygon(selected);
        activePolygon = null;
        selectedPolygonIndex = -1;
        drawing = false;
        notifyChange();
        repaint();
    }

    public void setSelectedMode(MaskPolygon.Mode mode) {
        MaskPolygon selected = getSelectedPolygon();
        if (selected == null) {
            return;
        }
        int index = selectedPolygonIndex;
        if (index < 0 || index >= mask.getPolygons().size()
                || mask.getPolygons().get(index) != selected) {
            index = mask.getPolygons().indexOf(selected);
        }
        if (index < 0) {
            return;
        }
        setPolygonMode(index, mode);
    }

    public void setViewChangeListener(Runnable listener) {
        this.viewChangeListener = listener;
    }

    public double getViewScale() {
        ensureView();
        return viewScale;
    }

    public double getMinViewScale() {
        return MIN_SCALE;
    }

    public double getMaxViewScale() {
        return MAX_SCALE;
    }

    /** Sets absolute zoom level, anchored at the viewport center. */
    public void setViewScale(double scale) {
        if (image == null) {
            return;
        }
        ensureView();
        double next = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
        if (Math.abs(next - viewScale) < 1e-9) {
            return;
        }
        double vx = getWidth() / 2.0;
        double vy = getHeight() / 2.0;
        Point2D.Double img = viewToImage(vx, vy);
        viewScale = next;
        viewOffsetX = vx - img.x * viewScale;
        viewOffsetY = vy - img.y * viewScale;
        customView = true;
        notifyViewChange();
        repaint();
    }

    public void undo() {
        MaskHistory.Snapshot previous = history.undo(snapshot());
        if (previous == null) {
            return;
        }
        restore(previous);
    }

    public void redo() {
        MaskHistory.Snapshot next = history.redo(snapshot());
        if (next == null) {
            return;
        }
        restore(next);
    }

    private void pushHistory() {
        history.push(snapshot());
    }

    private MaskHistory.Snapshot snapshot() {
        return new MaskHistory.Snapshot(image, mask.copy(), selectedPolygonIndex, drawing);
    }

    private void restore(MaskHistory.Snapshot snapshot) {
        image = snapshot.image();
        mask = snapshot.mask().copy();
        selectedPolygonIndex = snapshot.selectedPolygonIndex();
        drawing = snapshot.drawing();
        if (selectedPolygonIndex >= 0 && selectedPolygonIndex < mask.getPolygons().size()) {
            activePolygon = mask.getPolygons().get(selectedPolygonIndex);
        } else {
            activePolygon = null;
            selectedPolygonIndex = -1;
        }
        // If restoring an open drawing polygon, keep drawing flag consistent
        if (activePolygon != null && !activePolygon.isClosed()) {
            drawing = true;
        } else if (activePolygon != null && activePolygon.isClosed()) {
            drawing = false;
        }
        notifyChange();
        repaint();
    }

    public void resetView() {
        customView = false;
        ensureView();
        notifyViewChange();
        repaint();
    }

    public void zoomIn() {
        zoomAt(getWidth() / 2.0, getHeight() / 2.0, ZOOM_STEP);
    }

    public void zoomOut() {
        zoomAt(getWidth() / 2.0, getHeight() / 2.0, 1.0 / ZOOM_STEP);
    }

    private void onWheel(MouseWheelEvent e) {
        if (image == null) {
            return;
        }
        ensureView();
        double factor = e.getPreciseWheelRotation() < 0 ? ZOOM_STEP : 1.0 / ZOOM_STEP;
        zoomAt(e.getX(), e.getY(), factor);
    }

    private void zoomAt(double vx, double vy, double factor) {
        ensureView();
        Point2D.Double img = viewToImage(vx, vy);
        double next = Math.max(MIN_SCALE, Math.min(MAX_SCALE, viewScale * factor));
        viewScale = next;
        viewOffsetX = vx - img.x * viewScale;
        viewOffsetY = vy - img.y * viewScale;
        customView = true;
        notifyViewChange();
        repaint();
    }

    private void ensureView() {
        if (!customView) {
            fitView();
        }
    }

    private void fitView() {
        if (image == null || getWidth() <= 0 || getHeight() <= 0) {
            viewScale = 1;
            viewOffsetX = 0;
            viewOffsetY = 0;
            return;
        }
        double pad = 24;
        double sx = (getWidth() - pad * 2) / image.getWidth();
        double sy = (getHeight() - pad * 2) / image.getHeight();
        viewScale = Math.max(MIN_SCALE, Math.min(sx, sy));
        viewOffsetX = (getWidth() - image.getWidth() * viewScale) / 2.0;
        viewOffsetY = (getHeight() - image.getHeight() * viewScale) / 2.0;
    }

    private Point2D.Double viewToImage(double vx, double vy) {
        return new Point2D.Double((vx - viewOffsetX) / viewScale, (vy - viewOffsetY) / viewScale);
    }

    private Point2D.Double imageToView(double ix, double iy) {
        return new Point2D.Double(ix * viewScale + viewOffsetX, iy * viewScale + viewOffsetY);
    }

    private void notifyChange() {
        if (changeListener != null) {
            changeListener.accept(null);
        }
    }

    private void notifyViewChange() {
        if (viewChangeListener != null) {
            viewChangeListener.run();
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (image == null) {
                g2.setColor(new Color(180, 180, 185));
                String msg = "Open an image to create a mask";
                int tw = g2.getFontMetrics().stringWidth(msg);
                g2.drawString(msg, (getWidth() - tw) / 2, getHeight() / 2);
                return;
            }
            if (!customView) {
                fitView();
            }

            int dw = Math.max(1, (int) Math.round(image.getWidth() * viewScale));
            int dh = Math.max(1, (int) Math.round(image.getHeight() * viewScale));
            g2.drawImage(image, (int) Math.round(viewOffsetX), (int) Math.round(viewOffsetY), dw, dh, null);

            List<MaskPolygon> polygons = mask.getPolygons();
            for (int i = 0; i < polygons.size(); i++) {
                MaskPolygon poly = polygons.get(i);
                boolean selected = i == selectedPolygonIndex || poly == activePolygon;
                Color stroke = poly.getMode() == MaskPolygon.Mode.KEEP_INSIDE
                        ? new Color(80, 200, 120, selected ? 255 : 200)
                        : new Color(220, 120, 80, selected ? 255 : 200);
                g2.setStroke(new BasicStroke(selected ? 2.2f : 1.5f));
                g2.setColor(stroke);

                List<Point2D.Double> pts = poly.getPoints();
                for (int v = 0; v < pts.size(); v++) {
                    Point2D.Double a = imageToView(pts.get(v).x, pts.get(v).y);
                    if (v + 1 < pts.size() || poly.isClosed()) {
                        Point2D.Double b = imageToView(
                                pts.get((v + 1) % pts.size()).x,
                                pts.get((v + 1) % pts.size()).y);
                        if (v + 1 < pts.size() || (poly.isClosed() && pts.size() >= 3)) {
                            g2.draw(new Line2D.Double(a.x, a.y, b.x, b.y));
                        }
                    }
                    Ellipse2D.Double handle = new Ellipse2D.Double(
                            a.x - HANDLE_RADIUS, a.y - HANDLE_RADIUS,
                            HANDLE_RADIUS * 2.0, HANDLE_RADIUS * 2.0);
                    g2.setColor(selected ? Color.WHITE : stroke);
                    g2.fill(handle);
                    g2.setColor(Color.DARK_GRAY);
                    g2.draw(handle);
                    g2.setColor(stroke);
                }
            }
        } finally {
            g2.dispose();
        }
    }

    private record VertexHit(int polygonIndex, int vertexIndex) {
    }

    private record EdgeHit(int polygonIndex, int insertIndex, double imageX, double imageY) {
    }

    private record ClosestPoint(double x, double y, double distance, double t) {
    }
}
