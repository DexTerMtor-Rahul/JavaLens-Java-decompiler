package com.javalens.fx.components;

import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;

/**
 * Buttons that can't run right now. JavaFX shows no tooltip on a disabled control and the keyboard
 * skips it, so nobody would learn why. An unavailable button looks disabled and does nothing, but
 * it can still be reached, and its tooltip gives the reason.
 */
public final class Availability {
    private static final PseudoClass UNAVAILABLE = PseudoClass.getPseudoClass("unavailable");

    private record State(String tip, String help, EventHandler<Event> block) {
    }

    private Availability() {
    }

    /** Makes a button unavailable for a reason, or available again when the reason is null. */
    public static void set(ButtonBase b, String reason) {
        State s = (State) b.getProperties().remove(Availability.class);
        if (s != null) {
            b.removeEventFilter(ActionEvent.ACTION, s.block);
            b.removeEventFilter(MouseEvent.ANY, s.block);
            b.removeEventFilter(KeyEvent.ANY, s.block);
            b.setAccessibleHelp(s.help);
            Tips.set(b, s.tip);
        }
        if (reason != null) {
            EventHandler<Event> block = Availability::block;
            State now = new State(Tips.text(b), b.getAccessibleHelp(), block);
            b.getProperties().put(Availability.class, now);
            b.addEventFilter(ActionEvent.ACTION, block);
            b.addEventFilter(MouseEvent.ANY, block);
            b.addEventFilter(KeyEvent.ANY, block);
            b.setAccessibleHelp("Not available: " + reason);
            Tips.set(b, now.tip == null ? reason : now.tip + "\n" + reason);
        }
        b.pseudoClassStateChanged(UNAVAILABLE, reason != null);
    }

    public static boolean isAvailable(ButtonBase b) {
        return !b.getProperties().containsKey(Availability.class);
    }

    private static void block(Event e) {
        boolean acts = e instanceof ActionEvent
                || e.getEventType() == MouseEvent.MOUSE_PRESSED || e.getEventType() == MouseEvent.MOUSE_RELEASED
                || e instanceof KeyEvent k && (k.getCode() == KeyCode.SPACE || k.getCode() == KeyCode.ENTER);
        if (acts) {
            e.consume();
        }
        // A screen reader calls fire(), which switches a toggle before it asks anybody.
        if (e instanceof ActionEvent && e.getTarget() instanceof ToggleButton t) {
            t.setSelected(!t.isSelected());
        }
    }
}
