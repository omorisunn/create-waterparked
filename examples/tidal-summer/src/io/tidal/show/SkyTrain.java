package io.tidal.show;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackPropagator;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlock;
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaces;
import org.slf4j.Logger;

/** Dispatch a double-ended train via Create's stock station and navigation APIs. */
final class SkyTrain implements AutoCloseable {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int DWELL = 100;
    private static final int CRUISE = 10, BOARDING = 7;
    private final ServerLevel level;
    private final BlockPos origin;
    private final UUID operator;
    private Train train;
    private CarriageContraptionEntity checked;
    private int checkpoint;
    private boolean graphStarted, launch, reset, closed;
    private long departure = -1;
    private long retry;
    private String lastProblem;

    SkyTrain(ServerLevel level, BlockPos origin) {
        this.level = level;
        this.origin = origin.immutable();
        // The owner survives a world reload even when the entire carriage is
        // unloaded. Do not claim or duplicate a visitor's train at this station.
        String key = "tidalshow:shuttle:" + level.dimension().location() + ":" + origin.asLong();
        operator = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    /** Tick throughout the excursion. True means the home platform is ready. */
    boolean step() {
        long now = level.getGameTime();
        if (closed || now < retry || !loaded()) return false;
        var home = station(0, -24);
        var yard = station(97, 4);
        var pier = station(129, 4);
        if (home == null || yard == null || pier == null) return problem("Missing harbour station");
        if (train == null || train.invalid || Create.RAILWAYS.trains.get(train.id) != train) {
            train = Create.RAILWAYS.trains.values().stream().filter(t -> operator.equals(t.owner)).findFirst().orElse(null);
        }

        if (home.getStation() == null || yard.getStation() == null || pier.getStation() == null) {
            // The pristine region files have track blocks but no railway data
            // file. Propagate the existing connected line once, as on placement.
            if (train == null && !graphStarted && yard.edgePoint.hasValidTrack()
                && yard.edgePoint.determineGraphLocation() == null) {
                var track = yard.edgePoint.getGlobalPosition();
                graphStarted = TrackPropagator.onRailAdded(level, track, level.getBlockState(track)) != null;
                LOG.info("Tidal Show: harbour track graph created: {}", graphStarted);
            }
            return false;
        }
        if (train == null) return assemble(yard);
        if (train.invalid || train.derailed || train.graph == null || train.carriages.size() != 1 || !train.doubleEnded)
            return problem("Harbour shuttle is off the line or incomplete");
        var entity = train.carriages.getFirst().anyAvailableEntity();
        if (entity == null || !entity.isAlive()) return false;
        if (checked != entity && !verify(entity)) return problem("Missing reciprocal roof slide connections");

        // A player can take the controls or install a schedule. Leave those
        // alone. Native navigation handles acceleration, braking and arrival.
        if (train.manualTick || train.runtime.getSchedule() != null) return false;
        if (train.navigation.isActive()) {
            approach(home.getStation(), pier.getStation());
            return false;
        }
        var current = train.getCurrentStation();
        if (current == home.getStation()) {
            if (departure >= 0) LOG.info("Tidal Show: shuttle returned to the concourse");
            departure = -1;
            reset = false;
            if (!launch) return true;
            if (dispatch(pier.getStation(), CRUISE)) launch = false;
            return false;
        }
        if (current == pier.getStation()) {
            if (departure < 0) {
                departure = now + DWELL;
                LOG.info("Tidal Show: shuttle at the pier, holding for {} ticks", DWELL);
            }
            if (!reset && now < departure) return false;
        } else if ((current != null && current != yard.getStation()) || Math.abs(train.speed) > 1e-5) {
            return false;
        }
        // Create assembles on the straight. Back out to the curved departure
        // berth before opening the gate, also after an interrupted journey.
        dispatch(home.getStation(), CRUISE);
        return false;
    }

    private void approach(GlobalStation home, GlobalStation pier) {
        var nav = train.navigation;
        if (nav.destination == pier) {
            // Ease down to the transfer speed as the rear bogey straightens.
            if (checkpoint != 0 || nav.distanceToDestination > 38) return;
            limit(BOARDING);
        } else if (nav.destination == home) {
            if (checkpoint >= 2 || nav.distanceToDestination > (checkpoint == 0 ? 18 : 5)) return;
        } else return;

        // A rigid 47-block coach spans both bends. The two bogeys cover
        // different distances, so refresh the native route before braking.
        // Otherwise Create can creep for two blocks or stop short on return.
        checkpoint++;
        var route = nav.findPathTo(nav.destination, -1);
        if (route != null) nav.startNavigation(route);
    }

    private boolean loaded() {
        for (int x = -16; x <= 128; x += 16) {
            if (x <= 16 && !level.isPositionEntityTicking(origin.offset(x, 20, -24))) return false;
            if (!level.isPositionEntityTicking(origin.offset(x, 20, -2))
                || !level.isPositionEntityTicking(origin.offset(x, 20, 4))) return false;
        }
        return true;
    }

    private StationBlockEntity station(int x, int z) {
        return level.getBlockEntity(origin.offset(x, 23, z)) instanceof StationBlockEntity be ? be : null;
    }

    private boolean assemble(StationBlockEntity yard) {
        if (yard.getStation().getPresentTrain() != null || yard.getAssemblyDirection() != Direction.WEST)
            return problem("The assembly platform is occupied or the flag faces the wrong way");
        for (int x : new int[] {49, 96})
            if (!AllBlocks.SMALL_BOGEY.has(level.getBlockState(origin.offset(x, 21, 0))))
                return problem("Missing harbour bogey");
        for (int x : new int[] {45, 100}) {
            int y = 27;
            while (y <= 34 && !(level.getBlockState(origin.offset(x, y, 0)).getBlock() instanceof WaterslideAnchorBlock)) y++;
            if (y > 34) return problem("The roof slide is incomplete");
        }
        // Overlap the four glue regions by one cross section at each joint.
        // Neither the tracks nor any part of the station are inside the boxes.
        for (int x = 45; x < 100; x += 14) {
            var box = SuperGlueEntity.span(origin.offset(x, 21, -2), origin.offset(Math.min(100, x + 14), 34, 2));
            if (level.getEntitiesOfClass(SuperGlueEntity.class, box).stream()
                .anyMatch(g -> g.getBoundingBox().equals(box))) continue;
            if (!level.addFreshEntity(new SuperGlueEntity(level, box))) return problem("Could not glue the coach");
        }
        if (!yard.isAssembling() && !yard.enterAssemblyMode(null)) return problem("Station rejected assembly mode");
        yard.assemble(operator);
        train = yard.getStation().getPresentTrain();
        if (train == null || !operator.equals(train.owner)) {
            var info = yard.saveWithoutMetadata(level.registryAccess());
            return problem("Create rejected the coach: " + info.get("LastException"));
        }
        yard.exitAssemblyMode();
        LOG.info("Tidal Show: Create assembled harbour shuttle {}", train.id);
        return false; // Create materialises the carriage entity on its next tick.
    }

    private boolean verify(CarriageContraptionEntity entity) {
        var anchors = ContraptionSlideSpaces.INSTANCE.decode(entity);
        var first = anchors.keySet().stream().filter(p -> p.getX() == 45 - 96).findFirst();
        if (first.isEmpty() || anchors.keySet().stream().noneMatch(p -> p.getX() == 100 - 96)) return false;
        var visited = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(first.get());
        while (!queue.isEmpty()) {
            var here = queue.remove();
            if (!visited.add(here)) continue;
            for (var peer : anchors.get(here).getAnchorPeerCurvesView().keySet()) {
                var other = anchors.get(peer);
                if (other == null || !other.getAnchorPeerCurvesView().containsKey(here)) return false;
                queue.add(peer);
            }
        }
        if (visited.size() != anchors.size()) return false;
        checked = entity;
        LOG.info("Tidal Show: {} connected roof anchors on carriage {}", visited.size(), entity.getUUID());
        return true;
    }

    private void limit(int blocksPerSecond) {
        train.throttle = Math.min(1, blocksPerSecond / (20.0 * train.maxSpeed()));
    }

    private boolean dispatch(GlobalStation stop, int blocksPerSecond) {
        var route = train.navigation.findPathTo(stop, -1);
        if (route == null || train.maxSpeed() <= 0) return problem("No route or speed available for the shuttle");
        checkpoint = 0;
        limit(blocksPerSecond);
        train.navigation.startNavigation(route);
        if (train.navigation.destination != stop) return problem("Create could not dispatch the shuttle");
        LOG.info("Tidal Show: shuttle departing for {}, distance {} blocks, speed limit {} blocks/s",
            stop.getBlockEntityPos(), train.navigation.distanceToDestination, blocksPerSecond);
        lastProblem = null;
        return true;
    }

    private boolean problem(String message) {
        if (!message.equals(lastProblem)) LOG.warn("Tidal Show: {}", message);
        lastProblem = message;
        retry = level.getGameTime() + 20;
        return false;
    }

    void launch() {
        if (!closed && (train == null || !train.navigation.isActive())) launch = true;
    }

    void reset() {
        launch = false;
        reset = true; // finish braking at the next platform before reversing
        retry = 0;
    }

    @Override public void close() {
        closed = true;
        // A train already underway remains under Create's station control and
        // stops safely even if the map releases all its chunk tickets now.
        checked = null;
        train = null;
    }
}
