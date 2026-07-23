package com.livemapper;

import java.awt.geom.Point2D;
import java.util.ArrayDeque;
import java.util.Deque;

/** Undo/redo history for perspective handle positions. */
public final class PerspectiveHistory {
    private static final int MAX_DEPTH = 100;

    public record Snapshot(Point2D.Double[] handles) {
    }

    private final Deque<Snapshot> undoStack = new ArrayDeque<>();
    private final Deque<Snapshot> redoStack = new ArrayDeque<>();

    public void clear() {
        undoStack.clear();
        redoStack.clear();
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    public void push(Snapshot current) {
        undoStack.push(copyOf(current));
        while (undoStack.size() > MAX_DEPTH) {
            undoStack.removeLast();
        }
        redoStack.clear();
    }

    public Snapshot undo(Snapshot current) {
        if (undoStack.isEmpty()) {
            return null;
        }
        redoStack.push(copyOf(current));
        return undoStack.pop();
    }

    public Snapshot redo(Snapshot current) {
        if (redoStack.isEmpty()) {
            return null;
        }
        undoStack.push(copyOf(current));
        return redoStack.pop();
    }

    private static Snapshot copyOf(Snapshot snapshot) {
        Point2D.Double[] src = snapshot.handles();
        Point2D.Double[] copy = new Point2D.Double[src.length];
        for (int i = 0; i < src.length; i++) {
            copy[i] = src[i] == null ? null : new Point2D.Double(src[i].x, src[i].y);
        }
        return new Snapshot(copy);
    }
}
