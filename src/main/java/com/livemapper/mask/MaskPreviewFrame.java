package com.livemapper.mask;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.function.Supplier;

/** Live preview of the source image with the current mask applied (checkerboard behind transparency). */
public final class MaskPreviewFrame extends JFrame {
    private final PreviewPanel panel = new PreviewPanel();
    private final Supplier<BufferedImage> imageSupplier;
    private final Supplier<ImageMask> maskSupplier;
    private final Timer refreshTimer;
    private BufferedImage cachedPreview;
    private int requestId;

    public MaskPreviewFrame(Supplier<BufferedImage> imageSupplier, Supplier<ImageMask> maskSupplier) {
        super("Mask Preview");
        this.imageSupplier = imageSupplier;
        this.maskSupplier = maskSupplier;
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setContentPane(panel);
        com.livemapper.WindowBoundsStore.install(this, "mask-preview", new Dimension(480, 360));

        refreshTimer = new Timer(120, e -> rebuildPreview());
        refreshTimer.setRepeats(false);
    }

    public void requestRefresh() {
        if (!isDisplayable()) {
            return;
        }
        refreshTimer.restart();
    }

    private void rebuildPreview() {
        BufferedImage source = imageSupplier.get();
        ImageMask mask = maskSupplier.get();
        if (source == null || mask == null) {
            cachedPreview = null;
            panel.repaint();
            return;
        }
        int id = ++requestId;
        BufferedImage sourceCopy = source;
        ImageMask maskCopy = mask.copy();
        // Apply off EDT for large images
        new Thread(() -> {
            BufferedImage applied = maskCopy.applyTo(sourceCopy);
            SwingUtilities.invokeLater(() -> {
                if (id != requestId || !isDisplayable()) {
                    return;
                }
                cachedPreview = applied;
                panel.repaint();
            });
        }, "mask-preview").start();
    }

    private final class PreviewPanel extends JPanel {
        PreviewPanel() {
            setPreferredSize(new Dimension(640, 480));
            setBackground(new Color(36, 36, 40));
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                if (cachedPreview == null) {
                    g2.setColor(new Color(180, 180, 185));
                    String msg = "No preview yet";
                    int tw = g2.getFontMetrics().stringWidth(msg);
                    g2.drawString(msg, (getWidth() - tw) / 2, getHeight() / 2);
                    return;
                }
                int iw = cachedPreview.getWidth();
                int ih = cachedPreview.getHeight();
                double scale = Math.min((getWidth() - 24.0) / iw, (getHeight() - 24.0) / ih);
                scale = Math.max(0.05, scale);
                int dw = Math.max(1, (int) Math.round(iw * scale));
                int dh = Math.max(1, (int) Math.round(ih * scale));
                int dx = (getWidth() - dw) / 2;
                int dy = (getHeight() - dh) / 2;
                drawCheckerboard(g2, dx, dy, dw, dh);
                g2.drawImage(cachedPreview, dx, dy, dw, dh, null);
            } finally {
                g2.dispose();
            }
        }

        private void drawCheckerboard(Graphics2D g2, int x, int y, int w, int h) {
            final int cell = 12;
            Color a = new Color(210, 210, 210);
            Color b = new Color(170, 170, 170);
            for (int py = 0; py < h; py += cell) {
                for (int px = 0; px < w; px += cell) {
                    boolean dark = ((px / cell) + (py / cell)) % 2 == 0;
                    g2.setColor(dark ? a : b);
                    g2.fillRect(x + px, y + py, Math.min(cell, w - px), Math.min(cell, h - py));
                }
            }
        }
    }
}
