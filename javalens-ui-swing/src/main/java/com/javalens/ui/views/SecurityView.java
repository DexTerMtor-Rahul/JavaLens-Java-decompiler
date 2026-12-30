package com.javalens.ui.views;

import com.javalens.core.InstructionSearch;
import com.javalens.core.TaskScheduler;
import com.javalens.index.Signatures;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.common.search.SecurityRules;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;

/**
 * Suspicious-code scanner: instruction-level rules for process execution, reflection, class
 * loading, sockets, crypto and deserialisation. Results group by rule.
 */
public final class SecurityView extends JPanel {
    private final App app;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    private final JTree tree = new JTree(model);
    private final JCheckBox libs = new JCheckBox("Include libraries");
    private final JLabel status = Ui.muted("Scan the workspace for risky API calls.");

    record Rule(String name, int count) {
    }

    public SecurityView(App app) {
        super(new BorderLayout());
        this.app = app;
        JButton scan = Ui.textButton("Scan", Icons.get("scan", Icons.Tone.ACTIVE), this::scan);
        scan.setHorizontalTextPosition(javax.swing.SwingConstants.TRAILING);
        libs.setFocusable(false);
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        top.setBorder(Ui.pad(0, 8, 0, 8));
        top.add(scan);
        top.add(libs);
        add(top, BorderLayout.NORTH);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(Theme.ROW_HEIGHT);
        tree.setCellRenderer(new Renderer());
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    TreePath p = tree.getPathForLocation(e.getX(), e.getY());
                    if (p != null && ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject() instanceof InstructionSearch.Hit h) {
                        openHit(h);
                    }
                }
            }
        });
        com.javalens.ui.util.ContextMenus.install(tree, () -> {
            TreePath p = tree.getSelectionPath();
            if (p == null || !(((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject() instanceof InstructionSearch.Hit h)) {
                return null;
            }
            javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
            m.add(com.javalens.ui.util.ContextMenus.item("Open", () -> openHit(h)));
            m.add(com.javalens.ui.util.ContextMenus.item("Copy", () -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(com.javalens.index.Signatures.javaName(h.owner()) + "."
                            + h.method() + "  " + h.insn()), null)));
            return m;
        });
        JScrollPane sp = new JScrollPane(tree);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        status.setBorder(Ui.pad(6, 12, 6, 12));
        add(status, BorderLayout.SOUTH);
    }

    private void openHit(InstructionSearch.Hit h) {
        String outer = h.owner().contains("$") ? h.owner().substring(0, h.owner().indexOf('$')) : h.owner();
        app.openClassAtOriginalLine(outer, h.archive().archive(), h.line());
    }

    private void scan() {
        status.setText("Scanning…");
        boolean withLibs = libs.isSelected();
        long t0 = System.nanoTime();
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> InstructionSearch.scanRules(
                        app.lens().workspace().index().archives(), SecurityRules.ALL, withLibs, SecurityRules.LIMIT, () -> false))
                .whenComplete((res, err) -> SwingUtilities.invokeLater(() -> {
                    if (err != null) {
                        status.setText("Scan failed: " + err.getMessage());
                        return;
                    }
                    root.removeAllChildren();
                    int total = 0;
                    for (Map.Entry<String, List<InstructionSearch.Hit>> e : res.entrySet()) {
                        if (e.getValue().isEmpty()) {
                            continue;
                        }
                        DefaultMutableTreeNode rn = new DefaultMutableTreeNode(new Rule(e.getKey(), e.getValue().size()));
                        e.getValue().forEach(h -> rn.add(new DefaultMutableTreeNode(h, false)));
                        root.add(rn);
                        total += e.getValue().size();
                    }
                    model.reload();
                    status.setText(total + " findings in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
                }));
    }

    private static final class Renderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean exp, boolean leaf, int row,
                                                      boolean focus) {
            super.getTreeCellRendererComponent(t, value, sel, exp, leaf, row, false);
            Object u = ((DefaultMutableTreeNode) value).getUserObject();
            setFont(Theme.uiFont(Font.PLAIN, 13));
            setForeground(Theme.p().text());
            String muted = Ui.hex(sel ? Theme.p().textMutedOnSelection() : Theme.p().textMuted());
            if (u instanceof Rule r) {
                setIcon(Icons.get("shield-alert", Icons.Tone.WARN));
                setText("<html>" + Ui.html(r.name()) + " &nbsp;<font color='" + muted + "'>" + r.count() + "</font></html>");
            } else if (u instanceof InstructionSearch.Hit h) {
                setIcon(null);
                setText("<html>" + Ui.html(Signatures.simpleTypeName(h.owner()) + "." + h.method()) + " &nbsp;<font color='"
                        + muted + "'>line " + h.line() + " · " + Ui.html(h.archive().name()) + "</font></html>");
            }
            return this;
        }
    }
}
