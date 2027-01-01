package io.tidal.show;

import com.mojang.logging.LogUtils;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController;
import org.slf4j.Logger;

/** Stage machinery for the local map owner. The park keeps running on foot. */
public final class Director {
    static final Logger LOG = LogUtils.getLogger();
    static volatile Director active;
    final MinecraftServer server;
    final Score score;
    final Waterworks works;
    final Harbour harbour;
    volatile UUID owner;
    volatile boolean camera, free;
    volatile int guide, reset;

    Director(MinecraftServer server, Score score) {
        this.server = server;
        this.score = score;
        works = new Waterworks(score);
        harbour = score.near("skyport", Vec3.atCenterOf(Harbour.CLOUD.above(60)), 1) &&
            score.near("coastline", Vec3.atCenterOf(Harbour.RAIL.offset(8, 52, 80)), 1)
            ? new Harbour(server.overworld()) : null;
    }

    @SubscribeEvent
    public static void open(ServerStartedEvent e) {
        active = null;
        var server = e.getServer();
        if (!server.isSingleplayer()) return;
        try {
            var score = Score.load(server.getWorldPath(LevelResource.ROOT).resolve("tidal-show.json"));
            if (score != null) {
                active = new Director(server, score);
                LOG.info("Tidal Show: {} sets, {} visitors, {} machines",
                    score.rooms.size(), score.actors.size(), score.machines.size());
            }
        } catch (Exception ex) {
            LOG.error("Cannot open the Tidal Show scenery data", ex);
        }
    }

    @SubscribeEvent
    public static void close(ServerStoppingEvent e) {
        if (active != null && active.server == e.getServer()) {
            if (active.harbour != null) active.harbour.close();
            active = null;
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre ev) {
        var d = active;
        if (d == null || d.server != ev.getServer()) return;
        UUID host = d.owner;
        if (host == null) {
            var profile = d.server.getSingleplayerProfile();
            if (profile == null) return;
            host = profile.getId();
        }
        var p = d.server.getPlayerList().getPlayer(host);
        if (d.harbour != null) d.harbour.step(p);
        if (p == null || p.serverLevel() != d.server.overworld()) return;
        if (d.owner == null) {
            d.owner = host;
            d.free = p.isCreative();
            d.server.getCommands().sendCommands(p);
        }
        d.works.step(p.serverLevel(), p);
    }

    private void leaveSlide(ServerPlayer p) {
        PlayerSlideController.INSTANCE.cancelSlide(p);
        p.stopRiding();
    }

    private int reset(ServerPlayer p) {
        leaveSlide(p);
        free = false;
        var world = server.overworld();
        p.setGameMode(GameType.ADVENTURE);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
        p.setAirSupply(p.getMaxAirSupply());
        p.teleportTo(world, -29.5, 81, -7.5, -71, 5);
        p.setYHeadRot(-71);
        p.setYBodyRot(-71);
        for (int z = -4; z <= -3; z++) {
            var at = new BlockPos(-18, 81, z);
            var state = world.getBlockState(at);
            if (state.getBlock() instanceof DoorBlock door && state.getValue(DoorBlock.OPEN))
                door.setOpen(p, world, state, at, false);
        }
        world.setDayTime(4400);
        works.reset();
        if (harbour != null) harbour.reset();
        ++reset;
        return 1;
    }

    private int pier(ServerPlayer p, boolean rail) {
        if (harbour == null) return 0;
        leaveSlide(p);
        var start = harbour.open(rail);
        free = false;
        p.setGameMode(GameType.ADVENTURE);
        p.setDeltaMovement(Vec3.ZERO);
        p.setAirSupply(p.getMaxAirSupply());
        p.fallDistance = 0;
        float yaw = rail ? -180 : -90;
        p.teleportTo(server.overworld(), start.getX()+.5, start.getY(), start.getZ()+.5, yaw, rail ? 15 : 7);
        p.setYHeadRot(yaw);
        p.setYBodyRot(yaw);
        ++reset;
        return 1;
    }

    private static Director forSource(CommandSourceStack s) {
        var d = active;
        var p = s.getPlayer();
        return d != null && p != null && p.getServer() == d.server &&
            p.getUUID().equals(d.owner) && s.getLevel() == d.server.overworld() ? d : null;
    }

    private static int camera(CommandSourceStack s, Boolean enabled) {
        var d = forSource(s);
        if (d == null) return 0;
        d.camera = enabled == null ? !d.camera : enabled;
        return 1;
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent e) {
        var root = Commands.literal("tidal").requires(s -> s.hasPermission(2) && forSource(s) != null);
        root.then(Commands.literal("camera")
            .executes(ctx -> camera(ctx.getSource(), null))
            .then(Commands.literal("on").executes(ctx -> camera(ctx.getSource(), true)))
            .then(Commands.literal("off").executes(ctx -> camera(ctx.getSource(), false))));
        for (String k : new String[]{"reset", "free", "guide", "sky", "train"}) {
            root.then(Commands.literal(k).executes(ctx -> {
                var d = forSource(ctx.getSource());
                if (d == null) return 0;
                var p = ctx.getSource().getPlayerOrException();
                switch (k) {
                    case "sky", "train" -> { return d.pier(p, k.equals("train")); }
                    case "reset" -> { return d.reset(p); }
                    case "free" -> {
                        d.leaveSlide(p);
                        d.free = true;
                        p.setGameMode(GameType.CREATIVE);
                        p.getAbilities().flying = true;
                        p.onUpdateAbilities();
                    }
                    case "guide" -> d.guide++;
                }
                return 1;
            }));
        }
        e.getDispatcher().register(root);
    }
}
