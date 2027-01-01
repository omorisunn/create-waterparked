package io.tidal.show;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity;
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager;
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortInventory;
import net.omori_sunny.create_waterparked.game.flow.api.CargoPort;
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey;
import net.omori_sunny.create_waterparked.game.flow.api.ServerFlowViews;
import net.omori_sunny.create_waterparked.game.flow.api.SlideCargoApi;
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey;
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation;

/** Return a single item from a passive collector to the crown of its own
 * pipe. The mod owns injection, movement, crossing detection, collection,
 * synchronization and saving. No tick-time replacement stock or entities. */
final class Freight {
    private record End(CargoPort port, PortInventory inventory, long run) {}

    private static End port(ServerLevel level, FlowSpaceKey.Main space, BlockPos pos,
                            int sign, boolean inlet) {
        if (!level.isLoaded(pos) ||
                !(level.getBlockEntity(pos) instanceof SlideAttachmentBlockEntity be) ||
                be.getBindingRev() != pos.asLong()) return null;
        var entry = be.getEntry();
        if (entry == null) return null;
        var inventory = be.getBehaviour(PortInventory.Companion.getTYPE());
        if (inventory == null || inventory.getInput() != inlet ||
                inventory.getStatus().equals("fault") ||
                (!inlet && !inventory.outputName().equals("passive"))) return null;

        // Ports are tied to both the current geometry and the exact arc
        // distance registered by SlideAttachmentManager.updatePorts.
        var request = new SlideEdgeKey(space, entry.getCurveA(), entry.getCurveB(), 0);
        var field = ServerFlowViews.INSTANCE.field(request);
        if (field == null || field.getEdge().getPrimaryStart() != request.getPrimaryStart()) return null;
        Double arc = ServerWaterSimulation.INSTANCE.arcAt(field.getEdge(), entry.getT());
        if (arc == null || arc <= 0 || arc >= field.getLength()) return null;
        var wet = field.sample(arc);
        if (wet == null || wet.getFlowSign() != sign) return null;
        Double speed = wet.signedSpeedAt(arc);
        if (speed == null || speed * sign < .05) return null;
        var port = new CargoPort(field.getEdge(), arc, pos.asLong(),
                field.getGeometryRev(), be.getBindingRev());
        if (!SlideAttachmentManager.INSTANCE.livePort(level, port)) return null;
        return new End(port, inventory, wet.getRunId());
    }

    /** Called inside Waterworks.step's existing four-tick station loop. */
    static void step(ServerLevel level, Score.Station route, int tick) {
        int period = Math.max(3, route.speed()/4);
        if (Math.floorMod(tick/4 + route.start().hashCode(), period) != 0) return;
        var service = SlideCargoApi.getCurrent();
        if (service == null || !level.getServer().isSameThread()) return;
        int sign = Integer.signum(route.length());
        var space = new FlowSpaceKey.Main(ServerWaterSimulation.INSTANCE.epochFor(level),
                level.dimension().location());
        End in = port(level, space, route.start(), sign, true);
        if (in == null) return;
        End out = port(level, space, route.end(), sign, false);
        if (out == null || out.run() != in.run()) return;

        // Slot zero begins with a finite stock of identical blocks. Vanilla
        // stacking puts the returning blocks back in that same slot. Never
        // withdraw items belonging to a different filter or to another line.
        var storage = out.inventory().getExternal();
        var probe = storage.extractItem(0, 1, true);
        if (probe.isEmpty() || storage.getStackInSlot(0).getCount() > Math.abs(route.length()) ||
                !BuiltInRegistries.ITEM.getKey(probe.getItem()).toString().equals(route.item())) return;
        if (!accepted(in.inventory().receive(probe, true)) ||
                !accepted(out.inventory().receive(probe, true)) ||
                !service.inject(in.port(), probe, true).isEmpty()) return;

        var stock = storage.extractItem(0, 1, false);
        if (stock.isEmpty()) return;
        ItemStack rest = service.inject(in.port(), stock, false);
        if (!rest.isEmpty()) out.inventory().receive(rest, false);
    }

    private static boolean accepted(ItemStack rest) {
        return rest != null && rest.isEmpty();
    }
}
