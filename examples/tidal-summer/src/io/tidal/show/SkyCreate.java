package io.tidal.show;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.contraptions.piston.MechanicalPistonBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import java.util.ArrayDeque;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlock;
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaces;
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController;
import org.slf4j.Logger;

/**
 * Two arrival detectors and limit switches for the harbour's creative motors.
 * Create owns assembly, motion, collision and sync, including while parked.
 */
final class SkyCreate implements AutoCloseable {
    private static final Logger LOG = LogUtils.getLogger();
    private final ServerLevel level;
    private final BlockPos origin;
    private final Bridge turn, lift;
    private final Approach approach = new Approach();
    private boolean closed;

    SkyCreate(ServerLevel level, BlockPos origin) {
        this.level = level;
        this.origin = origin;
        turn = new Bridge(origin.offset(63, 33, 0), 15, origin.offset(63, 31, 0));
        lift = new Bridge(origin.offset(107, 23, 0), 13, origin.offset(106, 20, 0));
    }

    boolean step(ServerPlayer player) {
        if (closed) return false;
        approach.observe(onApproach(player));
        // The visitor's tickets may expire while only the motor chunks
        // remain active. Without both limit switches, stop the loaded drives.
        if (!turn.loaded() || !lift.loaded()) return stopDrives();
        if (!(level.getBlockEntity(turn.center.below()) instanceof MechanicalBearingBlockEntity bearing)
            || !(level.getBlockEntity(lift.center.below(3)) instanceof MechanicalPistonBlockEntity piston)
            || !(level.getBlockEntity(turn.drive) instanceof CreativeMotorBlockEntity swivel)
            || !(level.getBlockEntity(lift.drive) instanceof CreativeMotorBlockEntity jack)) return stopDrives();

        var table = bearing.getMovedContraption();
        var deck = piston.movedContraption;
        // On world reload the block entities may tick before their saved
        // assemblies attach. Never assemble a second deck or glue empty air.
        if (!bearing.isRunning() && !turn.prepare()) return stopDrives();
        if (!piston.running && !lift.prepare()) return stopDrives();

        float angle = Mth.wrapDegrees(bearing.getInterpolatedAngle(0));
        if (!bearing.isRunning() || table != null) {
            int rpm = approach.bearing(angle);
            swivel.generatedSpeed.setValue(!bearing.isRunning() && rpm == 0 ? 1 : rpm);
        }
        if (!piston.running || deck != null) {
            int rpm = approach.piston(piston.offset, jack.generatedSpeed.getValue());
            jack.generatedSpeed.setValue(!piston.running && rpm == 0 ? -16 : rpm);
        }

        if (table == null || deck == null || !table.isAlive() || !deck.isAlive()) return false;
        return turn.ready(table) && lift.ready(deck) && !table.isStalled() && !deck.isStalled()
            && approach.parked(angle, piston.offset) && bearing.getSpeed() == 0 && piston.getSpeed() == 0;
    }

    private double onApproach(ServerPlayer p) {
        if (p == null || p.serverLevel() != level || !p.isAlive() || p.isSpectator()) return Double.NaN;
        double x = p.getX() - origin.getX() - .5;
        double y = p.getY() - origin.getY();
        if (x < -2 || x > 132 || y < 18 || y > 66 ||
            Math.abs(p.getZ() - origin.getZ() - .5) > 7) return Double.NaN;
        // A loaded save may have the visitor on the deck before the slide
        // controller has reacquired them. Keep that deck aligned as well.
        return x >= 8 || PlayerSlideController.INSTANCE.isSliding(p) ? x : Double.NaN;
    }

    /** Read actual travel every tick. No saved timeline or rider motion. */
    static final class Approach {
        private static final int CROSSWISE = 102, HIGH = 13, DOCK = 2;
        private double furthest = Double.NaN;
        private int hold;

        void observe(double x) {
            if (!Double.isNaN(x)) {
                furthest = hold == 0 ? x : Math.max(furthest, x);
                hold = 20;
            } else if (hold > 0 && --hold == 0) {
                furthest = Double.NaN;
            }
        }

        void reset() {
            hold = 0;
            furthest = Double.NaN;
        }

        boolean parked(float angle, float offset) {
            return hold == 0 && Math.round(angle) == CROSSWISE && offset == HIGH;
        }

        int bearing(float angle) {
            // 0.3 degrees per rpm per tick. The long swing runs at 12 rpm,
            // then two lower gears bring the mouth gently through the last
            // six degrees as the visitor lands. Start braking later if the
            // visitor has already left the ramp on a particularly fast run.
            // Stopping rounds the bearing to an integral degree. Request
            // that stop in the same bin, including after a mid-turn reset.
            int target = hold == 0 ? CROSSWISE : 0;
            int steps = Math.abs(target - Math.round(angle));
            if (steps == 0) return 0;
            float delta = target - angle;
            float distance = Math.abs(delta);
            int rpm = 12;
            if (hold != 0) {
                if (furthest >= 26 && distance > 12.1f) rpm = 18;
                else if (distance <= (furthest < 33 ? 6.1f : 4.6f)) rpm = 1;
                else if (distance <= 12.1f) rpm = 4;
            }
            rpm = Math.min(rpm, Math.round(Math.min(distance, steps) / .3f));
            return delta > 0 ? rpm : -rpm;
        }

        int piston(float offset, int previous) {
            // The second detector staggers the two reveals. Retract ten
            // blocks at 1/4 block per tick, the last one at 1/32. Create
            // takes one tick to engage each gear and rounds to a whole
            // block when stopped or reversed. Never change gears midway
            // through a block, even on a fresh take during the descent.
            boolean lowering = furthest >= 6;
            float error = offset - (lowering ? DOCK : HIGH);
            if (error == 0) return 0;
            if (offset != Math.round(offset)) {
                if (previous != 0) return previous;
                // A save may resume with a stopped motor at a subdivision
                // of the slow gear. Reach a grid line before shifting up.
                return error > 0 ? 16 : -16;
            }
            if (lowering && error == 1) return 16;
            return error > 0 ? 128 : -128;
        }
    }

    void reset() {
        approach.reset();
        turn.checked = lift.checked = null;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        stopDrives();
    }

    private boolean stopDrives() {
        turn.stop();
        lift.stop();
        return false;
    }

    private final class Bridge {
        final BlockPos center, drive;
        final int half;
        private AbstractContraptionEntity checked;

        Bridge(BlockPos center, int half, BlockPos drive) {
            this.center = center;
            this.half = half;
            this.drive = drive;
        }

        boolean loaded() {
            if (!level.isPositionEntityTicking(center)) return false;
            // The turning deck's outer corner sweeps a circle of radius
            // hypot(15.5, 5.5), spanning two chunks north of the centre.
            int dx = this == turn ? 17 : half + 1;
            int dz = this == turn ? 17 : 6;
            var pos = new BlockPos.MutableBlockPos();
            for (int x = (center.getX() - dx) >> 4; x <= (center.getX() + dx) >> 4; x++)
                for (int z = (center.getZ() - dz) >> 4; z <= (center.getZ() + dz) >> 4; z++)
                    if (!level.isPositionEntityTicking(pos.set(x << 4, center.getY(), z << 4))) return false;
            return true;
        }

        boolean prepare() {
            for (int dx : new int[] {-half, half}) {
                var pos = center.offset(dx, 0, 0);
                int h = 1;
                while (h <= 13 && !(level.getBlockState(pos.above(h)).getBlock() instanceof WaterslideAnchorBlock)) h++;
                if (h > 13) return false;
            }
            // Two overlapping, player-sized glue selections. Exclude the
            // bearings, the piston head and all stationary supports below.
            for (int x : new int[] {-half, 0}) {
                var box = SuperGlueEntity.span(center.offset(x, 0, -5), center.offset(x + half, 13, 5));
                if (level.getEntitiesOfClass(SuperGlueEntity.class, box).stream()
                    .anyMatch(g -> g.getBoundingBox().equals(box))) continue;
                if (!level.addFreshEntity(new SuperGlueEntity(level, box))) return false;
            }
            return true;
        }

        boolean ready(AbstractContraptionEntity entity) {
            if (checked == entity) return true;
            var anchors = ContraptionSlideSpaces.INSTANCE.decode(entity);
            var start = anchors.keySet().stream().filter(p -> p.getX() == -half).findFirst();
            if (start.isEmpty() || anchors.keySet().stream().noneMatch(p -> p.getX() == half)) return false;
            var queue = new ArrayDeque<BlockPos>();
            var visited = new HashSet<BlockPos>();
            queue.add(start.get());
            while (!queue.isEmpty()) {
                var pos = queue.remove();
                if (!visited.add(pos)) continue;
                for (var peer : anchors.get(pos).getAnchorPeerCurvesView().keySet()) {
                    var other = anchors.get(peer);
                    if (other == null || !other.getAnchorPeerCurvesView().containsKey(pos)) return false;
                    queue.add(peer);
                }
            }
            if (visited.size() != anchors.size()) return false;
            checked = entity;
            LOG.info("Tidal Show: bridge at {} assembled with {} reciprocal slide anchors on {}",
                center, visited.size(), entity.getUUID());
            return true;
        }

        void stop() {
            var chunk = level.getChunkSource().getChunkNow(drive.getX() >> 4, drive.getZ() >> 4);
            if (chunk != null && chunk.getBlockEntity(drive) instanceof CreativeMotorBlockEntity motor)
                motor.generatedSpeed.setValue(0);
        }
    }
}
