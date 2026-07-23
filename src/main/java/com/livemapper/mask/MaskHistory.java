package com.livemapper.mask;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;

/** Undo/redo history for mask editor state (image reference + mask geometry). */
public final class MaskHistory {
    private static final int MAX_DEPTH = 100;

    public record Snapshot(
            BufferedImage image,
            ImageMask mask,
            int selectedPolygonIndex,
            boolean drawing
    ) {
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

    /** Records {@code current} before a mutation. */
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
        return new Snapshot(
                snapshot.image(),
                snapshot.mask().copy(),
                snapshot.selectedPolygonIndex(),
                snapshot.drawing());
    }
}
