package io.tidal.show;

/** Run without a world. The simulated input is the measured berth interlock,
 * never a rider position or scripted slide time. */
public final class SkyVesselMotionTest {
    private static final int TRAVEL = 200;
    private static final int HOLD = 200;

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static SkyVesselMotion start() {
        var motion = new SkyVesselMotion(TRAVEL, HOLD);
        check(motion.home() && motion.target() == 0, "Wrong loading berth");
        motion.launch();
        return motion;
    }

    private static void travel(SkyVesselMotion motion, int duration, int direction) {
        for (int i = 0; i < duration; i++) {
            double before = motion.target();
            motion.advance(false, direction > 0);
            double delta = direction * (motion.target() - before);
            check(delta > 0 && delta <= 1.875 / TRAVEL, "Jump or reversal in target");
            check(!motion.docked() && !motion.home(), "Docked before settling");
        }
    }

    private static void dock(SkyVesselMotion motion) {
        check(motion.target() == 1, "Failed to reach the exit");
        for (int i = 0; i < 6; i++) {
            motion.advance(false, false);
            check(!motion.docked(), "Ignored motor settling");
        }
        motion.advance(true, false);
        check(motion.docked(), "Missed far berth");
    }

    private static void back(SkyVesselMotion motion) {
        travel(motion, motion.step(), -1);
        motion.advance(false, false);
        check(motion.target() == 0 && !motion.home(), "Premature boarding");
        motion.advance(true, false);
        check(motion.home(), "Never reopened");
        for (int i = 0; i < 50; i++) motion.advance(true, false);
        check(motion.home() && motion.target() == 0, "Idle drift");
    }

    private static SkyVesselMotion reload(SkyVesselMotion motion) {
        var saved = new SkyVesselMotion(TRAVEL, HOLD);
        saved.restore(motion.step(), motion.returning());
        check(saved.target() == motion.target(), "Reload changed the setpoint");
        return saved;
    }

    private static void occupied(SkyVesselMotion motion) {
        for (int i = 0; i < HOLD + 20; i++) motion.advance(true, true);
        check(motion.docked(), "Left with a passenger aboard");
        for (int i = 0; i < 9; i++) motion.advance(true, false);
        motion.advance(true, true);
        for (int i = 0; i < 9; i++) motion.advance(true, false);
        motion.advance(false, false);
        for (int i = 0; i < 9; i++) motion.advance(true, false);
        check(motion.docked(), "Did not require continuous clearance");
        motion.advance(true, false);
        check(motion.returning(), "Did not return after unboarding");
    }

    public static void main(String[] args) {
        var standby = start();
        travel(standby, TRAVEL, 1);
        dock(standby);
        for (int i = 0; i < HOLD - 1; i++) standby.advance(true, false);
        check(standby.docked(), "Skipped scheduled stop");
        standby.advance(true, false);
        check(standby.returning(), "Missing rider event stranded the ferry");
        back(standby);

        standby.launch();
        travel(standby, TRAVEL, 1);
        dock(standby);
        standby.release();
        for (int i = 0; i < 10; i++) standby.advance(true, false);
        check(standby.returning(), "Release did not shorten the empty stop");
        back(standby);

        for (int t = 0; t <= TRAVEL; t++) {
            var motion = start();
            travel(motion, t, 1);
            motion.release(); // reset even in the middle of the crossing
            travel(motion, TRAVEL - t, 1);
            dock(motion);
            occupied(motion);
            travel(motion, t, -1);
            motion = reload(motion);
            if (t < TRAVEL) back(motion);
            else check(motion.home(), "Empty saved berth failed to reopen");

            var abandoned = start();
            travel(abandoned, t, 1);
            abandoned = reload(abandoned);
            if (t == 0) {
                check(abandoned.home(), "Stationary save launched by itself");
                continue;
            }
            travel(abandoned, TRAVEL - t, 1);
            dock(abandoned);
            for (int i = 0; i < 10; i++) abandoned.advance(true, false);
            check(abandoned.returning(), "Abandoned ship waited for a missing rider");
            back(abandoned);
        }
    }
}
