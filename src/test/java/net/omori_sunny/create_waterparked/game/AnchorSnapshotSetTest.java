package net.omori_sunny.create_waterparked.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnchorSnapshotSetTest {
    private record Anchor(int pos) {}

    @Test
    void resolvingAPeerCanReplaceAnAnchorDuringTheSamePick() {
        var index = new AnchorSnapshotSet<Anchor>(Collections.newSetFromMap(new IdentityHashMap<>()));
        index.add(new Anchor(5));
        index.add(new Anchor(7));
        var before = index.snapshot();
        var pick = index.iterator();
        assertSame(before.getFirst(), pick.next());

        // A block entity can be unloaded and recreated at the same position.
        var old = before.getLast();
        var replacement = new Anchor(old.pos());
        assertTrue(index.remove(old));
        assertTrue(index.add(replacement));
        assertSame(old, pick.next());
        assertFalse(pick.hasNext());
        assertFalse(index.contains(old));
        assertTrue(index.contains(replacement));
        assertEquals(2, index.size());
    }

    @Test
    void duplicateRegistrationsReuseTheViewAndDistinctIdentitiesSurvive() {
        var index = new AnchorSnapshotSet<Anchor>();
        var a = new Anchor(1);
        var b = new Anchor(1);
        index.add(a);
        index.add(b);
        var view = index.snapshot();
        assertEquals(2, view.size());
        assertFalse(index.add(a));
        assertFalse(index.remove(new Anchor(1)));
        assertSame(view, index.snapshot());
        assertThrows(UnsupportedOperationException.class, view::clear);

        var pick = index.iterator();
        index.clear();
        assertSame(view.getFirst(), pick.next());
        assertSame(view.getLast(), pick.next());
        assertTrue(index.snapshot().isEmpty());
        assertFalse(index.iterator().hasNext());
    }

    @Test
    void renderReadersAndChunkUpdatesCanOverlap() throws Exception {
        var index = new AnchorSnapshotSet<Anchor>();
        var permanent = new Anchor(1);
        index.add(permanent);
        var start = new CountDownLatch(1);
        var pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var writers = new ArrayList<Future<?>>();
            for (int worker = 0; worker < 3; worker++) {
                writers.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < 4_000; i++) {
                        var transientAnchor = new Anchor(1);
                        assertTrue(index.add(transientAnchor));
                        assertTrue(index.remove(transientAnchor));
                    }
                    return null;
                }));
            }
            var pick = index.iterator();
            start.countDown();
            for (int i = 0; i < 4_000; i++) {
                var seen = Collections.newSetFromMap(new IdentityHashMap<Anchor, Boolean>());
                for (var anchor : index) assertTrue(seen.add(anchor));
                assertTrue(seen.contains(permanent));
                assertTrue(seen.size() <= 4);
            }
            for (var writer : writers) writer.get(10, TimeUnit.SECONDS);
            assertSame(permanent, pick.next());
            assertFalse(pick.hasNext());
            assertEquals(1, index.size());
        } finally {
            pool.shutdownNow();
        }
    }
}
