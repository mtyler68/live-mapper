package com.livemapper;

import javax.swing.JFrame;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.prefs.Preferences;

/**
 * Persists and restores a frame's location and size across application restarts.
 */
public final class WindowBoundsStore {
    private WindowBoundsStore() {
    }

    /**
     * Restores saved bounds for {@code key} if present and on-screen; otherwise packs
     * and centers the frame. Continuously saves on move/resize/close.
     */
    public static void install(JFrame frame, String key, Dimension fallbackMinimum) {
        Preferences prefs = Preferences.userNodeForPackage(WindowBoundsStore.class)
                .node("windows");
        String prefix = key + ".";

        if (fallbackMinimum != null) {
            frame.setMinimumSize(fallbackMinimum);
        }

        boolean restored = restore(frame, prefs, prefix);
        if (!restored) {
            frame.pack();
            frame.setLocationRelativeTo(null);
        }

        Runnable save = () -> persist(frame, prefs, prefix);
        frame.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (frame.isShowing() && (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == 0) {
                    save.run();
                }
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                if (frame.isShowing() && (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == 0) {
                    save.run();
                }
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                save.run();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                save.run();
            }
        });
    }

    private static boolean restore(JFrame frame, Preferences prefs, String prefix) {
        int x = prefs.getInt(prefix + "x", Integer.MIN_VALUE);
        int y = prefs.getInt(prefix + "y", Integer.MIN_VALUE);
        int w = prefs.getInt(prefix + "w", -1);
        int h = prefs.getInt(prefix + "h", -1);
        if (x == Integer.MIN_VALUE || y == Integer.MIN_VALUE || w < 100 || h < 80) {
            return false;
        }

        Rectangle bounds = new Rectangle(x, y, w, h);
        if (!isVisibleOnAnyScreen(bounds)) {
            return false;
        }

        Dimension min = frame.getMinimumSize();
        if (min != null) {
            w = Math.max(w, min.width);
            h = Math.max(h, min.height);
        }
        frame.setBounds(x, y, w, h);
        return true;
    }

    private static void persist(JFrame frame, Preferences prefs, String prefix) {
        if ((frame.getExtendedState() & JFrame.ICONIFIED) != 0) {
            return;
        }
        Rectangle b = frame.getBounds();
        if (b.width < 50 || b.height < 50) {
            return;
        }
        prefs.putInt(prefix + "x", b.x);
        prefs.putInt(prefix + "y", b.y);
        prefs.putInt(prefix + "w", b.width);
        prefs.putInt(prefix + "h", b.height);
    }

    private static boolean isVisibleOnAnyScreen(Rectangle bounds) {
        for (var device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            Rectangle screen = device.getDefaultConfiguration().getBounds();
            if (screen.intersects(bounds)) {
                return true;
            }
        }
        return false;
    }
}
