package com.livemapper.mask;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.ChangeListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.prefs.Preferences;

/** Editor 1: load an image and author polygon masks (inside/outside). */
public final class MaskEditor extends JFrame {
    private static final String PREF_IMAGE_DIR = "mask.lastImageDir";
    private static final String PREF_MASK_DIR = "mask.lastMaskDir";
    private static final int MIN_PIXELS = 1;
    private static final int MAX_PIXELS = 32_000;

    private final MaskCanvas canvas = new MaskCanvas();
    private final JLabel statusLabel = new JLabel("Open an image to begin");
    private final JToggleButton keepInsideToggle = iconToggle(
            MaskToolbarIcons.keepInside(), "Keep Inside");
    private final JToggleButton removeInsideToggle = iconToggle(
            MaskToolbarIcons.removeInside(), "Remove Inside");
    private final JButton newPolyButton = iconButton(
            MaskToolbarIcons.newPolygon(), "New Polygon");
    private final JButton closePolyButton = iconButton(
            MaskToolbarIcons.closePolygon(), "Close Polygon");
    private final JButton deletePolyButton = iconButton(
            MaskToolbarIcons.deletePolygon(), "Delete Polygon");
    private final JButton saveMaskButton = new JButton("Save Mask…");
    private final JButton loadMaskButton = new JButton("Load Mask…");
    private final JButton generateMaskImageButton = new JButton("Generate Mask Image…");
    private final JButton applySaveButton = new JButton("Apply Mask & Save Image…");
    private final JSpinner widthSpinner = new JSpinner(
            new SpinnerNumberModel(1, MIN_PIXELS, MAX_PIXELS, 1));
    private final JSpinner heightSpinner = new JSpinner(
            new SpinnerNumberModel(1, MIN_PIXELS, MAX_PIXELS, 1));
    private final JButton applyResizeButton = new JButton("Apply Resize");
    private final JLabel aspectLabel = new JLabel("Aspect locked");
    private final JButton undoButton = iconButton(MaskToolbarIcons.undo(), "Undo");
    private final JButton redoButton = iconButton(MaskToolbarIcons.redo(), "Redo");
    private final JButton previewButton = iconButton(MaskToolbarIcons.preview(), "Preview Mask");
    private final JSlider zoomSlider = new JSlider(0, 1000, 500);
    private final JLabel zoomLabel = new JLabel("100%");

    private double aspectRatio = 1.0; // width / height
    private boolean syncingSpinners;
    private boolean syncingModeToggles;
    private boolean syncingZoomSlider;
    private MaskPreviewFrame previewFrame;

    public MaskEditor() {
        super("Live Mapper — Mask Editor");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(keepInsideToggle);
        modeGroup.add(removeInsideToggle);
        keepInsideToggle.setSelected(true);
        keepInsideToggle.addActionListener(e -> {
            if (!syncingModeToggles) {
                canvas.setSelectedMode(MaskPolygon.Mode.KEEP_INSIDE);
            }
        });
        removeInsideToggle.addActionListener(e -> {
            if (!syncingModeToggles) {
                canvas.setSelectedMode(MaskPolygon.Mode.REMOVE_INSIDE);
            }
        });

        widthSpinner.setEditor(new JSpinner.NumberEditor(widthSpinner, "#"));
        heightSpinner.setEditor(new JSpinner.NumberEditor(heightSpinner, "#"));
        Dimension spinnerSize = new Dimension(90, 28);
        widthSpinner.setPreferredSize(spinnerSize);
        heightSpinner.setPreferredSize(spinnerSize);

        ChangeListener widthListener = e -> onWidthChanged();
        ChangeListener heightListener = e -> onHeightChanged();
        widthSpinner.addChangeListener(widthListener);
        heightSpinner.addChangeListener(heightListener);
        applyResizeButton.addActionListener(e -> applyResize());
        undoButton.addActionListener(e -> {
            canvas.undo();
            syncSizeFieldsFromImage();
            refreshStatus();
        });
        redoButton.addActionListener(e -> {
            canvas.redo();
            syncSizeFieldsFromImage();
            refreshStatus();
        });
        previewButton.addActionListener(e -> openPreview());

        zoomSlider.setPreferredSize(new Dimension(140, 28));
        zoomSlider.setToolTipText("Zoom");
        zoomSlider.addChangeListener(e -> {
            if (syncingZoomSlider || canvas.getImage() == null) {
                return;
            }
            canvas.setViewScale(sliderToScale(zoomSlider.getValue()));
            updateZoomLabel(canvas.getViewScale());
        });
        canvas.setViewChangeListener(this::syncZoomSliderFromCanvas);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 8));
        JButton openButton = iconButton(MaskToolbarIcons.open(), "Open Image…");
        openButton.addActionListener(e -> openImage());
        newPolyButton.addActionListener(e -> canvas.startNewPolygon());
        closePolyButton.addActionListener(e -> canvas.closeActivePolygon());
        deletePolyButton.addActionListener(e -> canvas.deleteSelectedPolygon());
        JButton zoomOut = iconButton(MaskToolbarIcons.zoomOut(), "Zoom Out");
        JButton zoomIn = iconButton(MaskToolbarIcons.zoomIn(), "Zoom In");
        JButton fit = iconButton(MaskToolbarIcons.fitView(), "Fit View");
        zoomOut.addActionListener(e -> canvas.zoomOut());
        zoomIn.addActionListener(e -> canvas.zoomIn());
        fit.addActionListener(e -> canvas.resetView());
        toolbar.add(openButton);
        toolbar.add(undoButton);
        toolbar.add(redoButton);
        toolbar.add(newPolyButton);
        toolbar.add(closePolyButton);
        toolbar.add(deletePolyButton);
        toolbar.add(Box.createHorizontalStrut(6));
        toolbar.add(keepInsideToggle);
        toolbar.add(removeInsideToggle);
        toolbar.add(Box.createHorizontalStrut(6));
        toolbar.add(zoomOut);
        toolbar.add(zoomSlider);
        toolbar.add(zoomLabel);
        toolbar.add(zoomIn);
        toolbar.add(fit);
        toolbar.add(Box.createHorizontalStrut(6));
        toolbar.add(previewButton);

        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        side.setPreferredSize(new Dimension(280, 0));
        JLabel help = new JLabel("<html><b>Mask tools</b><br><br>"
                + "1. Open an image<br>"
                + "2. Optionally resize (aspect locked)<br>"
                + "3. New Polygon, then click to place vertices<br>"
                + "4. Click the start handle, double-click, or Close Polygon to finish<br>"
                + "5. Drag vertices to edit; right-click vertex/edge for mode &amp; delete<br>"
                + "6. Right-click a segment to add a point<br>"
                + "7. Keep Inside first, then Remove Inside punches holes<br>"
                + "8. Undo/Redo, Preview, Generate Mask Image, Apply &amp; Save"
                + "</html>");
        help.setAlignmentX(LEFT_ALIGNMENT);
        side.add(help);
        side.add(Box.createVerticalStrut(16));

        JLabel resizeTitle = new JLabel("Image size (px)");
        resizeTitle.setAlignmentX(LEFT_ALIGNMENT);
        side.add(resizeTitle);
        side.add(Box.createVerticalStrut(6));

        JPanel sizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        sizeRow.setAlignmentX(LEFT_ALIGNMENT);
        sizeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        sizeRow.add(new JLabel("W"));
        sizeRow.add(widthSpinner);
        sizeRow.add(new JLabel("H"));
        sizeRow.add(heightSpinner);
        side.add(sizeRow);
        aspectLabel.setAlignmentX(LEFT_ALIGNMENT);
        side.add(aspectLabel);
        side.add(Box.createVerticalStrut(6));
        applyResizeButton.setAlignmentX(LEFT_ALIGNMENT);
        side.add(applyResizeButton);
        side.add(Box.createVerticalStrut(16));

        saveMaskButton.setAlignmentX(LEFT_ALIGNMENT);
        loadMaskButton.setAlignmentX(LEFT_ALIGNMENT);
        generateMaskImageButton.setAlignmentX(LEFT_ALIGNMENT);
        applySaveButton.setAlignmentX(LEFT_ALIGNMENT);
        saveMaskButton.addActionListener(e -> saveMask());
        loadMaskButton.addActionListener(e -> loadMask());
        generateMaskImageButton.addActionListener(e -> generateMaskImage());
        applySaveButton.addActionListener(e -> applyAndSave());
        side.add(saveMaskButton);
        side.add(Box.createVerticalStrut(6));
        side.add(loadMaskButton);
        side.add(Box.createVerticalStrut(6));
        side.add(generateMaskImageButton);
        side.add(Box.createVerticalStrut(6));
        side.add(applySaveButton);
        side.add(Box.createVerticalGlue());

        canvas.setChangeListener(v -> {
            refreshStatus();
            if (previewFrame != null && previewFrame.isDisplayable()) {
                previewFrame.requestRefresh();
            }
        });

        JPanel root = new JPanel(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(canvas, BorderLayout.CENTER);
        root.add(side, BorderLayout.EAST);
        root.add(statusLabel, BorderLayout.SOUTH);

        javax.swing.KeyStroke undoKey = javax.swing.KeyStroke.getKeyStroke(
                java.awt.event.KeyEvent.VK_Z,
                java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        javax.swing.KeyStroke redoKey = javax.swing.KeyStroke.getKeyStroke(
                java.awt.event.KeyEvent.VK_Z,
                java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
                        | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
        root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(undoKey, "undo");
        root.getActionMap().put("undo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (canvas.canUndo()) {
                    canvas.undo();
                    syncSizeFieldsFromImage();
                    refreshStatus();
                }
            }
        });
        root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(redoKey, "redo");
        root.getActionMap().put("redo", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (canvas.canRedo()) {
                    canvas.redo();
                    syncSizeFieldsFromImage();
                    refreshStatus();
                }
            }
        });

        setContentPane(root);
        setImageToolsEnabled(false);
        com.livemapper.WindowBoundsStore.install(this, "mask-editor", new Dimension(1000, 700));
    }

    private void openPreview() {
        if (canvas.getImage() == null) {
            JOptionPane.showMessageDialog(this, "Open an image before previewing.",
                    "Preview Mask", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (previewFrame == null || !previewFrame.isDisplayable()) {
            previewFrame = new MaskPreviewFrame(canvas::getImage, canvas::getMask);
        }
        previewFrame.setVisible(true);
        previewFrame.toFront();
        previewFrame.requestRefresh();
    }

    private void setImageToolsEnabled(boolean enabled) {
        newPolyButton.setEnabled(enabled);
        closePolyButton.setEnabled(enabled);
        deletePolyButton.setEnabled(enabled);
        saveMaskButton.setEnabled(enabled);
        loadMaskButton.setEnabled(enabled);
        generateMaskImageButton.setEnabled(enabled);
        applySaveButton.setEnabled(enabled);
        keepInsideToggle.setEnabled(enabled);
        removeInsideToggle.setEnabled(enabled);
        widthSpinner.setEnabled(enabled);
        heightSpinner.setEnabled(enabled);
        applyResizeButton.setEnabled(enabled);
        undoButton.setEnabled(enabled && canvas.canUndo());
        redoButton.setEnabled(enabled && canvas.canRedo());
        previewButton.setEnabled(enabled);
        zoomSlider.setEnabled(enabled);
    }

    private void syncSizeFieldsFromImage() {
        BufferedImage image = canvas.getImage();
        if (image == null) {
            return;
        }
        syncingSpinners = true;
        try {
            int w = image.getWidth();
            int h = image.getHeight();
            aspectRatio = h <= 0 ? 1.0 : (double) w / h;
            widthSpinner.setValue(w);
            heightSpinner.setValue(h);
            aspectLabel.setText(String.format("Aspect locked (%.5g)", aspectRatio));
        } finally {
            syncingSpinners = false;
        }
    }

    private void onWidthChanged() {
        if (syncingSpinners || canvas.getImage() == null) {
            return;
        }
        int width = ((Number) widthSpinner.getValue()).intValue();
        int height = Math.max(MIN_PIXELS, (int) Math.round(width / aspectRatio));
        height = Math.min(MAX_PIXELS, height);
        syncingSpinners = true;
        try {
            heightSpinner.setValue(height);
        } finally {
            syncingSpinners = false;
        }
    }

    private void onHeightChanged() {
        if (syncingSpinners || canvas.getImage() == null) {
            return;
        }
        int height = ((Number) heightSpinner.getValue()).intValue();
        int width = Math.max(MIN_PIXELS, (int) Math.round(height * aspectRatio));
        width = Math.min(MAX_PIXELS, width);
        syncingSpinners = true;
        try {
            widthSpinner.setValue(width);
        } finally {
            syncingSpinners = false;
        }
    }

    private void applyResize() {
        if (canvas.getImage() == null) {
            return;
        }
        int width = ((Number) widthSpinner.getValue()).intValue();
        int height = ((Number) heightSpinner.getValue()).intValue();
        try {
            canvas.resizeImage(width, height);
            syncSizeFieldsFromImage();
            refreshStatus();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not resize image:\n" + ex.getMessage(),
                    "Resize Image", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void refreshStatus() {
        MaskPolygon selected = canvas.getSelectedPolygon();
        int count = canvas.getMask().getPolygons().size();
        if (canvas.getImage() == null) {
            statusLabel.setText("Open an image to begin");
            return;
        }
        BufferedImage image = canvas.getImage();
        String mode = selected == null ? "—" : selected.getMode().name();
        String state = selected == null ? "none"
                : (selected.isClosed() ? "closed" : "drawing (" + selected.size() + " pts)");
        statusLabel.setText(String.format(
                "%dx%d px | Polygons: %d | Selected: %s (%s) | Undo/Redo available in toolbar",
                image.getWidth(), image.getHeight(), count, mode, state));
        undoButton.setEnabled(canvas.canUndo());
        redoButton.setEnabled(canvas.canRedo());
        if (selected != null) {
            syncingModeToggles = true;
            try {
                if (selected.getMode() == MaskPolygon.Mode.KEEP_INSIDE) {
                    keepInsideToggle.setSelected(true);
                } else {
                    removeInsideToggle.setSelected(true);
                }
            } finally {
                syncingModeToggles = false;
            }
        }
    }

    private void syncZoomSliderFromCanvas() {
        if (canvas.getImage() == null) {
            return;
        }
        double scale = canvas.getViewScale();
        syncingZoomSlider = true;
        try {
            zoomSlider.setValue(scaleToSlider(scale));
            updateZoomLabel(scale);
        } finally {
            syncingZoomSlider = false;
        }
    }

    private void updateZoomLabel(double scale) {
        zoomLabel.setText(Math.round(scale * 100) + "%");
    }

    private int scaleToSlider(double scale) {
        double min = canvas.getMinViewScale();
        double max = canvas.getMaxViewScale();
        double t = Math.log(scale / min) / Math.log(max / min);
        return (int) Math.round(Math.max(0, Math.min(1000, t * 1000)));
    }

    private double sliderToScale(int sliderValue) {
        double min = canvas.getMinViewScale();
        double max = canvas.getMaxViewScale();
        double t = sliderValue / 1000.0;
        return min * Math.pow(max / min, t);
    }

    private static JButton iconButton(Icon icon, String tooltip) {
        JButton button = new JButton(icon);
        button.setToolTipText(tooltip);
        button.setMargin(new Insets(4, 4, 4, 4));
        button.setFocusable(false);
        return button;
    }

    private static JToggleButton iconToggle(Icon icon, String tooltip) {
        JToggleButton button = new JToggleButton(icon);
        button.setToolTipText(tooltip);
        button.setMargin(new Insets(4, 4, 4, 4));
        button.setFocusable(false);
        return button;
    }

    private Preferences prefs() {
        return Preferences.userNodeForPackage(MaskEditor.class);
    }

    private File lastDir(String key) {
        String path = prefs().get(key, null);
        if (path == null) {
            return null;
        }
        File dir = new File(path);
        return dir.isDirectory() ? dir : null;
    }

    private void rememberDir(String key, File dir) {
        if (dir != null && dir.isDirectory()) {
            prefs().put(key, dir.getAbsolutePath());
        }
    }

    private void openImage() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open Image");
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Image files", "png", "jpg", "jpeg", "gif", "bmp", "webp"));
        File last = lastDir(PREF_IMAGE_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                throw new IllegalArgumentException("Unsupported or unreadable image");
            }
            BufferedImage argb = new BufferedImage(image.getWidth(), image.getHeight(),
                    BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics g = argb.getGraphics();
            g.drawImage(image, 0, 0, null);
            g.dispose();
            canvas.setImage(argb);
            rememberDir(PREF_IMAGE_DIR, file.getParentFile());
            setTitle("Live Mapper — Mask Editor — " + file.getName());
            setImageToolsEnabled(true);
            syncSizeFieldsFromImage();
            javax.swing.SwingUtilities.invokeLater(this::syncZoomSliderFromCanvas);
            refreshStatus();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not open image:\n" + ex.getMessage(),
                    "Open Image", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveMask() {
        if (canvas.getImage() == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save Mask");
        chooser.setSelectedFile(new File("image-mask.mask"));
        chooser.setFileFilter(new FileNameExtensionFilter("Mask files (*.mask, *.txt)", "mask", "txt"));
        File last = lastDir(PREF_MASK_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        if (!file.getName().contains(".")) {
            file = new File(file.getParentFile(), file.getName() + ".mask");
        }
        try {
            canvas.getMask().save(file.toPath());
            rememberDir(PREF_MASK_DIR, file.getParentFile());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not save mask:\n" + ex.getMessage(),
                    "Save Mask", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void loadMask() {
        if (canvas.getImage() == null) {
            JOptionPane.showMessageDialog(this, "Open an image before loading a mask.",
                    "Load Mask", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Load Mask");
        chooser.setFileFilter(new FileNameExtensionFilter("Mask files (*.mask, *.txt)", "mask", "txt"));
        File last = lastDir(PREF_MASK_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        try {
            ImageMask loaded = ImageMask.load(file.toPath());
            canvas.setMask(loaded);
            rememberDir(PREF_MASK_DIR, file.getParentFile());
            refreshStatus();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not load mask:\n" + ex.getMessage(),
                    "Load Mask", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void generateMaskImage() {
        if (canvas.getImage() == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Generate Mask Image");
        chooser.setSelectedFile(new File("mask-image.png"));
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Image files (PNG, GIF, BMP)", "png", "gif", "bmp"));
        File last = lastDir(PREF_IMAGE_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        String name = file.getName().toLowerCase();
        if (!name.contains(".")) {
            file = new File(file.getParentFile(), file.getName() + ".png");
            name = file.getName().toLowerCase();
        }
        String format = name.endsWith(".gif") ? "gif" : name.endsWith(".bmp") ? "bmp" : "png";
        try {
            BufferedImage maskImage = canvas.getMask().toMaskImage();
            if (!ImageIO.write(maskImage, format, file)) {
                throw new IllegalStateException("No writer for format: " + format);
            }
            rememberDir(PREF_IMAGE_DIR, file.getParentFile());
            JOptionPane.showMessageDialog(this, "Saved mask image:\n" + file.getAbsolutePath(),
                    "Generate Mask Image", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not generate mask image:\n" + ex.getMessage(),
                    "Generate Mask Image", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void applyAndSave() {
        BufferedImage source = canvas.getImage();
        if (source == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save Masked Image");
        chooser.setSelectedFile(new File("masked-image.png"));
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Image files (PNG, GIF, BMP)", "png", "gif", "bmp"));
        File last = lastDir(PREF_IMAGE_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        String name = file.getName().toLowerCase();
        if (!name.contains(".")) {
            file = new File(file.getParentFile(), file.getName() + ".png");
            name = file.getName().toLowerCase();
        }
        String format = name.endsWith(".gif") ? "gif" : name.endsWith(".bmp") ? "bmp" : "png";
        try {
            BufferedImage masked = canvas.getMask().applyTo(source);
            if (!ImageIO.write(masked, format, file)) {
                throw new IllegalStateException("No writer for format: " + format);
            }
            rememberDir(PREF_IMAGE_DIR, file.getParentFile());
            JOptionPane.showMessageDialog(this, "Saved:\n" + file.getAbsolutePath(),
                    "Apply Mask", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not save masked image:\n" + ex.getMessage(),
                    "Apply Mask", JOptionPane.ERROR_MESSAGE);
        }
    }
}
