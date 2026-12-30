package com.javalens.ui;

import javax.swing.JComponent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A change notification (theme switched, editor font zoomed, editor preferences changed).
 * Components should {@link #bind} rather than {@link #subscribe}: a bound listener is dropped when
 * its component leaves the window (a closed editor tab), so it can be garbage collected, and runs
 * once to catch up when the component comes back after changes it missed.
 */
public final class Channel {
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile int version;

    /** A listener registration; {@link #cancel()} removes it. */
    public interface Subscription {
        void cancel();
    }

    public Subscription subscribe(Runnable r) {
        listeners.add(r);
        return () -> listeners.remove(r);
    }

    /** Notifies every listener. Call on the EDT. */
    public void fire() {
        version++;
        listeners.forEach(Runnable::run);
    }

    public int version() {
        return version;
    }

    /** Runs {@code r} on changes of any of {@code channels} while {@code owner} is displayable. */
    public static void bind(JComponent owner, Runnable r, Channel... channels) {
        new Binding(owner, r, channels);
    }

    private static final class Binding implements Runnable, HierarchyListener {
        private final JComponent owner;
        private final Runnable r;
        private final Channel[] channels;
        private final int[] seen;
        private Subscription[] subs;

        Binding(JComponent owner, Runnable r, Channel[] channels) {
            this.owner = owner;
            this.r = r;
            this.channels = channels;
            this.seen = new int[channels.length];
            for (int i = 0; i < channels.length; i++) {
                seen[i] = channels[i].version;
            }
            owner.addHierarchyListener(this);
            if (owner.isDisplayable()) {
                attach();
            }
        }

        private void attach() {
            if (subs != null) {
                return;
            }
            subs = new Subscription[channels.length];
            boolean stale = false;
            for (int i = 0; i < channels.length; i++) {
                subs[i] = channels[i].subscribe(this);
                stale |= seen[i] != channels[i].version;
            }
            if (stale) {
                run();
            }
        }

        private void detach() {
            if (subs != null) {
                for (Subscription s : subs) {
                    s.cancel();
                }
                subs = null;
            }
        }

        @Override
        public void run() {
            for (int i = 0; i < channels.length; i++) {
                seen[i] = channels[i].version;
            }
            r.run();
        }

        @Override
        public void hierarchyChanged(HierarchyEvent e) {
            if ((e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) {
                if (owner.isDisplayable()) {
                    attach();
                } else {
                    detach();
                }
            }
        }
    }
}
