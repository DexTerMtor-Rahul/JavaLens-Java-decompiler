package com.javalens.ui.shell;

import com.javalens.ui.Ui;
import com.javalens.ui.theme.Theme;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * 26 px status bar: breadcrumb on the left; on the right, segments separated by hairlines:
 * indexing progress, caret position (click: Go to Line), index size, engine (click: switch),
 * Java version and heap (click: Memory Report). Clickable segments highlight on hover.
 */
public final class StatusBar extends JPanel {
    private final JLabel crumb = label();
    private final JLabel indexing = label();
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JLabel percent = label();
    private final Segment caret = new Segment("Go to Line (Ctrl+G)");
    private final Segment size = new Segment(null);
    private final Segment engine = new Segment("Switch decompiler engine");
    private final Segment runtime = new Segment("Java runtime of JavaLens");
    private final Segment memory = new Segment("Heap in use; click for the Memory Report");
    private final JPanel indexingSegment;

    public StatusBar() {
        super(new BorderLayout());
        setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.topLine(), Ui.pad(0, 12, 0, 6)));
        setPreferredSize(new Dimension(100, 26));
        add(Ui.vcenter(crumb, java.awt.GridBagConstraints.WEST), BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        right.setOpaque(false);
        progress.setPreferredSize(new Dimension(110, 4));
        indexingSegment = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        indexingSegment.setOpaque(false);
        indexingSegment.add(indexing);
        indexingSegment.add(Ui.vcenter(progress, java.awt.GridBagConstraints.CENTER));
        indexingSegment.add(percent);
        right.add(Ui.vcenter(indexingSegment, java.awt.GridBagConstraints.EAST));
        for (Segment s : new Segment[]{caret, size, engine, runtime, memory}) {
            right.add(divider());
            right.add(s);
        }
        add(right, BorderLayout.EAST);
        runtime.label.setText("Java " + System.getProperty("java.specification.version"));
        caret.setVisible(false);
        setIndexing(null, 0);
        new Timer(2000, e -> updateMemory()).start();
        updateMemory();
    }

    private static JLabel label() {
        JLabel l = Ui.muted("");
        l.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
        return l;
    }

    private static JComponent divider() {
        JPanel d = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Theme.p().border());
                g.fillRect(0, 6, 1, getHeight() - 12);
            }
        };
        d.setOpaque(false);
        d.setPreferredSize(new Dimension(1, 25));
        return d;
    }

    public void setBreadcrumb(String s) {
        crumb.setText(s == null ? " " : s);
    }

    /** Shows progress for {@code archive}; null hides the indicator. */
    public void setIndexing(String archive, int pct) {
        boolean on = archive != null;
        indexingSegment.setVisible(on);
        if (on) {
            indexing.setText("Indexing " + archive);
            progress.setValue(pct);
            percent.setText(pct + "%");
        }
    }

    /** Caret position ({@code line} and {@code column} 1-based); line &lt; 1 hides the segment. */
    public void setCaret(int line, int column, int selectedChars, int selectedLines) {
        caret.setVisible(line > 0);
        if (line > 0) {
            String sel = selectedChars <= 0 ? ""
                    : " (" + selectedChars + " char" + (selectedChars == 1 ? "" : "s")
                    + (selectedLines > 0 ? ", " + selectedLines + " line break" + (selectedLines == 1 ? "" : "s") : "") + ")";
            caret.label.setText(line + ":" + column + sel);
        }
    }

    public void setIndexSize(int classes, long symbols) {
        size.label.setText(classes == 0 ? "" : String.format("%,d classes · %s symbols", classes, Ui.formatCount(symbols)));
        size.setVisible(classes != 0);
    }

    public void setEngine(String name) {
        engine.label.setText(name);
    }

    public void onCaretClick(Runnable r) {
        caret.action = r;
    }

    public void onEngineClick(Runnable r) {
        engine.action = r;
    }

    public void onMemoryClick(Runnable r) {
        memory.action = r;
    }

    /** The component of the engine segment, to anchor its popup menu. */
    public JComponent engineSegment() {
        return engine;
    }

    private void updateMemory() {
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) >> 20;
        long max = rt.maxMemory() >> 20;
        memory.label.setText(used + " MB");
        memory.setToolTipText("Heap: " + used + " MB of " + max + " MB. Click for the Memory Report.");
    }

    /** A status segment: muted text, highlighted on hover when it has an action. */
    private static final class Segment extends JPanel {
        final JLabel label = label();
        Runnable action;
        private boolean hover;

        Segment(String tooltip) {
            super(new java.awt.GridBagLayout());
            setOpaque(false);
            setBorder(Ui.pad(0, 8, 0, 8));
            add(label);
            setToolTipText(tooltip);
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = action != null;
                    setCursor(action != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (action != null) {
                        action.run();
                    }
                }
            };
            addMouseListener(ma);
            label.addMouseListener(ma);
        }

        @Override
        public void setToolTipText(String text) {
            super.setToolTipText(text);
            label.setToolTipText(text); // the mouse is usually over the label
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (hover) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.p().hover());
                g2.fillRoundRect(1, 3, getWidth() - 2, getHeight() - 6, Theme.RADIUS_ROW * 2, Theme.RADIUS_ROW * 2);
                g2.dispose();
            }
            super.paintComponent(g);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width, 25);
        }
    }
}
