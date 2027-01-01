package io.tidal.show;

/** Standalone motor and interlock checks. No world or player is constructed. */
public final class SkyCreateTest {
    private static final double CLEAR = Double.NaN;

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static final class Rig {
        SkyCreate.Approach approach = new SkyCreate.Approach();
        float angle, offset = 2;
        int swivel, jack;

        boolean tick(double x) {
            approach.observe(x);
            int turn = approach.bearing(angle);
            int lift = approach.piston(offset, jack);
            boolean open = approach.parked(angle, offset);
            if (open) {
                check(Double.isNaN(x), "Opened the gate during a crossing");
                check(turn == 0 && lift == 0, "Opened before staging finished");
            }
            // Changing the motor detaches the kinetic source. Create rounds
            // the bearing and actuator on stopping, then the piston spends
            // one tick engaging its new speed before it moves again.
            if (swivel != 0 && turn != swivel) angle = Math.round(angle);
            angle += .3f * turn;
            if (lift == jack) offset -= lift / 512f;
            else if (jack != 0) check(offset == Math.round(offset), "Dropped the deck on a gear change");
            swivel = turn;
            jack = lift;
            if (open) check(angle == 102 && offset == 13, "Incomplete stroke");
            check(angle >= -.2 && angle <= 102.2, "Exceeded the swing");
            check(offset >= 2 && offset <= 13, "Hit an extension stop");
            return open;
        }

        void park(int budget) {
            while (!tick(CLEAR)) check(--budget > 0, "Failed to stage");
            for (int i = 0; i < 30; i++) check(tick(CLEAR), "Idle drift");
        }

        void cross(int ticksToRamp, int ticksPerSpan, int reload) {
            int total = ticksToRamp + 5 * ticksPerSpan;
            for (int t = 0; t <= total; t++) {
                // Supply independent detector inputs. Shorten both the
                // walking start and the free-flight intervals on fast runs.
                double x = t < ticksToRamp ? 33. * t / ticksToRamp
                    : 33 + 18. * (t - ticksToRamp) / ticksPerSpan;
                if (t == reload) approach = new SkyCreate.Approach();
                check(!tick(x), "Lost occupancy");
                if (x >= 46 && x <= 78) {
                    check(Math.abs(15 * Math.sin(Math.toRadians(angle))) < 1.25,
                        "Turntable missed its receiver");
                    check(Math.abs(swivel) <= 1, "Swung too fast with a rider aboard");
                }
                if (x >= 77) check(Math.abs(angle) < .2, "Turntable launch still moving");
                if (x >= 91) {
                    check(offset <= 3 && Math.abs(jack) <= 16, "Lift arrived late");
                }
                if (ticksToRamp == 35 && ticksPerSpan == 10) {
                    if (t == 43) check(swivel == -1, "No visible turn on arrival");
                    if (t == 70) check(jack == 16, "No visible descent on arrival");
                    if (x >= 120) check(jack == 0 && offset == 2, "Lift launch still moving");
                }
            }
            for (int i = 0; i < 18; i++) {
                check(!tick(CLEAR), "Reopened during transfer");
                check(angle == 0 && swivel == 0 && jack >= 0, "Reversed during transfer");
            }
        }
    }

    public static void main(String[] args) {
        var rig = new Rig();
        rig.park(48);
        for (int reload = -1; reload <= 85; reload++) {
            rig.cross(35, 10, reload);
            rig.park(70);
        }
        rig.cross(26, 8, -1);
        rig.park(70);
        rig.cross(50, 12, -1);
        rig.park(70);
        // Reset at every phase, including the final 1/32-block crawl.
        for (int cut = 0; cut <= 85; cut++) {
            for (int i = 0; i < cut; i++) rig.tick(i);
            rig.approach.reset();
            rig.park(82);
        }
        // Restore a save whose motor chunk stopped before the deck chunk.
        for (int sub = 1; sub < 32; sub++) {
            rig.offset = 2 + sub / 32f;
            rig.park(80);
        }
    }
}
