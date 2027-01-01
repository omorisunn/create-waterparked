package io.tidal.show;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.omori_sunny.create_waterparked.client.SlideClientSession;
import net.omori_sunny.create_waterparked.client.ReplayBridge;
import net.omori_sunny.create_waterparked.client.SlideSableOrientation;
import net.omori_sunny.create_waterparked.client.portal.PortalRenderer;

@EventBusSubscriber(modid="tidalshow", value=Dist.CLIENT)
public final class ClientDirector {
    private static Director stage;
    private static Score scenery;
    private static ReelCue cue;
    private static ReelCue.Clock replayClock = new ReelCue.Clock();
    private static boolean attempted;
    private static int lastSaved = -1, generation, previousStamp = -1;
    private static int previousGeneration = -1;
    private static double previousTime = -1;
    private static SceneProps props;
    private static Score.Room room;
    private static boolean wasHidden, wasFree, riding;
    private static int guide, reset;
    private static double entered;
    private static final ScenicLook look = new ScenicLook();

    private static boolean allowed(Minecraft mc, Director d) {
        return d != null && mc.level != null && mc.player != null && mc.getSingleplayerServer() == d.server &&
            mc.player.getUUID().equals(d.owner) && mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
    }

    private static void restore(Minecraft mc) {
        if (stage != null) mc.options.hideGui = wasHidden;
        stage = null;
        cue = null;
        replayClock = new ReelCue.Clock();
        scenery = null;
        lastSaved = previousStamp = previousGeneration = -1;
        previousTime = -1;
        attempted = false;
        props = null;
        room = null;
        riding = false;
        look.clear();
        Guests.clear();
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        restore(Minecraft.getInstance());
    }

    // ReForgedPlay uses the game's current HUD flag when it exports a
    // spectated player. Keep both hands out of this film even when the
    // editor is open. Never change F1, the camera or other recordings.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void filmHands(RenderHandEvent event) {
        if (stage != null || cue == null || scenery == null) return;
        var mc = Minecraft.getInstance();
        if (mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() != mc.player
            && mc.getCameraEntity() instanceof net.minecraft.world.entity.player.Player
            && SlideClientSession.isReplayView()) event.setCanceled(true);
    }

    static void receive(ReelCue next) {
        if (!next.valid() || stage != null || !SlideClientSession.isReplayView() || ReplayBridge.timestamp() < 0) return;
        if (!attempted) {
            attempted = true;
            try {
                var local = Score.packaged();
                if (local != null && local.scenery == next.scene()) {
                    scenery = local;
                    props = new SceneProps(local);
                    Director.LOG.info("Tidal Show replay: {} visitors, {} rides", local.actors.size(), local.rides.size());
                } else {
                    Director.LOG.warn("This replay needs its matching Tidal Show scenery.");
                }
            } catch (Exception error) {
                Director.LOG.warn("Tidal Show replay scenery unavailable", error);
            }
        }
        if (scenery != null && scenery.scenery == next.scene() && next.room() < scenery.rooms.size())
            cue = next;
    }

    private static void record(Minecraft mc, double time, Vec3 rider) {
        int tick = mc.player.tickCount;
        if (tick == lastSaved || mc.isPaused()) return;
        lastSaved = tick;
        var recorder = ReplayBridge.recorder();
        if (recorder == null) return;
        int stamp = ReplayBridge.duration(recorder);
        if (stamp >= 0) ReplayBridge.save(recorder, new ReelCue(scenery.scenery, generation,
            scenery.rooms.indexOf(room), stamp, (int)Math.round(time * 1000), rider));
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre e) {
        var mc = Minecraft.getInstance();
        var d = Director.active;
        if (!allowed(mc,d)) {
            if (stage != null || (attempted && !SlideClientSession.isReplayView())) restore(mc);
            return;
        }
        if (d != stage) {
            restore(mc);
            stage = d;
            wasHidden = mc.options.hideGui;
            guide = 0;
            reset = -1;
            scenery = d.score;
            props = new SceneProps(scenery);
        }
        boolean live = SlideClientSession.isSliding();
        if (reset != d.reset || (live && !riding)) {
            generation++;
            props.rewind();
            Guests.rewind();
            room = null;
        }
        if (reset != d.reset || wasFree != d.free) {
            // Start in a clean view and let F1 remain usable thereafter.
            mc.options.hideGui = !d.free || wasHidden;
            wasFree = d.free;
            reset = d.reset;
        }
        if (d.guide != guide && mc.screen == null) {
            guide = d.guide;
            mc.setScreen(new GuideScreen());
        }
        riding = live;
        if (!automatic(mc)) look.clear();
    }

    private static boolean automatic(Minecraft mc) {
        return stage != null && mc.player != null && mc.getCameraEntity() == mc.player &&
            stage.camera && riding && mc.options.getCameraType().isFirstPerson();
    }

    private static boolean main(Camera c) {
        return c == Minecraft.getInstance().gameRenderer.getMainCamera() && !PortalRenderer.INSTANCE.getRendering();
    }

    private static boolean worldCamera(Camera c) {
        return scenery != null && (main(c) || PortalRenderer.INSTANCE.getVirtualEye() != null);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void angles(ViewportEvent.ComputeCameraAngles e) {
        var mc = Minecraft.getInstance();
        if (!automatic(mc) || !main(e.getCamera()) || mc.level == null) return;
        var view = SlideClientSession.rideView((float)e.getPartialTick());
        if (view == null) return;
        // Time sync packets can change gameTime while the local camera keeps moving.
        double now = (mc.player.tickCount + e.getPartialTick()) / 20.;
        look.update(stage.score, view, now, e.getYaw(), e.getPitch());
        e.setYaw(look.yaw(e.getYaw()));
        e.setPitch(look.pitch(e.getPitch()));
        // The normal body-bank quaternion and a cinematic bank would
        // otherwise be applied on top of one another in the same pass.
        SlideSableOrientation.update(mc.player, 0, view.getForward());
        e.setRoll(look.roll());
        SlideClientSession.adoptView(e.getYaw(), e.getPitch(), e.getRoll());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void zoom(ViewportEvent.ComputeFov e) {
        if (automatic(Minecraft.getInstance()) && main(e.getCamera()) && e.usedConfiguredFov())
            e.setFOV(look.zoom(e.getFOV()));
    }

    @SubscribeEvent
    public static void water(ViewportEvent.RenderFog e) {
        if (!worldCamera(e.getCamera()) || e.getType() != FogType.WATER) return;
        e.setNearPlaneDistance(-4);
        e.setFarPlaneDistance(Math.min(102, Minecraft.getInstance().options.getEffectiveRenderDistance()*15));
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void hue(ViewportEvent.ComputeFogColor e) {
        var camera = e.getCamera();
        if (!worldCamera(camera)) return;
        Vec3 eye = PortalRenderer.INSTANCE.getVirtualEye();
        if (eye == null) eye = camera.getPosition();
        var fluid = camera.getFluidInCamera();
        if (fluid == FogType.NONE && scenery.near("factory", eye, 36)) {
            e.setRed(.24f);
            e.setGreen(.32f);
            e.setBlue(.35f);
        }
        if (fluid != FogType.WATER) return;
        float deep = scenery.near("ocean", eye, 18) ? 1 : 0;
        e.setRed(.026f);
        e.setGreen(Mth.lerp(deep,.47f,.30f));
        e.setBlue(Mth.lerp(deep,.66f,.49f));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || scenery == null || props == null) return;
        var mc = Minecraft.getInstance();
        boolean remote = PortalRenderer.INSTANCE.getRendering();
        if (mc.level == null || mc.player == null || (!remote && !main(e.getCamera()))) return;
        double time;
        Vec3 rider;
        int stamp = -1;
        if (stage != null) {
            double now = (mc.player.tickCount + e.getPartialTick().getGameTimeDeltaPartialTick(false)) / 20.;
            if (!remote) {
                var current = scenery.room(e.getCamera().getPosition());
                if (current != room) {
                    room = current;
                    entered = now;
                    Guests.rewind();
                }
            }
            time = Math.max(0, now-entered);
            rider = riding ? e.getCamera().getPosition() : null;
            if (!remote) record(mc, time, rider);
        } else {
            // The editor may fly away, spectate a different player or scrub
            // backwards. Only the recorded room controls the actors' clock.
            var frame = cue;
            if (frame == null) return;
            stamp = ReplayBridge.timestamp();
            if (stamp < 0) return;
            time = replayClock.time(frame, stamp);
            if (time < 0) {
                // The gate follows the attachment recorded in the world,
                // even if a seek has not delivered a fresh actor cue yet.
                props.render(e, null, remote, stamp);
                return;
            }
            var current = frame.room() < 0 ? null : scenery.rooms.get(frame.room());
            boolean cut = frame.generation() != previousGeneration || stamp < previousStamp || stamp - previousStamp > 450;
            if (!remote) {
                if (cut) props.rewind();
                if (cut || current != room || time < previousTime - .1) Guests.rewind();
                previousTime = time;
                previousStamp = stamp;
                previousGeneration = frame.generation();
                room = current;
            }
            rider = cut ? null : frame.rider();
        }
        props.render(e, rider, remote, stamp);
        Guests.render(e, scenery.actors, scenery.rides, time, remote);
        if (room != null && room.name().equals("ocean")) Guests.escort(e, scenery.pods, time);
    }
}
