package net.omori_sunny.create_waterparked.game;

import java.util.AbstractSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;

/**
 * A curve pick may resolve a peer and register another anchor in the middle
 * of the pass. Only membership and snapshot publication take the lock. A
 * reader can visit block entities without holding it, even across a reload.
 */
public final class AnchorSnapshotSet<E> extends AbstractSet<E> {
    private final Set<E> members;
    private List<E> view;

    public AnchorSnapshotSet() {
        this(Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    /** Take exclusive ownership of the index's original identity set. */
    public AnchorSnapshotSet(Set<E> members) {
        this.members = Objects.requireNonNull(members);
    }

    @Override
    public synchronized boolean add(E anchor) {
        if (!members.add(Objects.requireNonNull(anchor))) return false;
        view = null;
        return true;
    }

    @Override
    public synchronized boolean remove(Object anchor) {
        if (!members.remove(anchor)) return false;
        view = null;
        return true;
    }

    @Override
    public synchronized void clear() {
        members.clear();
        view = List.of();
    }

    @Override
    public synchronized boolean contains(Object anchor) {
        return members.contains(anchor);
    }

    @Override
    public synchronized int size() {
        return members.size();
    }

    synchronized List<E> snapshot() {
        // Copy once per batch of changes. A list preserves distinct identities
        // even when two instances compare equal during a chunk replacement.
        if (view == null) view = List.copyOf(members);
        return view;
    }

    @Override
    public Iterator<E> iterator() {
        return snapshot().iterator();
    }

    @Override
    public Spliterator<E> spliterator() {
        return snapshot().spliterator();
    }
}
