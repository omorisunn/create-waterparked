package io.tidal.show;

/** Synthetic packets, including a replay with a long cut before the resort. */
public final class ReelCueTest {
    private static ReelCue frame(int stamp, int elapsed) {
        return new ReelCue(1, 2, 3, stamp, elapsed, null);
    }

    private static void check(double actual, double expected) {
        if (Double.compare(actual, expected) != 0)
            throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        var clock = new ReelCue.Clock();
        var start = frame(1000, 0);
        check(clock.time(start, 1012), .012);
        check(clock.time(start, 1199), .120);
        check(clock.time(start, 3000), -1);

        // An editor can coalesce thousands of discarded packets at t=0,
        // then start the retained run at a different recording offset.
        check(clock.time(frame(248000, 1200), 0), 1.200);
        var entry = frame(390000, 0);
        check(clock.time(entry, 53000), 0);
        var opening = frame(391500, 1500);
        check(clock.time(opening, 54509), 1.509);
        check(clock.time(opening, 54509), 1.509);
        check(clock.time(opening, 54535), 1.535);
        check(clock.time(opening, 51000), -1);
        check(clock.time(opening, 90000), -1);

        // Resume after another splice, then seek back into unedited footage.
        var close = frame(408000, 3500);
        check(clock.time(close, 56500), 3.500);
        check(clock.time(frame(600, 100), 618), .118);
        check(clock.time(frame(900, 200), -1), -1);
        check(clock.time(frame(Integer.MAX_VALUE, Integer.MAX_VALUE), 10), 2147483.647);
    }
}
