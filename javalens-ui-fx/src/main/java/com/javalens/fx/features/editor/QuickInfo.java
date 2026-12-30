package com.javalens.fx.features.editor;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.InfoCard;
import com.javalens.fx.components.Popups;
import com.javalens.fx.components.code.CodeView;
import com.javalens.ui.common.platform.Messages;
import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.IntFunction;

/** The card with facts about the name under the resting pointer, or at the caret when a key asks for it. */
final class QuickInfo {
    /** Time to move the pointer from the word to the card. */
    private static final int LEAVE_MS = 250;

    /** Something to do from the card. */
    record Action(String label, Runnable run) {
    }

    /**
     * What the card says.
     *
     * @param start first character it is about
     * @param slow  one more fact that takes longer, or null
     * @param meanwhile what stands there until then
     */
    record Card(int start, int end, String code, List<String> facts, String meanwhile, Callable<String> slow, List<Action> actions) {
        Card(int start, int end, String code, List<String> facts) {
            this(start, end, code, facts, null, null, List.of());
        }
    }

    private final Kit kit;
    private final CodeView code;
    private final IntFunction<Card> find;
    private final PauseTransition leaving = new PauseTransition(Duration.millis(LEAVE_MS));
    private Popup popup;
    private Node content;
    private Card shown;
    /** Goes up with every request, so a late answer is dropped. */
    private int wanted;

    /** @param find finds the card for an offset, in the background; null when there is nothing to say */
    QuickInfo(Kit kit, CodeView code, IntFunction<Card> find) {
        this.kit = kit;
        this.code = code;
        this.find = find;
        leaving.setOnFinished(e -> {
            if (content == null || !content.isHover()) {
                hide();
            }
        });
    }

    /** The pointer rests over a character. */
    void rest(int offset) {
        if (shown != null && offset >= shown.start() && offset < shown.end()) {
            leaving.stop();
            return;
        }
        ask(offset, false);
    }

    /** The user asked with a key: when there is nothing to say, that is said. */
    void show(int offset) {
        ask(offset, true);
    }

    /** The pointer has left, or a key was pressed. */
    void away() {
        wanted++;
        if (popup != null) {
            leaving.playFromStart();
        }
    }

    void hide() {
        wanted++;
        leaving.stop();
        shown = null;
        content = null;
        if (popup != null) {
            Popup p = popup;
            popup = null;
            p.hide();
        }
    }

    private void ask(int offset, boolean asked) {
        int me = ++wanted;
        kit.later(Priority.NAVIGATE, () -> find.apply(offset), card -> {
            if (me != wanted) {
                return;
            }
            hide();
            if (card != null) {
                open(card);
            } else if (asked) {
                kit.hint("Nothing is known about this place. Put the caret on a name.");
            }
        }, error -> kit.services.messages().log(Messages.Level.WARNING, "Quick info failed: " + Messages.reason(error), Messages.trace(error)));
    }

    private void open(Card card) {
        Bounds at = code.boundsOf(card.start());
        if (at == null || code.getScene() == null) {
            return; // scrolled away meanwhile, or another tab came to the front
        }
        shown = card;
        InfoCard node = node(card, card.meanwhile());
        content = node;
        popup = Popups.beside(node, code, at);
        popup.setConsumeAutoHidingEvents(false); // the click beside the card is meant for the code
        Popup mine = popup;
        popup.setOnHidden(e -> {
            if (popup == mine) {
                hide();
            }
        });
        if (card.slow() != null) {
            kit.later(Priority.NAVIGATE, card.slow(), fact -> {
                if (popup == mine) {
                    InfoCard full = node(card, fact);
                    full.getStyleClass().add("jl-popup");
                    content = full;
                    mine.getContent().setAll(full);
                }
            }, error -> { });
        }
    }

    private InfoCard node(Card card, String more) {
        List<String> facts = new ArrayList<>(card.facts());
        if (more != null) {
            facts.add(more);
        }
        InfoCard node = new InfoCard(card.code(), facts, card.actions().stream().map(a -> Buttons.link(a.label(), () -> {
            hide();
            a.run().run();
        })).toList());
        node.setOnMouseExited(e -> leaving.playFromStart());
        node.setOnMouseEntered(e -> leaving.stop());
        return node;
    }
}
