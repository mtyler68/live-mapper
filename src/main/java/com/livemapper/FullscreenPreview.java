package com.livemapper;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fullscreen black-background preview of a warped image on a chosen display.
 * Updates live as the transformation matrix changes. The warped image is shown
 * at 1:1 pixel scale in absolute destination coordinates (not fitted, centered,
 * or re-bounded).
 */
public final class FullscreenPreview {
    private JFrame frame;
    private PreviewPanel panel;
    private BufferedImage sourceImage;
    private int screenWidth;
    private int screenHeight;

    private final ExecutorService warpExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "fullscreen-preview-warp");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger warpGeneration = new AtomicInteger();
    private final AtomicReference<HomographyMatrix> pendingMatrix = new AtomicReference<>();
    private volatile boolean warpInFlight;

    public boolean isShowing() {
        return frame != null && frame.isDisplayable();
    }

    public void show(GraphicsDevice device, BufferedImage source, HomographyMatrix matrix) {
        closeFrameOnly();

        if (device == null || source == null || matrix == null) {
            return;
        }

        this.sourceImage = source;
        Rectangle bounds = device.getDefaultConfiguration().getBounds();
        this.screenWidth = bounds.width;
        this.screenHeight = bounds.height;

        frame = new JFrame("Fullscreen Preview", device.getDefaultConfiguration());
        frame.setUndecorated(true);
        frame.setAlwaysOnTop(true);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.getContentPane().setBackground(Color.BLACK);

        panel = new PreviewPanel();
        panel.setBackground(Color.BLACK);
        panel.setFocusable(true);
        frame.setContentPane(panel);
        frame.setBounds(bounds);
        frame.setVisible(true);

        if (device.isFullScreenSupported()) {
            try {
                device.setFullScreenWindow(frame);
            } catch (Exception ignored) {
                // Fall back to undecorated bounds-sized window
            }
        }

        panel.getInputMap(JPanel.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closePreview");
        panel.getActionMap().put("closePreview", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                close();
            }
        });

        SwingUtilities.invokeLater(panel::requestFocusInWindow);
        update(matrix);
    }

    /**
     * Re-renders the preview with a new transformation. Safe to call frequently
     * while dragging handles; warps run off the EDT and coalesce to the latest matrix.
     */
    public void update(HomographyMatrix matrix) {
        if (!isShowing() || matrix == null || sourceImage == null) {
            return;
        }
        pendingMatrix.set(matrix);
        scheduleWarp();
    }

    private void scheduleWarp() {
        if (warpInFlight) {
            return;
        }
        HomographyMatrix matrix = pendingMatrix.getAndSet(null);
        if (matrix == null) {
            return;
        }
        warpInFlight = true;
        int generation = warpGeneration.incrementAndGet();
        BufferedImage src = sourceImage;
        int outW = screenWidth;
        int outH = screenHeight;

        warpExecutor.execute(() -> {
            BufferedImage displayImage = null;
            try {
                // Warp directly into screen pixels using absolute destination coordinates
                BufferedImage warped = PerspectiveWarper.warp(src, matrix, outW, outH);
                displayImage = PerspectiveWarper.placeOnBlack(warped, outW, outH);
            } catch (RuntimeException ignored) {
                // Degenerate handle configuration — keep previous frame
            }

            BufferedImage result = displayImage;
            SwingUtilities.invokeLater(() -> {
                warpInFlight = false;
                if (generation == warpGeneration.get() && result != null && panel != null) {
                    panel.setDisplayImage(result);
                }
                if (pendingMatrix.get() != null) {
                    scheduleWarp();
                }
            });
        });
    }

    public void close() {
        warpGeneration.incrementAndGet();
        pendingMatrix.set(null);
        warpInFlight = false;
        closeFrameOnly();
        sourceImage = null;
        panel = null;
    }

    private void closeFrameOnly() {
        if (frame == null) {
            return;
        }
        GraphicsDevice device = frame.getGraphicsConfiguration().getDevice();
        if (device.getFullScreenWindow() == frame) {
            device.setFullScreenWindow(null);
        }
        frame.setVisible(false);
        frame.dispose();
        frame = null;
    }

    public static GraphicsDevice[] listDisplays() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
    }

    public static String displayLabel(GraphicsDevice device, int index) {
        Rectangle b = device.getDefaultConfiguration().getBounds();
        String id = device.getIDstring();
        return String.format("Display %d — %s (%dx%d @ %d,%d)",
                index + 1, id, b.width, b.height, b.x, b.y);
    }

    private static final class PreviewPanel extends JPanel {
        private BufferedImage displayImage;

        void setDisplayImage(BufferedImage image) {
            this.displayImage = image;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (displayImage != null) {
                g.drawImage(displayImage, 0, 0, null);
            }
        }
    }
}
