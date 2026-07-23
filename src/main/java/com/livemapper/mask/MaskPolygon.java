package com.livemapper.mask;

import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A closed polygon used as an image mask region. */
public final class MaskPolygon {
    public enum Mode {
        /** Keep pixels inside the polygon (applied first). */
        KEEP_INSIDE,
        /** Remove pixels inside the polygon (applied after keep masks). */
        REMOVE_INSIDE
    }

    private final List<Point2D.Double> points = new ArrayList<>();
    private Mode mode = Mode.KEEP_INSIDE;
    private boolean closed;

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode == null ? Mode.KEEP_INSIDE : mode;
    }

    public boolean isClosed() {
        return closed;
    }

    public void setClosed(boolean closed) {
        this.closed = closed;
    }

    public List<Point2D.Double> getPoints() {
        return Collections.unmodifiableList(points);
    }

    public int size() {
        return points.size();
    }

    public Point2D.Double get(int index) {
        return points.get(index);
    }

    public void add(double x, double y) {
        points.add(new Point2D.Double(x, y));
    }

    public void insert(int index, double x, double y) {
        points.add(index, new Point2D.Double(x, y));
    }

    public void set(int index, double x, double y) {
        points.get(index).setLocation(x, y);
    }

    public void remove(int index) {
        points.remove(index);
    }

    public void clear() {
        points.clear();
        closed = false;
    }

    public MaskPolygon copy() {
        MaskPolygon copy = new MaskPolygon();
        copy.mode = mode;
        copy.closed = closed;
        for (Point2D.Double p : points) {
            copy.points.add(new Point2D.Double(p.x, p.y));
        }
        return copy;
    }

    public Path2D.Double toPath() {
        Path2D.Double path = new Path2D.Double();
        if (points.isEmpty()) {
            return path;
        }
        path.moveTo(points.get(0).x, points.get(0).y);
        for (int i = 1; i < points.size(); i++) {
            path.lineTo(points.get(i).x, points.get(i).y);
        }
        if (closed && points.size() >= 3) {
            path.closePath();
        }
        return path;
    }

    public boolean contains(double x, double y) {
        if (!closed || points.size() < 3) {
            return false;
        }
        return toPath().contains(x, y);
    }
}
