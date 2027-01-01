package io.tidal.show;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.client.SlideClientSession.RideView;

/** Only the optional first-person lens uses this angular filter. */
final class ScenicLook {
    private Vec3 previous;
    private float yaw, pitch, roll, blend, speed, emphasis;
    private float heading, turnRate;
    private double time = Double.NaN;

    void clear() {
        previous = null;
        time = Double.NaN;
        blend = emphasis = 0;
    }

    private static float yaw(Vec3 v) {
        return (float)Math.toDegrees(Math.atan2(-v.x, v.z));
    }
    private static float pitch(Vec3 v) {
        return (float)Math.toDegrees(Math.atan2(-v.y, v.horizontalDistance()));
    }

    // A feature near the rider can draw the eye off-axis. Weight vanishes
    // before it reaches the edge of the field of view, even on a tight curve.
    private Vec3 subject(Score score, Vec3 p, Vec3 f) {
        Vec3 sum = f;
        double closeup = 0;
        for (var mark : score.looks) {
            double q = 1 - p.distanceToSqr(mark.near()) / (mark.reach()*mark.reach());
            if (q <= 0) continue;
            Vec3 to = mark.target().subtract(p);
            double d = to.lengthSqr();
            if (d < 1) continue;
            Vec3 a = to.scale(1/Math.sqrt(d));
            double face = Mth.clamp((a.dot(f)+.12)*1.65, 0., 1.);
            double weight = mark.weight() * q*q*(3-2*q) * face*face*(3-2*face) *
                Mth.clamp((d-1)/20., 0., 1.);
            // A high-weight subject (the train broadside) briefly opens a
            // tighter composition. Gaze and FOV both ease with the distance
            // to the actual feature, including when riding in reverse.
            double tight = Mth.clamp((mark.weight() - .85) / .13, 0., 1.);
            closeup = Math.max(closeup, tight * weight);
            sum = sum.add(a.scale(weight * (1 + 3 * tight)));
        }
        emphasis = (float)closeup;
        return sum.normalize();
    }

    void update(Score score, RideView view, double now, float actualYaw, float actualPitch) {
        Vec3 eye = view.getEye(), facing = view.getForward();
        Vec3 dir = subject(score, eye, facing);
        float wantYaw = yaw(dir);
        float wantPitch = Mth.clamp(pitch(dir) * .84f, -64, 64);
        float wantRoll = Mth.clamp(view.getBend() * -.18f, -5.2f, 5.2f);
        boolean start = previous == null;
        boolean across = !start && eye.distanceToSqr(previous) > 8*8;
        double dt = start ? .0 : Mth.clamp(now - time, 0, .5);
        previous = eye;
        time = now;
        if (start || across) {
            // Free look has already carried the last gaze through the aperture.
            // The distant world's axes are not part of the pan.
            yaw = actualYaw;
            pitch = actualPitch;
        }
        if (start) {
            roll = 0;
            speed = view.getSpeed();
        }
        // Only a sustained change in the tube tangent can raise the pan limit.
        // A passing subject, an impact or an aperture must never do that.
        float current = yaw(facing);
        if (start || across) {
            turnRate = 0;
        } else if (dt > 0) {
            double angular = Mth.wrapDegrees(current - heading) / dt;
            if (Math.abs(angular) > 320) angular = 0;
            turnRate += (float)((angular - turnRate) * -Math.expm1(-dt * 8));
        }
        heading = current;
        float dy = Mth.wrapDegrees(wantYaw - yaw);
        float dp = wantPitch - pitch;
        // The turning vessel adds to the helix. Falling half a revolution
        // behind would reverse the shortest path and point the lens backwards.
        double curve = Mth.clamp((Math.abs(turnRate) - 85.) / 100., 0., 1.);
        double limit = 122 + 128 * curve;
        float mix = (float)Math.min(-Math.expm1(-dt * (9 + 8 * curve)),
                limit * dt / Math.max(1e-6, Math.hypot(dy, dp)));
        yaw += dy * mix;
        pitch += dp * mix;
        roll += (wantRoll-roll)*(float)-Math.expm1(-dt*6.5);
        speed += (view.getSpeed()-speed)*(float)-Math.expm1(-dt*5.);
        blend = Math.min(1, blend+(float)dt*2);
    }

    float yaw(float original) { return previous == null ? original : yaw; }
    float pitch(float original) { return previous == null ? original : pitch; }
    float roll() { return roll * blend; }
    double zoom(double original) {
        double wide = 74 + Mth.clamp(speed * .22, 0., 10.) - 17 * emphasis;
        return Mth.lerp((double)blend, original, wide);
    }
}
