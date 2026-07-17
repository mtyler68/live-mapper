package com.livemapper;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fullscreen black-background preview of a warped image on a chosen display.
 * Updates live as the transformation matrix changes.
 */
public final class FullscreenPreview {
    private JFrame frame;
    private PreviewPanel panel;
    private BufferedImage sourceImage;
    private BufferedImage scaledSource;
    private double sourceScale = 1.0;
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
        prepareScaledSource();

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
        if (!isShowing() || matrix == null || scaledSource == null) {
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
        BufferedImage src = scaledSource;
        double scale = sourceScale;
        int outW = screenWidth;
        int outH = screenHeight;

        warpExecutor.execute(() -> {
            BufferedImage displayImage = null;
            try {
                HomographyMatrix scaledMatrix = scaleHomography(matrix, scale);
                BufferedImage warped = PerspectiveWarper.warpToBounds(src, scaledMatrix).image();
                displayImage = PerspectiveWarper.fitOnBlack(warped, outW, outH);
            } catch (RuntimeException ignored) {
                // Degenerate handle configuration — keep previous frame
            }

            BufferedImage result = displayImage;
            SwingUtilities.invokeLater(() -> {
                warpInFlight = false;
                if (generation == warpGeneration.get() && result != null && panel != null) {
                    panel.setDisplayImage(result);
                }
                // Process any matrix queued while this warp was running
                if (pendingMatrix.get() != null) {
                    scheduleWarp();
                }
            });
        });
    }

    private void prepareScaledSource() {
        int srcW = sourceImage.getWidth();
        int srcH = sourceImage.getHeight();
        // Cap interactive warp resolution near the display size for live responsiveness
        double fit = Math.min((double) screenWidth / srcW, (double) screenHeight / srcH);
        // Prefer native pixels when the image already fits; otherwise downscale to screen
        double scale = Math.min(1.0, fit);
        // Extra downscale for very large screens / images to keep drag smooth
        int maxEdge = Math.max((int) Math.round(srcW * scale), (int) Math.round(srcH * scale));
        int interactiveCap = Math.max(screenWidth, screenHeight);
        if (maxEdge > interactiveCap) {
            scale *= (double) interactiveCap / maxEdge;
        }

        if (scale >= 0.999) {
            scaledSource = sourceImage;
            sourceScale = 1.0;
            return;
        }

        int nw = Math.max(1, (int) Math.round(srcW * scale));
        int nh = Math.max(1, (int) Math.round(srcH * scale));
        BufferedImage scaled = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(sourceImage, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        scaledSource = scaled;
        sourceScale = scale;
    }

    /** Maps a full-resolution homography into the coordinate space of a scaled image. */
    private static HomographyMatrix scaleHomography(HomographyMatrix h, double s) {
        if (Math.abs(s - 1.0) < 1e-9) {
            return h;
        }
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

    public void close() {
        warpGeneration.incrementAndGet();
        pendingMatrix.set(null);
        warpInFlight = false;
        closeFrameOnly();
        sourceImage = null;
        scaledSource = null;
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
