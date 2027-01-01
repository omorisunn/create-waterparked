package io.tidal.show;

/** Setpoints for a two-berth ferry. Only the Sable motors see these values. */
final class SkyVesselMotion {
    private enum Phase { HOME, OUTBOUND, DOCKED, RETURNING }

    private final int travelTicks, holdTicks;
    private Phase phase = Phase.HOME;
    private int step, dwell, clear;
    private boolean released;

    SkyVesselMotion(int travelTicks, int holdTicks) {
        if (travelTicks < 1 || holdTicks < 0) throw new IllegalArgumentException("Invalid ferry timing");
        this.travelTicks = travelTicks;
        this.holdTicks = holdTicks;
    }

    boolean home() { return phase == Phase.HOME; }
    boolean docked() { return phase == Phase.DOCKED; }
    boolean returning() { return phase == Phase.RETURNING; }
    int step() { return step; }

    /** Zero velocity and acceleration at both ends, including the empty return. */
    double target() {
        double t = step / (double) travelTicks;
        return t * t * t * (10 + t * (-15 + 6 * t));
    }

    void launch() {
        if (!home()) return;
        phase = Phase.OUTBOUND;
        released = false;
    }

    void release() {
        // A reset during the crossing must not instantly reverse the motors.
        released = true;
    }

    void restore(int savedStep, boolean returning) {
        step = Math.clamp(savedStep, 0, travelTicks);
        phase = step == 0 ? Phase.HOME : returning ? Phase.RETURNING : Phase.OUTBOUND;
        released = true; // an abandoned ship comes back even without a rider event
    }

    void advance(boolean settled, boolean occupied) {
        switch (phase) {
            case HOME -> {}
            case OUTBOUND -> {
                if (step < travelTicks) step++;
                else if (settled) {
                    phase = Phase.DOCKED;
                    dwell = clear = 0;
                }
            }
            case DOCKED -> {
                if (dwell < holdTicks) dwell++;
                // Let the rider clear the exit before moving the hull back.
                if (occupied || !settled) clear = 0;
                else if (++clear >= 10 && (released || dwell >= holdTicks)) phase = Phase.RETURNING;
            }
            case RETURNING -> {
                if (step > 0) step--;
                else if (settled) phase = Phase.HOME;
            }
        }
    }
}
