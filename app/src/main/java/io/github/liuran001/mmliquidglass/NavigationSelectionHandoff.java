package io.github.liuran001.mmliquidglass;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class NavigationSelectionHandoff<T> {
    public static final long TIMEOUT_MS = 1800L;
    private final T pending;
    private final Set<T> stale;
    private final long deadline;

    public NavigationSelectionHandoff() {
        this(null, Set.of(), 0L);
    }

    private NavigationSelectionHandoff(T pending, Set<T> stale, long deadline) {
        this.pending = pending;
        this.stale = stale;
        this.deadline = deadline;
    }

    public NavigationSelectionHandoff<T> request(T target, T actual, long now) {
        if (Objects.equals(target, pending)) return this;
        if (target == null || (!isPending() && Objects.equals(target, actual))) {
            return new NavigationSelectionHandoff<>();
        }
        Set<T> previous = new HashSet<>(stale);
        if (pending != null) previous.add(pending);
        previous.add(actual);
        previous.remove(target);
        return new NavigationSelectionHandoff<>(target, previous, now + TIMEOUT_MS);
    }

    public NavigationSelectionHandoff<T> reconcile(T actual, long now) {
        if (!isPending()) return this;
        if (Objects.equals(actual, pending) || now >= deadline
                || (actual != null && !stale.contains(actual))) {
            return new NavigationSelectionHandoff<>();
        }
        return this;
    }

    public T selectedOr(T actual) { return isPending() ? pending : actual; }
    public boolean isPending() { return pending != null; }
    public long deadline() { return deadline; }
}
