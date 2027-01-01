package io.tidal.show;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.content.blocks.rope.rope_connector.RopeConnectorBlock;
import dev.simulated_team.simulated.content.blocks.rope.rope_connector.RopeConnectorBlockEntity;
import dev.simulated_team.simulated.content.blocks.rope.strand.server.RopeAttachment;
import dev.simulated_team.simulated.content.blocks.rope.strand.server.RopeAttachmentPoint;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.slf4j.Logger;

/** Rig the ferry in Sable plot coordinates. Simulated owns the ropes,
 * their saved point data, physics, and normal client tracking packets. */
final class SkyRigging {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int STAYS_PER_SIDE = 8;

    private SkyRigging() {}

    static boolean connector(BlockState state) {
        return state.getBlock() instanceof RopeConnectorBlock;
    }

    /** Called after assembly and on reattachment, never from a render or client tick. */
    static boolean fit(ServerLevel level, ServerSubLevel ship) {
        if (ship.isRemoved() || ship.getLevel() != level) return false;
        var pivot = ship.getPlot().getCenterBlock();
        var stays = new ArrayList<Stay>(2 * STAYS_PER_SIDE);
        for (int side = -1; side <= 1; side += 2) {
            // Pair in longitudinal order, allowing the builder to move hooks
            // along each rail without duplicating its X coordinates here.
            var deck = row(level, ship, pivot.offset(side * 22, 4, 0), Direction.UP);
            var beam = row(level, ship, pivot.offset(side * 21, 34, 0), Direction.DOWN);
            if (deck.size() != STAYS_PER_SIDE || beam.size() != STAYS_PER_SIDE) return false;
            for (int i = 0; i < STAYS_PER_SIDE; i++) stays.add(new Stay(deck.get(i), beam.get(i)));
        }

        // Never replace a player's rope or interpret a loading owner as an empty hook.
        var vacant = new ArrayList<Stay>();
        for (var stay : stays) {
            if (stay.empty()) vacant.add(stay);
            else if (!stay.linked(ship)) return false;
        }
        for (var stay : vacant) {
            // The same operation used by a creative player with a rope coupling.
            if (!stay.deck.getRopeHolder().createRope(stay.beam.getRopeHolder(), false)
                    || !stay.linked(ship)) return false;
        }
        LOG.info("Tidal Show: airship {} has {} rope stays ({} new)", ship.getUniqueId(), stays.size(), vacant.size());
        return true;
    }

    private static List<RopeConnectorBlockEntity> row(ServerLevel level, ServerSubLevel ship,
                                                      BlockPos origin, Direction facing) {
        var hooks = new ArrayList<RopeConnectorBlockEntity>(STAYS_PER_SIDE);
        for (int z = -25; z <= 25; z++) {
            var pos = origin.offset(0, 0, z);
            var state = level.getBlockState(pos);
            if (!connector(state)) continue;
            if (state.getValue(BlockStateProperties.FACING) != facing
                    || !(level.getBlockEntity(pos) instanceof RopeConnectorBlockEntity hook)
                    || hook.isRemoved() || hook.getRopeHolder() == null
                    || Sable.HELPER.getContaining(level, pos) != ship) return List.of();
            hooks.add(hook);
        }
        return hooks;
    }

    private record Stay(RopeConnectorBlockEntity deck, RopeConnectorBlockEntity beam) {
        boolean empty() {
            var a = deck.getRopeHolder();
            var b = beam.getRopeHolder();
            return !a.isAttached() && !b.isAttached() && a.getOwnedStrand() == null && b.getOwnedStrand() == null;
        }

        boolean linked(ServerSubLevel ship) {
            var a = deck.getRopeHolder();
            var b = beam.getRopeHolder();
            if (!a.isAttached() || !b.isAttached() || a.ownsRope() == b.ownsRope()) return false;
            var strand = (a.ownsRope() ? a : b).getOwnedStrand();
            // On reload the owner decodes its strand before its first tick
            // registers it in the level manager. The saved endpoints already
            // identify the rope even when both manager lookups return null.
            var registered = a.getAttachedStrand();
            if (strand == null || registered != b.getAttachedStrand()
                    || (registered != null && registered != strand)) return false;
            var start = a.ownsRope() ? deck : beam;
            var end = a.ownsRope() ? beam : deck;
            return matches(strand.getAttachment(RopeAttachmentPoint.START), ship, start)
                    && matches(strand.getAttachment(RopeAttachmentPoint.END), ship, end);
        }

        private static boolean matches(RopeAttachment attachment, ServerSubLevel ship, RopeConnectorBlockEntity hook) {
            return attachment != null && ship.getUniqueId().equals(attachment.subLevelID())
                    && hook.getBlockPos().equals(attachment.blockAttachment());
        }
    }
}
