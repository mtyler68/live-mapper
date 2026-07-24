package com.livemapper;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.GraphicsDevice;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.prefs.Preferences;

/**
 * Main window: open an image, adjust perspective handles, inspect/copy the
 * transformation matrix, and preview fullscreen on an attached display.
 */
public final class PerspectiveMapperApp extends JFrame {
    private static final String PREF_LAST_IMAGE_DIR = "lastImageDirectory";
    private static final String PREF_LAST_MATRIX_DIR = "lastMatrixDirectory";

    private final ImageCanvas canvas = new ImageCanvas();
    private final JTextArea matrixArea = new JTextArea(6, 36);
    private final JComboBox<DisplayItem> displayCombo = new JComboBox<>();
    private final JButton previewButton = iconButton(
            PerspectiveToolbarIcons.preview(), "Fullscreen Preview");
    private final JButton closePreviewButton = iconButton(
            PerspectiveToolbarIcons.closePreview(), "Close Preview");
    private final JButton copyButton = new JButton("Copy Matrix");
    private final JButton saveMatrixButton = new JButton("Save Matrix…");
    private final JButton loadMatrixButton = new JButton("Load Matrix…");
    private final JButton resetButton = iconButton(
            PerspectiveToolbarIcons.resetHandles(), "Reset Handles");
    private final JButton undoButton = iconButton(PerspectiveToolbarIcons.undo(), "Undo");
    private final JButton redoButton = iconButton(PerspectiveToolbarIcons.redo(), "Redo");
    private final JButton zoomInButton = iconButton(PerspectiveToolbarIcons.zoomIn(), "Zoom In");
    private final JButton zoomOutButton = iconButton(PerspectiveToolbarIcons.zoomOut(), "Zoom Out");
    private final JButton resetViewButton = iconButton(PerspectiveToolbarIcons.fitView(), "Fit View");
    private final JLabel zoomLabel = new JLabel("Zoom: 100%");
    private final JLabel statusLabel = new JLabel("Open an image to begin");
    private final FullscreenPreview preview = new FullscreenPreview();
    private HomographyMatrix currentMatrix = HomographyMatrix.identity();

    public PerspectiveMapperApp() {
        super("Live Mapper — Perspective Editor");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

        matrixArea.setEditable(false);
        matrixArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        matrixArea.setLineWrap(true);
        matrixArea.setWrapStyleWord(true);
        matrixArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        canvas.setMatrixListener(this::updateMatrixDisplay);
        canvas.setZoomListener(zoom -> zoomLabel.setText(
                String.format(java.util.Locale.US, "Zoom: %.0f%%", zoom * 100.0)));
        canvas.setHistoryListener(v -> updateUndoRedoButtons());

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 8));
        JButton openButton = iconButton(PerspectiveToolbarIcons.open(), "Open Image…");
        openButton.addActionListener(e -> openImage());
        resetButton.addActionListener(e -> canvas.resetHandles());
        resetButton.setEnabled(false);
        undoButton.addActionListener(e -> canvas.undo());
        redoButton.addActionListener(e -> canvas.redo());
        undoButton.setEnabled(false);
        redoButton.setEnabled(false);
        zoomInButton.addActionListener(e -> canvas.zoomIn());
        zoomOutButton.addActionListener(e -> canvas.zoomOut());
        resetViewButton.addActionListener(e -> canvas.resetView());
        zoomInButton.setEnabled(false);
        zoomOutButton.setEnabled(false);
        resetViewButton.setEnabled(false);
        toolbar.add(openButton);
        toolbar.add(undoButton);
        toolbar.add(redoButton);
        toolbar.add(resetButton);
        toolbar.add(Box.createHorizontalStrut(8));
        toolbar.add(zoomOutButton);
        toolbar.add(zoomInButton);
        toolbar.add(resetViewButton);
        toolbar.add(zoomLabel);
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

        JLabel orderLabel = new JLabel("<html>File/clipboard order (row-major):<br>M00, M01, M02, M10, M11, M12, M20, M21, M22</html>");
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
        side.add(Box.createVerticalStrut(6));

        saveMatrixButton.setAlignmentX(LEFT_ALIGNMENT);
        saveMatrixButton.addActionListener(e -> saveMatrix());
        saveMatrixButton.setEnabled(false);
        side.add(saveMatrixButton);
        side.add(Box.createVerticalStrut(6));

        loadMatrixButton.setAlignmentX(LEFT_ALIGNMENT);
        loadMatrixButton.addActionListener(e -> loadMatrix());
        loadMatrixButton.setEnabled(false);
        side.add(loadMatrixButton);
        side.add(Box.createVerticalGlue());

        JPanel root = new JPanel(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(canvas, BorderLayout.CENTER);
        root.add(side, BorderLayout.EAST);
        root.add(statusLabel, BorderLayout.SOUTH);
        setContentPane(root);

        javax.swing.KeyStroke undoKey = javax.swing.KeyStroke.getKeyStroke(
                java.awt.event.KeyEvent.VK_Z,
                Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        javax.swing.KeyStroke redoKey = javax.swing.KeyStroke.getKeyStroke(
                java.awt.event.KeyEvent.VK_Z,
                Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
                        | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
        root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(undoKey, "undo");
        root.getActionMap().put("undo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (canvas.canUndo()) {
                    canvas.undo();
                }
            }
        });
        root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(redoKey, "redo");
        root.getActionMap().put("redo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (canvas.canRedo()) {
                    canvas.redo();
                }
            }
        });

        refreshDisplays();
        updateMatrixDisplay(HomographyMatrix.identity());

        com.livemapper.WindowBoundsStore.install(this, "perspective-editor", new Dimension(960, 640));

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                preview.close();
            }
        });
    }

    private void updateUndoRedoButtons() {
        boolean hasImage = canvas.getSourceImage() != null;
        undoButton.setEnabled(hasImage && canvas.canUndo());
        redoButton.setEnabled(hasImage && canvas.canRedo());
    }

    private void refreshStatus() {
        BufferedImage image = canvas.getSourceImage();
        if (image == null) {
            statusLabel.setText("Open an image to begin");
            return;
        }
        statusLabel.setText(String.format(
                java.util.Locale.US, "%dx%d px", image.getWidth(), image.getHeight()));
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
        File lastDir = loadLastImageDirectory();
        if (lastDir != null) {
            chooser.setCurrentDirectory(lastDir);
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        saveLastImageDirectory(file.getParentFile());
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
            setTitle("Live Mapper — Perspective Editor — " + file.getName());
            refreshStatus();
            resetButton.setEnabled(true);
            updateUndoRedoButtons();
            zoomInButton.setEnabled(true);
            zoomOutButton.setEnabled(true);
            resetViewButton.setEnabled(true);
            previewButton.setEnabled(true);
            copyButton.setEnabled(true);
            saveMatrixButton.setEnabled(true);
            loadMatrixButton.setEnabled(true);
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

    private Preferences preferences() {
        return Preferences.userNodeForPackage(PerspectiveMapperApp.class);
    }

    private File loadLastImageDirectory() {
        String path = preferences().get(PREF_LAST_IMAGE_DIR, null);
        if (path == null || path.isBlank()) {
            return null;
        }
        File dir = new File(path);
        return dir.isDirectory() ? dir : null;
    }

    private void saveLastImageDirectory(File directory) {
        if (directory == null || !directory.isDirectory()) {
            return;
        }
        preferences().put(PREF_LAST_IMAGE_DIR, directory.getAbsolutePath());
    }

    private File loadLastMatrixDirectory() {
        String path = preferences().get(PREF_LAST_MATRIX_DIR, null);
        if (path == null || path.isBlank()) {
            return loadLastImageDirectory();
        }
        File dir = new File(path);
        return dir.isDirectory() ? dir : loadLastImageDirectory();
    }

    private void saveLastMatrixDirectory(File directory) {
        if (directory == null || !directory.isDirectory()) {
            return;
        }
        preferences().put(PREF_LAST_MATRIX_DIR, directory.getAbsolutePath());
    }

    private void updateMatrixDisplay(HomographyMatrix matrix) {
        currentMatrix = matrix;
        double[] m = matrix.columnMajor();
        StringBuilder grid = new StringBuilder();
        grid.append(String.format("┌ %12s  %12s  %12s ┐%n", fmt(m[0]), fmt(m[3]), fmt(m[6])));
        grid.append(String.format("│ %12s  %12s  %12s │%n", fmt(m[1]), fmt(m[4]), fmt(m[7])));
        grid.append(String.format("└ %12s  %12s  %12s ┘%n%n", fmt(m[2]), fmt(m[5]), fmt(m[8])));
        grid.append("CSV (M00,M01,M02,M10,M11,M12,M20,M21,M22):%n".replace("%n", System.lineSeparator()));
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

    private void saveMatrix() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save Transformation Matrix");
        chooser.setSelectedFile(new File("transform-matrix.csv"));
        chooser.setFileFilter(new FileNameExtensionFilter(
                "CSV / text files (*.csv, *.txt)", "csv", "txt"));
        File lastDir = loadLastMatrixDirectory();
        if (lastDir != null) {
            chooser.setCurrentDirectory(lastDir);
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File file = chooser.getSelectedFile();
        String name = file.getName();
        if (!name.contains(".")) {
            file = new File(file.getParentFile(), name + ".csv");
        }
        if (file.exists()) {
            int overwrite = JOptionPane.showConfirmDialog(this,
                    "Overwrite existing file?\n" + file.getAbsolutePath(),
                    "Save Matrix",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (overwrite != JOptionPane.YES_OPTION) {
                return;
            }
        }

        try {
            Files.writeString(file.toPath(), currentMatrix.toCsv() + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            saveLastMatrixDirectory(file.getParentFile());
            saveMatrixButton.setText("Saved!");
            javax.swing.Timer timer = new javax.swing.Timer(1200,
                    e -> saveMatrixButton.setText("Save Matrix…"));
            timer.setRepeats(false);
            timer.start();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Could not save matrix:\n" + ex.getMessage(),
                    "Save Matrix",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void loadMatrix() {
        if (canvas.getSourceImage() == null) {
            JOptionPane.showMessageDialog(this,
                    "Open an image before loading a matrix.",
                    "Load Matrix",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Load Transformation Matrix");
        chooser.setFileFilter(new FileNameExtensionFilter(
                "CSV / text files (*.csv, *.txt)", "csv", "txt"));
        File lastDir = loadLastMatrixDirectory();
        if (lastDir != null) {
            chooser.setCurrentDirectory(lastDir);
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File file = chooser.getSelectedFile();
        try {
            String csv = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            HomographyMatrix loaded = HomographyMatrix.fromCsv(csv);
            canvas.applyMatrix(loaded);
            saveLastMatrixDirectory(file.getParentFile());
            loadMatrixButton.setText("Loaded!");
            javax.swing.Timer timer = new javax.swing.Timer(1200,
                    e -> loadMatrixButton.setText("Load Matrix…"));
            timer.setRepeats(false);
            timer.start();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Could not load matrix:\n" + ex.getMessage(),
                    "Load Matrix",
                    JOptionPane.ERROR_MESSAGE);
        }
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

    private static JButton iconButton(Icon icon, String tooltip) {
        JButton button = new JButton(icon);
        button.setToolTipText(tooltip);
        button.setMargin(new Insets(4, 4, 4, 4));
        button.setFocusable(false);
        return button;
    }

    public static void main(String[] args) {
        LiveMapperApp.main(args);
    }
}
