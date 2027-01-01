package io.tidal.show;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments;
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity;
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;

import static dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis.*;

/** A physical mooring for a single, buildable airship. The hull carries ordinary
 * slide anchors. Entry, travel and departure are all handled by Waterparked. */
final class SkyVessel implements AutoCloseable {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String TAG = "tidalshow:sky_vessel";
    private final ServerLevel level;
    private final BlockPos low, high, pivot;
    private final double dx, dz, yaw;
    private final SkyVesselMotion motion;
    private ServerSubLevel ship;
    private GenericConstraintHandle joint;
    private UUID id;
    private boolean ready, stationary, closed;
    private long retry;
    private String problem;

    SkyVessel(ServerLevel level, BlockPos low, BlockPos high, BlockPos pivot) {
        this(level, low, high, pivot, 48, 54, -90, 200, 200);
    }

    /** Right-handed rotation about the original block centre, then translation
     * in world axes. A -90 degree crossing turns an east-facing lip south. */
    SkyVessel(ServerLevel level, BlockPos low, BlockPos high, BlockPos pivot,
              double dx, double dz, double yawDegrees, int travelTicks, int holdTicks) {
        this.level = level;
        this.low = low.immutable();
        this.high = high.immutable();
        this.pivot = pivot.immutable();
        if (!Double.isFinite(dx) || !Double.isFinite(dz) || !(Math.abs(yawDegrees) < 178))
            throw new IllegalArgumentException("Invalid airship crossing");
        this.dx = dx;
        this.dz = dz;
        this.yaw = Math.toRadians(yawDegrees);
        this.motion = new SkyVesselMotion(travelTicks, holdTicks);
        if (!inside(pivot) || level.isOutsideBuildHeight(low) || level.isOutsideBuildHeight(high))
            throw new IllegalArgumentException("Invalid airship bounds");
    }

    /** Called on the server thread before physics, including the first tick
     * after loading a world. Sable saves a ship and its ticket but not joints. */
    boolean step() {
        if (closed) return false;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return false;
        long now = level.getGameTime();
        try {
            if (ship == null || ship.isRemoved()) {
                ship = null;
                joint = null;
                ready = false;
                if (!attach(container, now)) return false;
            }
            boolean mooring = joint == null || !joint.isValid();
            if (mooring) moor(container);
            double previous = motion.target();
            stationary = (previous == 0 || previous == 1) && settled(previous);
            int position = motion.step();
            boolean returning = motion.returning();
            boolean docked = motion.docked();
            motion.advance(stationary, docked && level.players().stream().anyMatch(this::onShip));
            if (motion.step() != position || motion.returning() != returning) saveMotion();
            if (!docked && motion.docked()) LOG.info("Tidal Show: airship {} reached the far berth", id);
            if (returning && motion.home()) LOG.info("Tidal Show: airship {} returned to port", id);
            // Rapier retains the last motor targets. Let a moored, settled
            // hull sleep while the rider is in another part of the park.
            if (mooring || !stationary || motion.step() != position) {
                drive(joint, dx, dz, yaw, motion.target());
                container.physicsSystem().getPipeline().wakeUp(ship);
            }
            if (!ready && now >= retry) {
                var centre = ship.getPlot().getCenterBlock();
                var anchors = new HashSet<BlockPos>();
                for (long offset : ship.getUserDataTag().getCompound(TAG).getLongArray("Anchors"))
                    anchors.add(centre.offset(BlockPos.of(offset)));
                if (!connected(anchors)) return failed(now, "Missing reciprocal curves on the assembled airship", null);
                if (!SkyRigging.fit(level, ship)) return failed(now, "Waiting for airship rigging", null);
                ready = true;
                problem = null;
                LOG.info("Tidal Show: airship {} moored with {} slide anchors", id, anchors.size());
            }
            return ready && motion.home() && stationary;
        } catch (RuntimeException ex) {
            return failed(now, "Airship: " + ex.getMessage(), ex);
        }
    }

    private boolean attach(ServerSubLevelContainer container, long now) {
        for (var existing : container.getAllSubLevels()) {
            var data = existing.getUserDataTag();
            if (existing.isRemoved() || data == null || !data.contains(TAG)) continue;
            var mark = data.getCompound(TAG);
            // A pasted copy can inherit user data but will have another UUID.
            if (mark.getLong("Pivot") != pivot.asLong() || !mark.hasUUID("Id")
                    || !mark.getUUID("Id").equals(existing.getUniqueId())) continue;
            ship = existing;
            motion.restore(mark.getInt("TravelStep"), mark.getBoolean("Returning"));
            break;
        }
        if (ship == null) {
            if (id != null || now < retry || !loaded()) return false;
            if (level.getBlockState(pivot).isAir()) return false;
            if (!fitsPlot(container)) return failed(now, "Airship exceeds the available Sable plot", null);
            if (!assemble(now)) return false;
        }
        id = ship.getUniqueId();
        // A single persistent Sable ticket keeps this body intact across a
        // portal trip. Do not force a square of vanilla chunks around the ship.
        container.addForceLoadTicket(ship, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
        ship.updateBoundingBox();
        ship.forceUpdateGlobalBounds();
        retry = now;
        return true;
    }

    private boolean fitsPlot(ServerSubLevelContainer container) {
        // Sable places the original anchor eight blocks into the middle chunk.
        int side = 16 << container.getLogPlotSize();
        int centre = side / 2 + 8;
        int height = (level.getMinBuildHeight() + level.getMaxBuildHeight()) / 2;
        var a = low.subtract(pivot).offset(centre, height, centre);
        var b = high.subtract(pivot).offset(centre, height, centre);
        return a.getX() >= 0 && a.getZ() >= 0 && b.getX() < side && b.getZ() < side
            && !level.isOutsideBuildHeight(a) && !level.isOutsideBuildHeight(b);
    }

    private boolean loaded() {
        for (int x = low.getX() >> 4; x <= high.getX() >> 4; x++)
            for (int z = low.getZ() >> 4; z <= high.getZ() >> 4; z++)
                if (!level.isPositionEntityTicking(new BlockPos(x << 4, pivot.getY(), z << 4))) return false;
        return true;
    }

    private boolean inside(BlockPos p) {
        return p.getX() >= low.getX() && p.getX() <= high.getX()
            && p.getY() >= low.getY() && p.getY() <= high.getY()
            && p.getZ() >= low.getZ() && p.getZ() <= high.getZ();
    }

    private boolean assemble(long now) {
        // Use Sable's connected-block search, bounded by the dock. A
        // neighbouring building cannot be swept up by the assembly.
        var anchors = new HashSet<BlockPos>();
        int count = 0;
        for (var p : BlockPos.betweenClosed(low, high)) {
            var state = level.getBlockState(p);
            // Simulated Coasters can refresh a short-lived non-colliding Create
            // marker above each host before we board. It is not part of the hull.
            if (state.isAir() || AllBlocks.FAKE_TRACK.has(state)) continue;
            count++;
            if (!state.hasBlockEntity() || SkyRigging.connector(state) || AllBlocks.CREATIVE_MOTOR.has(state))
                continue;
            if (level.getBlockEntity(p) instanceof SlideAttachmentBlockEntity hub &&
                    hub.type() == ModSlideAttachments.INSTANCE.getSLIDE_ACCELERATOR()) continue;
            if (!(level.getBlockEntity(p) instanceof WaterslideAnchorBlockEntity))
                return failed(now, "Unexpected block entity on airship at " + p, null);
            anchors.add(p.immutable());
        }
        if (!connected(anchors)) return failed(now, "Incomplete airship slide at " + pivot, null);
        var hull = SubLevelAssemblyHelper.gatherConnectedBlocks(pivot, level, count,
                (from, a, to, b, face) -> face != null && inside(to) && !AllBlocks.FAKE_TRACK.has(b));
        if (hull.blocks() == null || hull.blocks().size() != count || hull.boundingBox() == null)
            return failed(now, "Disconnected airship at " + pivot, null);
        ship = SubLevelAssemblyHelper.assembleBlocks(level, pivot, hull.blocks(), hull.boundingBox());
        if (ship == null || ship.isRemoved()) return failed(now, "Sable refused the airship", null);
        var data = ship.getUserDataTag();
        if (data == null) data = new CompoundTag();
        var mark = new CompoundTag();
        mark.putUUID("Id", ship.getUniqueId());
        mark.putLong("Pivot", pivot.asLong());
        mark.putLongArray("Anchors", anchors.stream().mapToLong(p -> p.subtract(pivot).asLong()).toArray());
        data.put(TAG, mark);
        ship.setUserDataTag(data);
        LOG.info("Tidal Show: assembled {} blocks at {} into {}", count, pivot, ship.getUniqueId());
        return true;
    }

    private void saveMotion() {
        // The serializer can still own the old tag. Keep the plot and rigging
        // intact and write just the control state needed to recreate the joint.
        var data = ship.getUserDataTag().copy();
        var mark = data.getCompound(TAG);
        mark.putInt("TravelStep", motion.step());
        mark.putBoolean("Returning", motion.returning());
        ship.setUserDataTag(data);
    }

    /** Check the actual peer coordinates before and after Sable moves the
     * blocks into its plot. The map does not maintain a second rail graph. */
    private boolean connected(Set<BlockPos> anchors) {
        if (anchors.size() < 2) return false;
        var seen = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(anchors.iterator().next());
        int mouths = 0;
        while (!queue.isEmpty()) {
            var p = queue.remove();
            if (!seen.add(p)) continue;
            if (!(level.getBlockEntity(p) instanceof WaterslideAnchorBlockEntity anchor)) return false;
            var peers = anchor.getAnchorPeerCurvesView();
            if (peers.size() == 1) mouths++;
            else if (peers.size() != 2) return false;
            for (var entry : peers.entrySet()) {
                var q = entry.getKey();
                var curve = entry.getValue();
                if (!anchors.contains(q) || !curve.bePositions.getFirst().equals(p)
                        || !curve.bePositions.getSecond().equals(q)
                        || !(level.getBlockEntity(q) instanceof WaterslideAnchorBlockEntity other)) return false;
                var back = other.getAnchorPeerCurvesView().get(p);
                if (back == null || back.isPrimary() == curve.isPrimary()) return false;
                queue.add(q);
            }
        }
        return mouths == 2 && seen.size() == anchors.size();
    }

    private void moor(ServerSubLevelContainer container) {
        // The second anchor is in plot coordinates, not relative to its
        // centre of mass. The original pivot maps to the plot centre.
        var config = new GenericConstraintConfiguration(centre(pivot), centre(ship.getPlot().getCenterBlock()),
                new Quaterniond(), new Quaterniond(), EnumSet.of(LINEAR_Y, ANGULAR_X, ANGULAR_Z));
        joint = container.physicsSystem().getPipeline().addConstraint(null, ship, config);
        if (joint == null || !joint.isValid()) throw new IllegalStateException("Sable mooring unavailable");
        joint.setLimit(LINEAR_X, Math.min(0, dx) - .5, Math.max(0, dx) + .5);
        joint.setLimit(LINEAR_Z, Math.min(0, dz) - .5, Math.max(0, dz) + .5);
        joint.setLimit(ANGULAR_Y, Math.min(0, yaw) - .03, Math.max(0, yaw) + .03);
    }

    private static Vector3d centre(BlockPos p) {
        return new Vector3d(p.getX() + .5, p.getY() + .5, p.getZ() + .5);
    }

    static void drive(GenericConstraintHandle joint, double dx, double dz, double yaw, double fraction) {
        joint.setMotor(LINEAR_X, dx * fraction, 900, 60, false, 0);
        joint.setMotor(LINEAR_Z, dz * fraction, 900, 60, false, 0);
        joint.setMotor(ANGULAR_Y, yaw * fraction, 900, 60, false, 0);
    }

    private boolean settled(double end) {
        if (ship.latestLinearVelocity.lengthSquared() > .04 || ship.latestAngularVelocity.lengthSquared() > .000025)
            return false;
        var pose = ship.logicalPose();
        var focus = pose.transformPosition(centre(ship.getPlot().getCenterBlock()));
        var target = centre(pivot).add(end * dx, 0, end * dz);
        var direction = pose.orientation().transform(new Vector3d(1, 0, 0));
        return focus.distanceSquared(target) < .0025 &&
            direction.distanceSquared(Math.cos(end * yaw), 0, -Math.sin(end * yaw)) < .000004;
    }

    UUID id() { return id; }

    private boolean onShip(ServerPlayer p) {
        return !closed && ship != null && !ship.isRemoved() && p != null && p.serverLevel() == level
            && (tracking(p) || tracking(p.getVehicle()));
    }

    private boolean tracking(Entity entity) {
        if (entity instanceof EntityMovementExtension movement && movement.sable$getTrackingSubLevel() == ship)
            return true;
        if (!(entity instanceof EntityStickExtension stick)) return false;
        var pos = stick.sable$getPlotPosition();
        return pos != null && ship.getPlot().contains(pos);
    }

    boolean aboard(ServerPlayer p) {
        return onShip(p) && PlayerSlideController.INSTANCE.isSliding(p);
    }

    boolean atDestination() {
        return !closed && ready && motion.docked() && stationary;
    }

    void launch() {
        if (!closed && ready && stationary && motion.home()) {
            motion.launch();
            LOG.info("Tidal Show: airship {} departing", id);
        }
    }

    void release() {
        motion.release();
    }

    private boolean failed(long now, String message, RuntimeException ex) {
        ready = false;
        retry = now + 20;
        if (!message.equals(problem)) {
            problem = message;
            LOG.error("Tidal Show: {}", message, ex);
        }
        return false;
    }

    void reset() {
        release();
        retry = 0;
    }

    @Override
    public void close() {
        closed = true;
        if (joint != null && ship != null && !ship.isRemoved() && joint.isValid()) joint.remove();
        joint = null;
        ship = null;
    }
}
