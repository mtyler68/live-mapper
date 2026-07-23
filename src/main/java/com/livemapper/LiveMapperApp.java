package com.livemapper;

import com.livemapper.mask.MaskEditor;
import com.livemapper.media.MediaTransformEditor;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;

/**
 * Launcher for Live Mapper's three editor windows:
 * <ol>
 *   <li>Mask Editor</li>
 *   <li>Perspective Editor</li>
 *   <li>Media Transform Editor</li>
 * </ol>
 */
public final class LiveMapperApp extends JFrame {
    private static final int BUTTON_WIDTH = 380;
    private static final int BUTTON_HEIGHT = 68;

    public LiveMapperApp() {
        super("Live Mapper");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(BorderFactory.createEmptyBorder(28, 32, 28, 32));

        JLabel title = new JLabel("Live Mapper");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 28f));
        title.setAlignmentX(CENTER_ALIGNMENT);

        JLabel subtitle = new JLabel("Choose an editor");
        subtitle.setAlignmentX(CENTER_ALIGNMENT);

        root.add(Box.createVerticalGlue());
        root.add(title);
        root.add(Box.createVerticalStrut(8));
        root.add(subtitle);
        root.add(Box.createVerticalStrut(28));
        root.add(editorButton("1. Mask Editor",
                "Load an image and create editable polygon masks",
                () -> new MaskEditor().setVisible(true)));
        root.add(Box.createVerticalStrut(12));
        root.add(editorButton("2. Perspective Editor",
                "Interactive perspective transform with fullscreen preview",
                () -> new PerspectiveMapperApp().setVisible(true)));
        root.add(Box.createVerticalStrut(12));
        root.add(editorButton("3. Media Transform Editor",
                "Apply a CSV matrix to images or video (image-transformer engine)",
                () -> new MediaTransformEditor().setVisible(true)));
        root.add(Box.createVerticalGlue());

        setContentPane(root);
        pack();
        Dimension needed = getPreferredSize();
        Dimension minimum = new Dimension(
                Math.max(needed.width, BUTTON_WIDTH + 80),
                Math.max(needed.height, 460));
        WindowBoundsStore.install(this, "launcher", minimum);
    }

    private JButton editorButton(String title, String description, Runnable action) {
        JButton button = new JButton("<html><div style='text-align:left'><b>" + title + "</b><br>"
                + "<span style='font-weight:normal;color:gray'>" + description + "</span></div></html>");
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setAlignmentX(CENTER_ALIGNMENT);
        Dimension size = new Dimension(BUTTON_WIDTH, BUTTON_HEIGHT);
        button.setPreferredSize(size);
        button.setMinimumSize(size);
        button.setMaximumSize(size);
        button.setMargin(new Insets(10, 14, 10, 14));
        button.addActionListener(e -> action.run());
        return button;
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // Keep default L&F
            }
            new LiveMapperApp().setVisible(true);
        });
    }
}
