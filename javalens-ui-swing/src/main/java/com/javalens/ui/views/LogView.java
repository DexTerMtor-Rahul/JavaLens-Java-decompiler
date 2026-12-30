package com.javalens.ui.views;

import com.javalens.core.StackTraces;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.theme.Theme;

import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.event.HyperlinkEvent;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Application log and pasted stack traces. Frames like {@code at a.b.C.m(C.java:42)} become
 * links that open the class at that line, mapped through the decompiler's line map.
 */
public final class LogView extends JPanel {
    private static final int MAX_BLOCKS = 400;
    private final App app;
    private final JEditorPane pane = new JEditorPane("text/html", "");
    private final List<String> blocks = new ArrayList<>();
    private final List<StackTraces.Frame> frames = new ArrayList<>();

    public LogView(App app) {
        super(new BorderLayout());
        this.app = app;
        pane.setEditable(false);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        pane.setFont(Theme.codeFont());
        pane.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription().startsWith("frame:")) {
                int i = Integer.parseInt(e.getDescription().substring(6));
                StackTraces.Frame f = frames.get(i);
                app.openClassAtOriginalLine(f.outerInternalName(), null, f.line());
            }
        });
        JScrollPane sp = new JScrollPane(pane);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        bar.setBorder(com.javalens.ui.Ui.pad(0, 8, 0, 8));
        JButton paste = com.javalens.ui.Ui.textButton("Paste stack trace", com.javalens.ui.icons.Icons.get("paste"),
                this::pasteFromClipboard);
        paste.setHorizontalTextPosition(javax.swing.SwingConstants.TRAILING);
        JButton clear = com.javalens.ui.Ui.textButton("Clear", com.javalens.ui.icons.Icons.get("trash"), () -> {
            blocks.clear();
            frames.clear();
            render();
        });
        clear.setHorizontalTextPosition(javax.swing.SwingConstants.TRAILING);
        bar.add(paste);
        bar.add(clear);
        add(bar, BorderLayout.NORTH);
        Theme.bind(this, this::render); // theme and editor font
    }

    public void pasteFromClipboard() {
        try {
            String s = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (s != null && !s.isBlank()) {
                append(s, true);
            }
        } catch (Exception e) {
            append("Clipboard has no text: " + e.getMessage(), false);
        }
    }

    /** Adds text; stack frames become links when {@code trace} is true or frames are found. */
    public void append(String text, boolean trace) {
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        List<StackTraces.Frame> fs = StackTraces.parse(text);
        StringBuilder html = new StringBuilder();
        html.append("<div style='margin-bottom:6px'><span style='color:").append(Ui.hex(Theme.p().textFaint()))
                .append("'>").append(time).append("</span> ");
        int pos = 0;
        for (StackTraces.Frame f : fs) {
            html.append(esc(text.substring(pos, f.start())));
            int idx = frames.size();
            frames.add(f);
            html.append("<a href='frame:").append(idx).append("'>").append(esc(text.substring(f.start(), f.end())))
                    .append("</a>");
            pos = f.end();
        }
        html.append(esc(text.substring(pos))).append("</div>");
        blocks.add(html.toString());
        while (blocks.size() > MAX_BLOCKS) {
            blocks.remove(0);
        }
        render();
    }

    private static String esc(String s) {
        return Ui.html(s).replace("\n", "<br>").replace("\t", "&nbsp;&nbsp;&nbsp;&nbsp;").replace("  ", "&nbsp; ");
    }

    private void render() {
        String body = String.join("", blocks);
        String css = "body{font-family:'" + Theme.codeFont().getFamily() + "';font-size:" + (Theme.editorFontSize() - 1)
                + "pt;color:" + Ui.hex(Theme.p().text()) + ";background:" + Ui.hex(Theme.p().panelBg())
                + ";margin:8px 12px}a{color:" + Ui.hex(Theme.p().link()) + "}";
        pane.setText("<html><head><style>" + css + "</style></head><body>" + body + "</body></html>");
        pane.setBackground(Theme.p().panelBg());
        pane.setCaretPosition(pane.getDocument().getLength());
    }
}
