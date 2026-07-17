package com.livemapper;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsDevice;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Main window: open an image, adjust perspective handles, inspect/copy the
 * transformation matrix, and preview fullscreen on an attached display.
 */
public final class PerspectiveMapperApp extends JFrame {
    private final ImageCanvas canvas = new ImageCanvas();
    private final JTextArea matrixArea = new JTextArea(6, 36);
    private final JComboBox<DisplayItem> displayCombo = new JComboBox<>();
    private final JButton previewButton = new JButton("Fullscreen Preview");
    private final JButton closePreviewButton = new JButton("Close Preview");
    private final JButton copyButton = new JButton("Copy Matrix");
    private final JButton resetButton = new JButton("Reset Handles");
    private final FullscreenPreview preview = new FullscreenPreview();
    private HomographyMatrix currentMatrix = HomographyMatrix.identity();

    public PerspectiveMapperApp() {
        super("Live Mapper — Perspective Transform");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(960, 640));

        matrixArea.setEditable(false);
        matrixArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        matrixArea.setLineWrap(true);
        matrixArea.setWrapStyleWord(true);
        matrixArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        canvas.setMatrixListener(this::updateMatrixDisplay);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        JButton openButton = new JButton("Open Image…");
        openButton.addActionListener(e -> openImage());
        resetButton.addActionListener(e -> canvas.resetHandles());
        resetButton.setEnabled(false);
        toolbar.add(openButton);
        toolbar.add(resetButton);
        toolbar.add(Box.createHorizontalStrut(12));
        toolbar.add(new JLabel("Display:"));
        toolbar.add(displayCombo);
        previewButton.addActionListener(e -> startPreview());
        closePreviewButton.addActionListener(e -> stopPreview());
        previewButton.setEnabled(false);
        closePreviewButton.setEnabled(false);
        toolbar.add(previewButton);
        toolbar.add(closePreviewButton);

        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        side.setPreferredSize(new Dimension(320, 0));

        JLabel matrixLabel = new JLabel("Transformation Matrix");
        matrixLabel.setAlignmentX(LEFT_ALIGNMENT);
        side.add(matrixLabel);
        side.add(Box.createVerticalStrut(4));

        JLabel orderLabel = new JLabel("<html>Column-major order:<br>M00, M10, M20, M01, M11, M21, M02, M12, M22</html>");
        orderLabel.setAlignmentX(LEFT_ALIGNMENT);
        side.add(orderLabel);
        side.add(Box.createVerticalStrut(8));

        JScrollPane scroll = new JScrollPane(matrixArea);
        scroll.setAlignmentX(LEFT_ALIGNMENT);
        scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 160));
        side.add(scroll);
        side.add(Box.createVerticalStrut(8));

        copyButton.setAlignmentX(LEFT_ALIGNMENT);
        copyButton.addActionListener(e -> copyMatrix());
        copyButton.setEnabled(false);
        side.add(copyButton);
        side.add(Box.createVerticalGlue());

        JPanel root = new JPanel(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(canvas, BorderLayout.CENTER);
        root.add(side, BorderLayout.EAST);
        setContentPane(root);

        refreshDisplays();
        updateMatrixDisplay(HomographyMatrix.identity());

        pack();
        setLocationRelativeTo(null);

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                preview.close();
            }
        });
    }

    private void refreshDisplays() {
        displayCombo.removeAllItems();
        GraphicsDevice[] devices = FullscreenPreview.listDisplays();
        for (int i = 0; i < devices.length; i++) {
            displayCombo.addItem(new DisplayItem(devices[i], FullscreenPreview.displayLabel(devices[i], i)));
        }
        if (devices.length > 0) {
            displayCombo.setSelectedIndex(0);
        }
    }

    private void openImage() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open Image");
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Image files (PNG, JPEG, GIF, BMP, WebP)",
                "png", "jpg", "jpeg", "gif", "bmp", "webp"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                throw new IllegalArgumentException("Unsupported or unreadable image format");
            }
            // Normalize to ARGB for consistent warping
            BufferedImage argb = new BufferedImage(image.getWidth(), image.getHeight(),
                    BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics g = argb.getGraphics();
            g.drawImage(image, 0, 0, null);
            g.dispose();

            canvas.setSourceImage(argb);
            setTitle("Live Mapper — " + file.getName());
            resetButton.setEnabled(true);
            previewButton.setEnabled(true);
            copyButton.setEnabled(true);
            refreshDisplays();
            if (preview.isShowing()) {
                DisplayItem item = (DisplayItem) displayCombo.getSelectedItem();
                if (item != null) {
                    preview.show(item.device(), argb, canvas.getMatrix());
                    closePreviewButton.setEnabled(true);
                }
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Could not open image:\n" + ex.getMessage(),
                    "Open Image",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateMatrixDisplay(HomographyMatrix matrix) {
        currentMatrix = matrix;
        double[] m = matrix.columnMajor();
        StringBuilder grid = new StringBuilder();
        grid.append(String.format("┌ %12s  %12s  %12s ┐%n", fmt(m[0]), fmt(m[3]), fmt(m[6])));
        grid.append(String.format("│ %12s  %12s  %12s │%n", fmt(m[1]), fmt(m[4]), fmt(m[7])));
        grid.append(String.format("└ %12s  %12s  %12s ┘%n%n", fmt(m[2]), fmt(m[5]), fmt(m[8])));
        grid.append("CSV (M00,M10,M20,M01,M11,M21,M02,M12,M22):%n".replace("%n", System.lineSeparator()));
        grid.append(matrix.toCsv());
        matrixArea.setText(grid.toString());

        if (preview.isShowing()) {
            preview.update(matrix);
            closePreviewButton.setEnabled(true);
        }
    }

    private static String fmt(double v) {
        return String.format(java.util.Locale.US, "%.6f", v);
    }

    private void copyMatrix() {
        String csv = currentMatrix.toCsv();
        Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(csv), null);
        copyButton.setText("Copied!");
        javax.swing.Timer timer = new javax.swing.Timer(1200, e -> copyButton.setText("Copy Matrix"));
        timer.setRepeats(false);
        timer.start();
    }

    private void startPreview() {
        BufferedImage source = canvas.getSourceImage();
        DisplayItem item = (DisplayItem) displayCombo.getSelectedItem();
        if (source == null || item == null) {
            return;
        }
        preview.show(item.device(), source, currentMatrix);
        closePreviewButton.setEnabled(true);
    }

    private void stopPreview() {
        preview.close();
        closePreviewButton.setEnabled(false);
    }

    private record DisplayItem(GraphicsDevice device, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // Keep default L&F
            }
            PerspectiveMapperApp app = new PerspectiveMapperApp();
            app.setVisible(true);
        });
    }
}
