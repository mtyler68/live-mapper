package com.livemapper;

import javax.swing.Icon;
import javax.swing.ImageIcon;
import java.awt.Image;
import java.net.URL;

/** Toolbar icons for the Perspective Editor, loaded from {@code /icons/} on the classpath. */
final class PerspectiveToolbarIcons {
    private static final int SIZE = 20;

    private PerspectiveToolbarIcons() {
    }

    static Icon open() {
        return load("stash--image-open-light.png");
    }

    static Icon undo() {
        return load("material-symbols-light--undo-rounded.png");
    }

    static Icon redo() {
        return load("material-symbols-light--redo-rounded.png");
    }

    static Icon resetHandles() {
        return load("gis--rectangle-pt.png");
    }

    static Icon zoomOut() {
        return load("material-symbols-light--zoom-out.png");
    }

    static Icon zoomIn() {
        return load("material-symbols-light--zoom-in.png");
    }

    static Icon fitView() {
        return load("ic--outline-fit-screen.png");
    }

    static Icon preview() {
        return load("mdi-light--eye.png");
    }

    static Icon closePreview() {
        return load("basil--eye-closed-outline.png");
    }

    private static Icon load(String fileName) {
        URL url = PerspectiveToolbarIcons.class.getResource("/icons/" + fileName);
        if (url == null) {
            throw new IllegalStateException("Missing toolbar icon: /icons/" + fileName);
        }
        ImageIcon raw = new ImageIcon(url);
        if (raw.getIconWidth() <= 0 || raw.getIconHeight() <= 0) {
            throw new IllegalStateException("Unreadable toolbar icon: /icons/" + fileName);
        }
        Image scaled = raw.getImage().getScaledInstance(SIZE, SIZE, Image.SCALE_SMOOTH);
        return new ImageIcon(scaled);
    }
}
