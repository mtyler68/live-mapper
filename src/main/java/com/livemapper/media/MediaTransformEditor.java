package com.livemapper.media;

import com.livemapper.transformer.ConsoleLog;
import com.livemapper.transformer.ImageTransformer;
import com.livemapper.transformer.MatrixCsv;
import com.livemapper.transformer.MediaFiles;
import com.livemapper.transformer.VideoTransformer;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.nio.file.Path;
import java.util.prefs.Preferences;

/**
 * Editor 3: open media + perspective CSV, transform with image-transformer logic,
 * write to a configurable output path (defaults to {@code *_transformed.*}).
 */
public final class MediaTransformEditor extends JFrame {
    private static final String PREF_MEDIA_DIR = "media.lastMediaDir";
    private static final String PREF_MATRIX_DIR = "media.lastMatrixDir";
    private static final String PREF_OUTPUT_DIR = "media.lastOutputDir";

    private final JTextField mediaField = new JTextField();
    private final JTextField matrixField = new JTextField();
    private final JTextField outputField = new JTextField();
    private final JTextArea logArea = new JTextArea(16, 60);
    private final JButton transformButton = new JButton("Transform & Save");
    private File mediaFile;
    private File matrixFile;

    public MediaTransformEditor() {
        super("Live Mapper — Media Transform Editor");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

        mediaField.setEditable(false);
        matrixField.setEditable(false);
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        form.add(row("Media (image or video):", mediaField, new JButton("Browse…"), e -> chooseMedia()));
        form.add(Box.createVerticalStrut(8));
        form.add(row("Matrix CSV:", matrixField, new JButton("Browse…"), e -> chooseMatrix()));
        form.add(Box.createVerticalStrut(8));
        form.add(row("Output:", outputField, new JButton("Browse…"), e -> chooseOutput()));
        form.add(Box.createVerticalStrut(12));

        JLabel help = new JLabel("<html>Uses the same transform engine as <b>image-transformer</b>. "
                + "Default output name is <code>name_transformed.ext</code> in the last output folder, "
                + "or next to the media file if none is remembered. "
                + "Videos: mp4 / m4v / mov → MP4. Matrix CSV is row-major "
                + "(M00,M01,M02,M10,M11,M12,M20,M21,M22) or 6 affine values.</html>");
        help.setAlignmentX(LEFT_ALIGNMENT);
        form.add(help);
        form.add(Box.createVerticalStrut(12));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.setAlignmentX(LEFT_ALIGNMENT);
        transformButton.addActionListener(e -> runTransform());
        transformButton.setEnabled(false);
        actions.add(transformButton);
        form.add(actions);
        form.add(Box.createVerticalStrut(12));

        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setAlignmentX(LEFT_ALIGNMENT);

        JPanel root = new JPanel(new BorderLayout());
        root.add(form, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        setContentPane(root);
        com.livemapper.WindowBoundsStore.install(this, "media-transform-editor", new Dimension(760, 520));
    }

    private JPanel row(String label, JTextField field, JButton button,
                       java.awt.event.ActionListener action) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        row.setAlignmentX(LEFT_ALIGNMENT);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(180, 28));
        row.add(l, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        button.addActionListener(action);
        row.add(button, BorderLayout.EAST);
        return row;
    }

    private Preferences prefs() {
        return Preferences.userNodeForPackage(MediaTransformEditor.class);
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

    private void chooseMedia() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open Media");
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Images & videos",
                "png", "jpg", "jpeg", "gif", "bmp", "webp", "tif", "tiff",
                "mp4", "m4v", "mov"));
        File last = lastDir(PREF_MEDIA_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        mediaFile = chooser.getSelectedFile();
        mediaField.setText(mediaFile.getAbsolutePath());
        rememberDir(PREF_MEDIA_DIR, mediaFile.getParentFile());
        updateDefaultOutputPath();
        updateTransformEnabled();
    }

    private void chooseOutput() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save Transformed Media");
        if (mediaFile != null) {
            Path suggested = defaultOutputPath(mediaFile.toPath());
            File parent = suggested.getParent() != null ? suggested.getParent().toFile() : null;
            if (parent != null && parent.isDirectory()) {
                chooser.setCurrentDirectory(parent);
            }
            chooser.setSelectedFile(suggested.toFile());
        } else {
            File last = lastDir(PREF_OUTPUT_DIR);
            if (last != null) {
                chooser.setCurrentDirectory(last);
            }
        }
        String current = outputField.getText().trim();
        if (!current.isEmpty()) {
            chooser.setSelectedFile(new File(current));
            File parent = chooser.getSelectedFile().getParentFile();
            if (parent != null && parent.isDirectory()) {
                chooser.setCurrentDirectory(parent);
            }
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File selected = chooser.getSelectedFile();
        outputField.setText(selected.getAbsolutePath());
        rememberDir(PREF_OUTPUT_DIR, selected.getParentFile());
        updateTransformEnabled();
    }

    private Path defaultOutputPath(Path inputPath) {
        File lastOutputDir = lastDir(PREF_OUTPUT_DIR);
        Path outputDir = lastOutputDir != null ? lastOutputDir.toPath() : null;
        return MediaFiles.defaultOutputPath(inputPath, outputDir);
    }

    private void updateDefaultOutputPath() {
        if (mediaFile == null) {
            outputField.setText("");
            return;
        }
        outputField.setText(defaultOutputPath(mediaFile.toPath()).toAbsolutePath().toString());
    }

    private void chooseMatrix() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open Transformation Matrix CSV");
        chooser.setFileFilter(new FileNameExtensionFilter("CSV / text", "csv", "txt"));
        File last = lastDir(PREF_MATRIX_DIR);
        if (last != null) {
            chooser.setCurrentDirectory(last);
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        matrixFile = chooser.getSelectedFile();
        matrixField.setText(matrixFile.getAbsolutePath());
        rememberDir(PREF_MATRIX_DIR, matrixFile.getParentFile());
        updateTransformEnabled();
    }

    private void updateTransformEnabled() {
        transformButton.setEnabled(mediaFile != null
                && matrixFile != null
                && !outputField.getText().trim().isEmpty());
    }

    private Path outputPathFromField() {
        String text = outputField.getText().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Choose an output path.");
        }
        return Path.of(text);
    }

    private void appendLog(String line) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(line);
            if (!line.endsWith("\n")) {
                logArea.append("\n");
            }
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private void runTransform() {
        if (mediaFile == null || matrixFile == null) {
            return;
        }
        final Path outputPath;
        try {
            outputPath = outputPathFromField();
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this,
                    ex.getMessage(),
                    "Transform",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        transformButton.setEnabled(false);
        logArea.setText("");
        Path mediaPath = mediaFile.toPath();
        Path matrixPath = matrixFile.toPath();

        SwingWorker<Path, String> worker = new SwingWorker<>() {
            @Override
            protected Path doInBackground() throws Exception {
                ConsoleLog.setEnabled(true);
                // Capture console progress into the UI log
                java.io.PrintStream originalErr = System.err;
                java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                System.setErr(new java.io.PrintStream(buffer, true, java.nio.charset.StandardCharsets.UTF_8));
                try {
                    double[] matrix = MatrixCsv.readFile(matrixPath);
                    publish("Matrix: " + java.util.Arrays.toString(matrix));
                    publish("Output: " + outputPath.toAbsolutePath());
                    Path output;
                    if (MediaFiles.isVideo(mediaPath)) {
                        publish("Transforming video…");
                        output = VideoTransformer.transform(
                                mediaPath,
                                matrix,
                                ImageTransformer.DEFAULT_TILE_SIZE,
                                ImageTransformer.DEFAULT_MAX_OUTPUT_PIXELS,
                                outputPath);
                    } else {
                        publish("Transforming image…");
                        output = ImageTransformer.transform(mediaPath, matrix, outputPath);
                    }
                    publish(buffer.toString(java.nio.charset.StandardCharsets.UTF_8).trim());
                    return output;
                } finally {
                    System.setErr(originalErr);
                }
            }

            @Override
            protected void process(java.util.List<String> chunks) {
                for (String chunk : chunks) {
                    if (chunk != null && !chunk.isBlank()) {
                        appendLog(chunk);
                    }
                }
            }

            @Override
            protected void done() {
                transformButton.setEnabled(true);
                try {
                    Path output = get();
                    rememberDir(PREF_OUTPUT_DIR, output.toFile().getParentFile());
                    appendLog("Saved: " + output.toAbsolutePath());
                    JOptionPane.showMessageDialog(MediaTransformEditor.this,
                            "Transformed media saved to:\n" + output.toAbsolutePath(),
                            "Transform Complete",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    appendLog("Error: " + cause.getMessage());
                    JOptionPane.showMessageDialog(MediaTransformEditor.this,
                            "Transform failed:\n" + cause.getMessage(),
                            "Transform",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
    }
}
