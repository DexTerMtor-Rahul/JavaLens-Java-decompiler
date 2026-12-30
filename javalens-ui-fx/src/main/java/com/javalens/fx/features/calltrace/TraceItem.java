package com.javalens.fx.features.calltrace;

import com.javalens.ui.common.calltrace.CallTrace.Chain;
import com.javalens.ui.common.calltrace.CallTrace.Next;
import com.javalens.ui.common.hierarchy.Hierarchy;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;
import javafx.scene.control.TreeItem;

import java.util.List;
import java.util.function.Consumer;

/** A row of a trace. What is below it can be asked for when it is unfolded for the first time. */
final class TraceItem extends TreeItem<TraceItem.Row> {
    sealed interface Row {
    }

    /** @param others how many other ways lead on from here */
    record StepRow(Chain chain, int at, int others) implements Row {
    }

    /** Another way that leaves the step above. */
    record WayRow(Chain chain) implements Row {
    }

    /** The title over what comes after the target. */
    record NextRow(Next next) implements Row {
    }

    /** A call after the target. */
    record CallRow(Hierarchy from, Node node) implements Row {
    }

    /** @param more brings the rest when it is opened */
    record NoteRow(String text, boolean more) implements Row {
    }

    private Consumer<TraceItem> read;
    private Runnable more;
    /** How many rows are shown at most; the user can ask for more. */
    int most;

    /** A row that has nothing below it yet, or never. */
    TraceItem(Row row) {
        super(row);
    }

    TraceItem(Row row, int most, Consumer<TraceItem> read) {
        super(row);
        this.read = read;
        this.most = most;
        expandedProperty().addListener((o, was, now) -> {
            if (now && getChildren().isEmpty()) {
                again();
            }
        });
    }

    void again() {
        getChildren().setAll(List.of(new TraceItem(new NoteRow("Loading…", false))));
        read.accept(this);
    }

    /** What brings the rest of the rows below this one. */
    void mores(Runnable r) {
        more = r;
    }

    void more() {
        more.run();
    }

    @Override
    public boolean isLeaf() {
        return read == null && super.isLeaf();
    }
}
