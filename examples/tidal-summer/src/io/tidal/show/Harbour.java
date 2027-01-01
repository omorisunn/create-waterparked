package io.tidal.show;

import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController;

/** Keep both ends of an occupied transfer live. All motion is in the motors,
 * Sable joint and Create train. The only player input here is a departure
 * detector at the beginning of the coast flume. */
final class Harbour implements AutoCloseable {
    static final BlockPos CLOUD = new BlockPos(208, 96, 288);
    static final BlockPos RAIL = new BlockPos(-1328, 48, 304);
    private static final TicketType<Long> PIER = TicketType.create("tidalshow:pier", Comparator.<Long>naturalOrder());
    private final ServerLevel level;
    private final SkyCreate bridges;
    private final SkyVessel airship;
    private final SkyTrain train;
    private final Berth sky, rail;
    private boolean passing, aboard, primed;

    Harbour(ServerLevel level) {
        this.level = level;
        sky = new Berth(CLOUD, 63);
        rail = new Berth(RAIL, 55);
        bridges = new SkyCreate(level, CLOUD);
        airship = new SkyVessel(level, CLOUD.offset(137,-10,-20), CLOUD.offset(199,66,48),
            CLOUD.offset(168,-7,14));
        train = new SkyTrain(level, RAIL);
    }

    private final class Berth {
        final BlockPos origin, entrance;
        long until;
        boolean held;
        Boolean opened;

        Berth(BlockPos origin, int floor) {
            this.origin = origin;
            entrance = origin == RAIL ? origin.offset(8, floor, 83) : origin.offset(-3, floor, 0);
        }

        void hold() {
            until = level.getGameTime() + (origin == RAIL ? 720 : 500);
            tickets(true);
        }

        void watch(ServerPlayer player) {
            if (player != null && player.serverLevel() == level &&
                    Math.abs(player.getZ() - origin.getZ()) < (origin == RAIL ? 108 : 160) &&
                    player.getX() >= origin.getX() - 32 && player.getX() < origin.getX() + 256) hold();
            else if (held && level.getGameTime() > until) tickets(false);
        }

        void tickets(boolean add) {
            if (held == add) return;
            held = add;
            opened = null;
            for (int i = 1; i <= 13; i += 3) ticket(i, 0, add);
            if (origin == RAIL) {
                // Keep both bogeys ticking while the coach rounds the west curve.
                ticket(0, -1, add);
                ticket(3, -1, add);
                ticket(0, 3, add);
                ticket(0, 5, add);
            } else {
                // Bearing sweep, flight corridor and the receiving pier.
                ticket(3, -1, add);
                ticket(4, -1, add);
                for (int x : new int[] {9, 12, 14}) {
                    ticket(x, -1, add);
                    ticket(x, 2, add);
                    ticket(x, 4, add);
                }
                ticket(14, 6, add);
                ticket(14, 8, add);
            }
        }

        private void ticket(int x, int z, boolean add) {
            var chunks = level.getChunkSource();
            var pos = new ChunkPos(origin.offset(x * 16, 0, z * 16));
            if (add) chunks.addRegionTicket(PIER, pos, 3, pos.toLong());
            else chunks.removeRegionTicket(PIER, pos, 3, pos.toLong());
        }

        void gate(boolean ready) {
            if (!held || (opened != null && opened == ready) || !level.isLoaded(entrance)) return;
            opened = ready;
            for (int dz = -1; dz <= 1; dz++) {
                var p = origin == RAIL ? entrance.offset(dz, 0, 0) : entrance.offset(0, 0, dz);
                var state = level.getBlockState(p);
                if (state.is(Blocks.DARK_OAK_FENCE_GATE))
                    level.setBlockAndUpdate(p, state.setValue(BlockStateProperties.OPEN, ready));
            }
            Director.LOG.info("Tidal Show: {} transfer ready {}", origin, ready);
        }
    }

    void step(ServerPlayer p) {
        if (level.getServer().tickRateManager().isFrozen()) return;
        // Moving thousands of blocks into a sublevel invalidates the flow
        // graph. Do it once while the world opens, before a rider can have
        // a predicted path. A free visit still releases the temporary tickets.
        boolean local = p != null && p.serverLevel() == level;
        boolean sliding = local && PlayerSlideController.INSTANCE.isSliding(p);
        boolean staging = local && !p.isCreative() && !p.isSpectator() &&
            Math.abs(p.getX()) < 48 && Math.abs(p.getZ()) < 32;
        if (!primed || staging || sliding) {
            sky.hold();
            rail.hold();
            primed = true;
        }
        sky.watch(p);
        rail.watch(p);
        // Reacquire the persistent hull even on a save loaded in the house.
        boolean ship = airship.step();
        boolean board = p != null && airship.aboard(p);
        if (board && !aboard) airship.launch();
        if (!board && aboard) airship.release();
        aboard = board;
        boolean bridge = bridges.step(p);
        sky.gate(bridge && ship && !aboard);
        boolean ready = train.step();
        rail.gate(ready);
        boolean now = sliding &&
            Math.abs(p.getX() - (RAIL.getX() + 8.5)) < 3 && p.getZ() <= RAIL.getZ() + 79 &&
            p.getZ() >= RAIL.getZ() + 62;
        if (ready && now && !passing) train.launch();
        passing = now;
    }

    BlockPos open(boolean coast) {
        var berth = coast ? rail : sky;
        berth.hold();
        berth.gate(false);
        return coast ? berth.entrance.south(4) : berth.entrance.west(4);
    }

    void reset() {
        bridges.reset();
        airship.reset();
        train.reset();
        passing = aboard = false;
    }

    @Override public void close() {
        train.close();
        bridges.close();
        airship.close();
        sky.tickets(false);
        rail.tickets(false);
    }
}
