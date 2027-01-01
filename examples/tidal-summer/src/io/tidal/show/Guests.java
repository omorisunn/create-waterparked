package io.tidal.show;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.DolphinModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Dolphin;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.omori_sunny.create_waterparked.content.registry.ModItems;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.ArrayList;

/**
 * Render-only cast. Its local animation clock starts upon entering a room.
 * Visitors never take seats, claim a flume or trigger nearby machinery.
 */
final class Guests {
    private static final double PI = Math.PI, TAU = 2 * PI;
    private static final int NONE = OverlayTexture.NO_OVERLAY;
    private static final int[] DYES = {0xffb42f, 0x32c0dd, 0xff7041, 0xd94453, 0x56c8a0, 0xe985c4};
    private static final double SCALE = .9375, HIP = .75 * SCALE;
    private static Guests cast;

    static void clear() {
        Guests old = cast;
        cast = null;
        if (old != null) {
            old.shared.close();
            old.fixed.values().forEach(ByteBufferBuilder::close);
        }
    }

    private static Guests current() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (cast == null || cast.level != mc.level) {
            clear();
            cast = new Guests(mc);
        }
        return cast;
    }

    static void rewind() {
        if (cast != null) cast.previous = Double.NaN;
    }

    static void render(RenderLevelStageEvent e, JsonArray actors, JsonArray rides, double seconds, boolean remote) {
        if (!Double.isFinite(seconds)) return;
        Guests guests = current();
        if (guests == null) return;
        guests.read(actors, rides);
        guests.draw(e, seconds, remote);
    }

    static void escort(RenderLevelStageEvent e, JsonArray tracks, double seconds) {
        if (!Double.isFinite(seconds) || tracks == null || tracks.size()==0) return;
        Guests guests = current();
        if (guests == null) return;
        if (tracks != guests.escortJson) {
            guests.escortJson = tracks;
            guests.escorts.clear();
            for (var entry : tracks) {
                JsonObject obj = entry.getAsJsonObject();
                if (obj.getAsJsonArray("points").size() < 2) continue;
                double hz = obj.get("hz").getAsDouble();
                double begin = obj.get("begin").getAsDouble();
                if (Double.isFinite(hz) && hz>0 && Double.isFinite(begin))
                    guests.escorts.add(new Escort(obj, begin, hz, guests.escorts.size()));
            }
        }
        guests.drawEscort(e,seconds);
    }

    private final Minecraft mc;
    private final ClientLevel level;
    private final PlayerModel<LivingEntity> human;
    private final DolphinModel<Dolphin> dolphin;
    private final ModelPart dolphinBody, tail, flukes;
    private final RenderType[] skins = new RenderType[16];
    private final ItemStack[] hulls = new ItemStack[DYES.length];
    private final RenderType cetacean;
    // Isolate the draw from pending block/entity batches in both renderers.
    private final ByteBufferBuilder shared = new ByteBufferBuilder(8192);
    private final LinkedHashMap<RenderType, ByteBufferBuilder> fixed = new LinkedHashMap<>();
    private final MultiBufferSource.BufferSource batch;
    private final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
    private final List<Actor> actors = new ArrayList<>();
    private final List<Ride> rides = new ArrayList<>();
    private final List<Escort> escorts = new ArrayList<>();
    private JsonArray actorsJson, ridesJson, escortJson;
    private double previous = Double.NaN;

    private Guests(Minecraft mc) {
        this.mc = mc;
        level = mc.level;
        human = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        human.young = false;
        dolphin = new DolphinModel<>(mc.getEntityModels().bakeLayer(ModelLayers.DOLPHIN));
        dolphinBody = dolphin.root().getChild("body");
        tail = dolphinBody.getChild("tail");
        flukes = tail.getChild("tail_fin");
        for (int i = 0; i < skins.length; i++) {
            skins[i] = RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath(
                    "tidalshow", "textures/visitor/" + i + ".png"));
            fixed.put(skins[i], new ByteBufferBuilder(16384));
        }
        cetacean = RenderType.entityCutoutNoCull(ResourceLocation.withDefaultNamespace("textures/entity/dolphin.png"));
        fixed.put(cetacean, new ByteBufferBuilder(8192));
        fixed.put(RenderType.cutout(), new ByteBufferBuilder(65536));
        batch = MultiBufferSource.immediateWithBuffers(fixed, shared);
        for (int i = 0; i < hulls.length; i++) {
            ItemStack hull = new ItemStack(ModItems.INSTANCE.getINFLATABLE_BOAT_1X2());
            hull.set(DataComponents.DYED_COLOR, new DyedItemColor(DYES[i], false));
            hulls[i] = hull;
        }
    }

    private enum Role { GUEST, GUARD, SWIM, DIVE, BOAT, DOLPHIN }

    private static Vec3 point(JsonArray p) {
        return new Vec3(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble());
    }

    private static final class Actor {
        final Role role;
        final Vec3 p, end, delta;
        final int seed, skin;
        final double time, period, phase, heading, distance;
        final AABB area;
        double swimOut = -1;

        Actor(JsonObject data) {
            role = switch (data.get("style").getAsString()) {
                case "lifeguard" -> Role.GUARD;
                case "swimmer" -> Role.SWIM;
                case "diver" -> Role.DIVE;
                case "boat" -> Role.BOAT;
                case "dolphin" -> Role.DOLPHIN;
                default -> Role.GUEST;
            };
            p = point(data.getAsJsonArray("p"));
            end = data.has("end") && data.get("end").isJsonArray() ? point(data.getAsJsonArray("end")) : p;
            delta = end.subtract(p);
            distance = delta.length();
            heading = delta.horizontalDistanceSqr() > 1e-6 ? Math.atan2(delta.x, delta.z)
                    : -Math.toRadians(data.get("yaw").getAsDouble());
            period = Math.max(.5, data.get("period").getAsDouble());
            time = data.get("time").getAsDouble();
            seed = data.get("seed").getAsInt();
            phase = Math.floorMod(seed * 0x9e3779b9, 65536) / 65536.0;
            skin = switch (role) {
                case GUARD -> 10 + Math.floorMod(seed, 2);
                case DIVE, SWIM -> 12 + Math.floorMod(seed, 4);
                default -> Math.floorMod(seed, 10);
            };
            area = new AABB(p, end).inflate(2.6, 3.6, 2.6)
                    .expandTowards(role == Role.DIVE ? new Vec3(Math.sin(heading)*16, 0, Math.cos(heading)*16) : Vec3.ZERO);
        }
    }

    /** Smooth the prescribed knots without overshooting a flat pool surface. */
    private static class Path {
        final Vec3[] points, slopes;
        final double[] arc;
        final boolean timed;
        final double length;
        final AABB area;

        private static double slope(double l, double r) {
            return l*r <= 0 ? 0 : 2*l*r/(l+r);
        }

        Path(JsonObject data, boolean timed) {
            this.timed = timed;
            JsonArray path = data.getAsJsonArray("points");
            int n = path.size();
            points = new Vec3[n];
            slopes = new Vec3[n];
            arc = new double[n];
            AABB box = null;
            for (int i = 0; i < n; i++) {
                Vec3 p = points[i] = point(path.get(i).getAsJsonArray());
                if (i > 0) arc[i] = timed ? i : arc[i-1] + Math.max(.001, p.distanceTo(points[i-1]));
                box = box == null ? new AABB(p,p) : box.minmax(new AABB(p,p));
            }
            length = arc[n-1];
            area = box.inflate(3);
            for (int i = 0; i < n; i++) {
                Vec3 a = i>0 ? points[i].subtract(points[i-1]).scale(1/(arc[i]-arc[i-1])) : null;
                Vec3 b = i+1<n ? points[i+1].subtract(points[i]).scale(1/(arc[i+1]-arc[i])) : null;
                slopes[i] = a == null ? b : b == null ? a :
                        new Vec3(slope(a.x,b.x), slope(a.y,b.y), slope(a.z,b.z));
            }
        }

        Vec3 at(double fraction) {
            double target = clamp(fraction) * length;
            int i = timed ? Math.min(points.length-2, (int)target) : 0;
            while (i+2 < points.length && arc[i+1] < target) i++;
            double d = arc[i+1]-arc[i], f = (target-arc[i])/d, g = 1-f;
            return points[i].lerp(points[i+1], ease(f))
                    .add(slopes[i].scale(d*f*g*g)).add(slopes[i+1].scale(-d*g*f*f));
        }
    }

    private static final class Ride extends Path {
        final double time, duration, impact;
        final int seed;

        Ride(JsonObject data) {
            super(data,data.has("impact"));
            time = data.get("time").getAsDouble();
            duration = Math.max(.1, data.get("duration").getAsDouble());
            impact = timed ? data.get("impact").getAsDouble() : duration;
            seed = data.get("seed").getAsInt();
        }
    }

    private static final class Escort extends Path {
        final double begin, end, hz, phase;

        Escort(JsonObject data, double begin, double hz, int index) {
            super(data,true);
            this.begin = begin;
            this.hz = hz;
            end = begin + length/hz;
            phase = index*2.399963;
        }
    }

    private void read(JsonArray people, JsonArray boats) {
        if (people == actorsJson && boats == ridesJson) return;
        actorsJson = people;
        ridesJson = boats;
        actors.clear();
        rides.clear();
        if (people != null) for (var o : people) actors.add(new Actor(o.getAsJsonObject()));
        if (boats != null) for (var o : boats) {
            JsonObject obj = o.getAsJsonObject();
            if (obj.getAsJsonArray("points").size() >= 2) rides.add(new Ride(obj));
        }
        previous = Double.NaN;
    }

    private static double clamp(double x) { return Math.max(0, Math.min(1, x)); }
    private static double ease(double x) { x = clamp(x); return x*x*(3-2*x); }
    private static float f(double x) { return (float)x; }

    private void draw(RenderLevelStageEvent e, double seconds, boolean remote) {
        // A secondary camera may render the same dive several times. Only
        // the main view advances landing cues or emits splash particles.
        double lastFrame = remote ? Double.NaN : previous;
        PoseStack ms = e.getPoseStack();
        Vec3 eye = e.getCamera().getPosition();
        double far = Math.min(96, Math.max(36, mc.options.getEffectiveRenderDistance()*16-4));
        double max = far*far;
        ms.pushPose();
        try {
            for (Actor actor : actors) {
                if (actor.area.distanceToSqr(eye)>max || !e.getFrustum().isVisible(actor.area)) continue;
                actor(ms, actor, eye, seconds, max, lastFrame);
            }
            for (Ride ride : rides) {
                if (ride.area.distanceToSqr(eye)>max || !e.getFrustum().isVisible(ride.area)) continue;
                ride(ms, ride, eye, seconds, max, lastFrame);
            }
        } finally {
            ms.popPose();
            batch.endBatch();
        }
        if (!remote) previous = seconds;
    }

    private boolean loaded() {
        return level.getChunkSource().hasChunk(sample.getX() >> 4, sample.getZ() >> 4);
    }

    private int light(Vec3 pos) {
        return light(pos, 7);
    }

    private int light(Vec3 pos, int fill) {
        sample.set(pos.x,pos.y+.35,pos.z);
        if (!loaded()) return LightTexture.pack(Math.max(8, fill),12);
        int packed = LevelRenderer.getLightColor(level, sample);
        return LightTexture.pack(Math.max(fill, LightTexture.block(packed)), LightTexture.sky(packed));
    }

    private static void start(PoseStack ms, Vec3 p, Vec3 eye, double heading) {
        ms.pushPose();
        ms.translate(p.x-eye.x,p.y-eye.y,p.z-eye.z);
        ms.mulPose(Axis.YP.rotation(f(heading)));
    }

    private void actor(PoseStack ms, Actor a, Vec3 eye, double seconds, double far, double lastFrame) {
        boolean moves = a.distance > .02;
        if (a.role == Role.DIVE && moves) {
            dive(ms,a,eye,seconds,far,lastFrame);
            return;
        }
        double heading = a.heading, step = 0;
        Vec3 pos = a.p;
        double clock = seconds + a.phase*13;
        if (moves) {
            // Keep a common race direction as the camera sweeps by the pool.
            boolean lane = a.role == Role.SWIM && a.distance > 25;
            double cycle = (seconds-a.time)/a.period + (lane ? .65 + .13*a.phase : 2*a.phase);
            cycle -= Math.floor(cycle*.5)*2;
            double t = 1 - Math.abs(1-cycle);
            // Mostly constant speed with a short, eased turn at each end.
            double ramp = Math.min(.17,.48/a.period);
            double u = t < ramp ? t*t/(2*ramp) :
                    t > 1-ramp ? 1-ramp - (1-t)*(1-t)/(2*ramp) : t-ramp/2;
            pos = a.p.lerp(a.end,clamp(u/(1-ramp)));
            step = clamp(Math.min(t,1-t)/ramp) * a.distance/a.period;
            double turn = ease((cycle-1+ramp*.85)/(ramp*1.7));
            if (cycle<ramp) turn=ease((ramp-cycle)/(2*ramp));
            if (cycle>2-ramp) turn=ease((2+ramp-cycle)/(2*ramp));
            heading += PI*turn;
        }
        double d2 = pos.distanceToSqr(eye);
        if (d2>far) return;
        boolean near = d2 < 45*45;
        int light = light(pos, a.role == Role.DOLPHIN ? 10 : 7);
        start(ms,pos,eye,heading);
        try {
            switch (a.role) {
                case DOLPHIN -> {
                    double pitch = moves ? -Math.atan2(a.delta.y,a.delta.horizontalDistance()) * Math.cos(heading-a.heading) : 0;
                    ms.translate(0,.16*Math.sin(clock*2.7),0);
                    ms.mulPose(Axis.XP.rotation(f(pitch-.09*Math.cos(clock*2.7))));
                    dolphin(ms,light,clock);
                }
                case BOAT -> {
                    ms.translate(0,-.15+.022*Math.sin(clock*3),0);
                    boat(ms,light,a.seed,clock,.027*Math.cos(clock*2.4),.03*Math.sin(clock*3.3),0,false,near);
                }
                case SWIM -> {
                    if (moves) {
                        double pitch = Math.atan2(a.delta.y, a.delta.horizontalDistance()) * Math.cos(heading-a.heading);
                        ms.translate(0,-.235+.025*Math.sin(clock*9),0);
                        swim(ms,light,a.skin,clock,PI*.5-pitch,near);
                    } else tread(ms,light,a.skin,clock,near);
                }
                default -> walk(ms,light,a,clock,step,near);
            }
        } finally {
            ms.popPose();
        }
    }

    private void ride(PoseStack ms, Ride r, Vec3 eye, double seconds, double far, double lastFrame) {
        double start = r.time - .5*r.duration;
        double age = seconds - start;
        if (r.timed && (age < 0 || age > r.duration)) return;
        double t = clamp(age/r.duration);
        Vec3 p = r.at(t);
        double landing = start + r.impact;
        Vec3 tangent = r.at(t+.012).subtract(r.at(t-.012));
        double heading = Math.atan2(tangent.x, tangent.z);
        double pitch = -Math.atan2(tangent.y, tangent.horizontalDistance());
        double roll = .04*Math.sin(14*t+r.seed);
        double slip = 0;
        if (r.timed) {
            // A side launch levels off on the water. Stagger the banking
            // and keep both passengers attached to the same hull.
            double settle = ease((seconds - landing + .065) / .19);
            pitch *= 1 - .93*settle;
            roll = (.058 + .043*Math.sin(r.seed*1.71))*Math.sin(PI*t) *
                Math.signum(Math.abs(tangent.x) > Math.abs(tangent.z) ? tangent.x : tangent.z) * (1 - settle);
        } else if (r==rides.getFirst()) {
            // Clear the wooden chute before the water curtain swings the raft
            // broadside. The centre of mass keeps following its ballistic arc.
            slip = Math.toRadians(36)*ease((t-.425)/.085)*ease((.87-t)/.24);
            double level = ease((1-t)/.032);
            pitch *= level;
            roll *= level;
            if (seconds>landing) {
                // Transfer the incoming horizontal velocity into a short glide
                // on the pool instead of freezing the bow below the surface.
                double q = clamp((seconds-landing)/.38);
                double drift = .38*q*(1-q+q*q/3)/(.012*r.duration);
                p = p.add(tangent.x*drift,-.085*Math.sin(PI*q),tangent.z*drift);
            }
        }
        double d = p.distanceToSqr(eye);
        if (d>far) return;
        start(ms,p,eye,heading);
        try {
            boat(ms,light(p, 12),r.seed,seconds,pitch,roll,slip,true,d<55*55);
        } finally {
            ms.popPose();
        }
        if (lastFrame<landing && seconds>=landing && seconds-landing<.25)
            splash(r.at(r.impact/r.duration),r.seed);
    }

    private void boat(PoseStack ms, int light, int seed, double clock, double pitch,
                      double roll, double slip, boolean tandem, boolean near) {
        ms.mulPose(Axis.XP.rotation(f(pitch)));
        ms.mulPose(Axis.ZP.rotation(f(roll)));
        if (slip!=0) ms.mulPose(Axis.YP.rotation(f(slip)));
        // Same unscaled item, bottom pivot and forward (+Z) axis as the mod's
        // RaftRenderer. Unlike an entity renderer this never creates a session.
        ms.pushPose();
        try {
            ms.translate(-.5,0,-1);
            mc.getItemRenderer().renderStatic(hulls[Math.floorMod(seed,hulls.length)], ItemDisplayContext.NONE,
                    light,NONE,ms,batch,level,seed);
        } finally {
            ms.popPose();
        }
        for (int i=0;i<(tandem?2:1);i++) {
            ms.pushPose();
            try {
                ms.translate(0,.25,tandem ? (i==0?5.5:-5.5)/16.0 : .04);
                neutral();
                human.head.yRot = f(.21*Math.sin(clock*1.6+i));
                human.head.xRot = f(-pitch*.34);
                human.rightLeg.setRotation(-1.47f,.20f,0);
                human.leftLeg.setRotation(-1.47f,-.20f,0);
                float arms = f(tandem && i==1 ? -2.65+.17*Math.cos(6*clock) : -.81+.065*Math.sin(3*clock));
                human.rightArm.setRotation(arms,0,tandem && i==1 ? .33f : .13f);
                human.leftArm.setRotation(arms,0,tandem && i==1 ? -.33f : -.13f);
                ms.mulPose(Axis.XP.rotation(f(.07+.025*Math.sin(clock*4+i))));
                body(ms,light,Math.floorMod(seed+3*i,10),HIP,near);
            } finally {
                ms.popPose();
            }
        }
    }

    private void drawEscort(RenderLevelStageEvent e, double seconds) {
        PoseStack ms = e.getPoseStack();
        Vec3 eye = e.getCamera().getPosition();
        double far = Math.min(96, Math.max(36, mc.options.getEffectiveRenderDistance()*16-4));
        boolean drew = false;
        try {
            for (Escort path : escorts) {
                if (seconds<path.begin || seconds>path.end || path.area.distanceToSqr(eye)>far*far) continue;
                double age = seconds-path.begin;
                double t = clamp(age*path.hz/path.length);
                Vec3 p = path.at(t);
                if (p.distanceToSqr(eye)>far*far ||
                        !e.getFrustum().isVisible(new AABB(p,p).inflate(1.6))) continue;

                // The nose leads the turn while the flukes finish the previous
                // stroke. Sample both sides for a smooth heading.
                double dt = Math.min(1, .106*path.hz/path.length);
                Vec3 in = p.subtract(path.at(t-dt)), out = path.at(t+dt).subtract(p);
                Vec3 v = in.add(out);
                double heading = Math.atan2(v.x,v.z);
                double pitch = -Math.atan2(v.y,v.horizontalDistance());
                double bank = (in.z*out.x-in.x*out.z) /
                        Math.max(.001,in.horizontalDistance()*out.horizontalDistance());
                double span = (clamp(t+dt)-clamp(t-dt))*path.length/path.hz;
                double effort = .55+.45*clamp(v.length()/Math.max(.001,span*9));
                double beat = 7.6*age+path.phase+.36*Math.sin(2.85*age+path.phase);
                double roll = -.52*Math.tanh(2.6*bank)+.07*Math.sin(.5*beat);
                start(ms,p,eye,heading);
                try {
                    ms.mulPose(Axis.XP.rotation(f(pitch)));
                    ms.mulPose(Axis.ZP.rotation(f(roll)));
                    drew = true;
                    dolphin(ms,light(p, 12),beat,effort,true);
                } finally {
                    ms.popPose();
                }
            }
        } finally {
            if (drew) batch.endBatch(cetacean);
        }
    }

    private void dolphin(PoseStack ms, int light, double time) {
        dolphin(ms,light,time*6.3,1,false);
    }

    private void dolphin(PoseStack ms, int light, double beat, double effort, boolean centered) {
        dolphinBody.xRot = f(centered ? -.085*effort*Math.cos(beat) : -.04-.06*Math.cos(beat));
        tail.xRot = f(-(centered?.245:.17)*effort*Math.cos(beat-.45));
        flukes.xRot = f(-(centered?.42:.31)*effort*Math.cos(beat-.93));
        ms.scale(1,-1,-1);
        if (centered) {
            // Vanilla's torso is centred at (0,-3.5,6.5) model pixels
            // relative to the moving shoulder pivot, not the feet.
            double c = Math.cos(dolphinBody.xRot), s = Math.sin(dolphinBody.xRot);
            ms.translate(0,(-dolphinBody.y+3.5*c+6.5*s)/16,
                    (-dolphinBody.z+3.5*s-6.5*c)/16);
        } else ms.translate(0,-1.5,0);
        dolphin.renderToBuffer(ms,batch.getBuffer(cetacean),light,NONE);
    }

    private void neutral() {
        human.head.resetPose();
        human.body.resetPose();
        human.rightArm.resetPose();
        human.leftArm.resetPose();
        human.rightLeg.resetPose();
        human.leftLeg.resetPose();
    }

    private void body(PoseStack ms, int light, int skin, double pivot, boolean near) {
        human.hat.visible = human.jacket.visible = near;
        human.leftSleeve.visible = human.rightSleeve.visible = near;
        human.leftPants.visible = human.rightPants.visible = near;
        if (near) {
            human.hat.copyFrom(human.head);
            human.jacket.copyFrom(human.body);
            human.leftSleeve.copyFrom(human.leftArm);
            human.rightSleeve.copyFrom(human.rightArm);
            human.leftPants.copyFrom(human.leftLeg);
            human.rightPants.copyFrom(human.rightLeg);
        }
        ms.translate(0,-pivot,0);
        ms.scale(f(SCALE),f(-SCALE),f(-SCALE));
        ms.translate(0,-1.501,0);
        human.renderToBuffer(ms,batch.getBuffer(skins[skin]),light,NONE);
    }

    private void walk(PoseStack ms, int light, Actor a, double t, double speed, boolean near) {
        neutral();
        double k = Math.min(.72,speed*.31);
        double gait = t*(4.8+Math.min(3,a.distance/a.period));
        double swing = k*Math.sin(gait);
        float breathe = f(.07+.035*Math.sin(t*2.7));
        human.head.yRot=f((a.role==Role.GUARD?.51:.26)*Math.sin(t*1.23));
        human.head.xRot=f(.08*Math.sin(t*1.8));
        human.body.yRot=f(.14*swing);
        human.leftLeg.xRot=f(swing);
        human.rightLeg.xRot=f(-swing);
        human.leftArm.setRotation(f(-swing*.78),0,-breathe);
        human.rightArm.setRotation(f(swing*.78),0,breathe);
        if (a.distance<.02 && a.role==Role.GUEST && Math.floorMod(a.seed,3)==0) {
            double wave = ease((Math.cos(t*.94)-.40)/.45);
            human.rightArm.xRot=f(-.38*wave);
            human.rightArm.zRot+=f(wave*(2.38+.31*Math.sin(t*9.5)));
        }
        ms.translate(0,HIP*(Math.cos(swing)-1)+.11*Math.abs(Math.sin(swing)),0);
        body(ms,light,a.skin,0,near);
    }

    private void tread(PoseStack ms, int light, int skin, double t, boolean near) {
        neutral();
        double stroke=t*3.4;
        human.rightArm.setRotation(-.52f,0,f(.94+.28*Math.sin(stroke)));
        human.leftArm.setRotation(-.52f,0,f(-.94-.28*Math.sin(stroke)));
        human.rightLeg.xRot=f(.35*Math.sin(stroke));
        human.leftLeg.xRot=-human.rightLeg.xRot;
        human.head.yRot=f(.32*Math.cos(t));
        ms.translate(0,-1.29+.05*Math.sin(stroke),0);
        body(ms,light,skin,0,near);
    }

    private void swim(PoseStack ms, int light, int skin, double t, double pitch, boolean near) {
        neutral();
        double phase = t*4.8;
        double stroke = phase % TAU;
        float kick = f(.17*Math.sin(phase*3));
        human.leftArm.setRotation(f(stroke),0,f(-.18-.13*Math.cos(phase)));
        human.rightArm.setRotation(f(stroke-PI),0,f(.18-.13*Math.cos(phase)));
        human.rightLeg.xRot=kick;
        human.leftLeg.xRot=-kick;
        human.head.xRot=f(-.60+.10*Math.sin(phase));
        human.head.yRot=f(.60*Math.pow(Math.max(0,Math.sin(phase*.5)),3));
        ms.mulPose(Axis.XP.rotation(f(pitch)));
        ms.mulPose(Axis.YP.rotation(f(.20*Math.sin(phase))));
        body(ms,light,skin,.94,near);
    }

    private void dive(PoseStack ms, Actor a, Vec3 eye, double seconds, double far, double lastFrame) {
        final double gravity=12.5, rise=3.25, pivot=.94;
        double age = seconds-a.time;
        double height = Math.max(0,a.p.y-a.end.y);
        double flight = (rise+Math.sqrt(rise*rise+2*gravity*height))/gravity;
        double u = clamp(1+age/flight);
        double t = u*flight;
        double stride = seconds+11*a.phase;
        double settling = 0;
        Vec3 p;
        if (age <= 0) {
            p = a.p.add(a.delta.x*u, pivot+rise*t-gravity*t*t*.5, a.delta.z*u);
        } else {
            if (a.swimOut<0) a.swimOut = runout(a);
            double swimTime = Math.max(1.5,a.swimOut/1.85);
            double w = clamp(age/swimTime);
            double d = a.swimOut*w*(1+w-w*w);
            settling = ease((age-swimTime+.58)/.58);
            double immerse = 1-Math.pow(1-clamp(age/.43),3);
            double surface = ease((age-.33)/.94);
            double y = pivot-2.08*immerse+.91*surface-.12*settling;
            p = a.end.add(d*Math.sin(a.heading),y,d*Math.cos(a.heading));
        }
        double d2 = p.distanceToSqr(eye);
        if (d2>far) return;
        if (lastFrame<a.time && age>=0 && age<.25) splash(a.end,a.seed);
        boolean near = d2 < 45*45;
        int light = light(p);
        start(ms,p,eye,a.heading);
        try {
            if (age>.76 && settling==0) {
                swim(ms,light,a.skin,stride,PI*.5,near);
                return;
            }
            if (settling>=1) {
                ms.translate(0,.35,0);
                tread(ms,light,a.skin,stride,near);
                return;
            }
            neutral();
            double pitch, roll=0;
            if (u==0) {
                double prep = ease((age+flight+.65)/.45);
                double jump = ease((age+flight+.24)/.24);
                double dip = prep*(1-jump);
                pitch = .29*dip;
                human.leftLeg.xRot=human.rightLeg.xRot=f(-pitch);
                human.leftArm.xRot=human.rightArm.xRot=f(.65*dip-3.02*jump);
                human.head.xRot=f(-pitch*.64+.06*Math.sin(stride*1.6));
            } else if (age<=0) {
                // High boards have time for a full somersault before the
                // half-turn into the water. The shallow board uses a pike.
                boolean full = height>=5;
                double tuck = ease((u-.12)/.2)*(1-ease((u-.62)/.24));
                pitch = PI*(full?3:1)*ease((u-.025)/.89);
                human.head.xRot=f(.37*tuck);
                human.rightLeg.xRot=human.leftLeg.xRot=f((full?-1.90:-1.12)*tuck);
                human.rightArm.xRot=human.leftArm.xRot=f(-3.02+(full?1.68:.93)*tuck);
                human.rightArm.zRot=f(-.24*tuck);
                human.leftArm.zRot=f(.24*tuck);
            } else {
                double entry = ease((age-.12)/.64);
                pitch = PI*(1-entry*.5)*(1-settling);
                double reach = ease((age-.35)/.41);
                // Lock the first and last swimming strokes to their boundary
                // poses. Otherwise crossing +/-pi mid-blend snaps the arms.
                double endTime = Math.max(1.5,a.swimOut/1.85);
                double phase = (a.time+11*a.phase+(settling>0 ? endTime-.58 : .76))*4.8;
                double stroke = phase%TAU;
                human.leftArm.xRot=reachAngle(stroke,reach,settling);
                human.rightArm.xRot=reachAngle(stroke-PI,reach,settling);
                double lift = reach*(1-settling);
                double paddle = settling*(.94+.28*Math.sin(stride*3.4));
                human.leftArm.zRot=f(-lift*(.18+.13*Math.cos(phase))-paddle);
                human.rightArm.zRot=f(lift*(.18-.13*Math.cos(phase))+paddle);
                human.head.xRot=f(entry*(1-settling)*(-.60+.10*Math.sin(phase)));
                human.head.yRot=f(lift*.60*Math.pow(Math.max(0,Math.sin(phase*.5)),3)+settling*.32*Math.cos(stride));
                human.rightLeg.xRot=f(lift*.17*Math.sin(phase*3)+settling*.35*Math.sin(stride*3.4));
                human.leftLeg.xRot=-human.rightLeg.xRot;
                roll = .20*lift*Math.sin(phase);
            }
            ms.mulPose(Axis.XP.rotation(f(pitch)));
            if (roll!=0) ms.mulPose(Axis.YP.rotation(f(roll)));
            body(ms,light,a.skin,pivot,near);
        } finally {
            ms.popPose();
        }
    }

    private static float reachAngle(double stroke, double reach, double settle) {
        return f(-3.02+reach*Math.IEEEremainder(stroke+3.02,TAU)
                +settle*Math.IEEEremainder(-.52-stroke,TAU));
    }

    /** One bounded probe after splashdown. Stop before the next wall or pier. */
    private double runout(Actor a) {
        double dx=Math.sin(a.heading), dz=Math.cos(a.heading);
        for (double d=.5;d<=16;d+=.5) {
            sample.set(a.end.x+d*dx,a.end.y-.5,a.end.z+d*dz);
            if (!loaded() || !level.getFluidState(sample).is(FluidTags.WATER))
                return Math.max(0,d-1.65);
        }
        return 15;
    }

    /** Edge-triggered on the film clock, including during low frame rates. */
    private void splash(Vec3 hit, int seed) {
        for (int i=0;i<22;i++) {
            double angle = i*2.399963 + seed*.135;
            double x = Math.sin(angle), z = Math.cos(angle);
            double r = .09+.045*(i%7);
            level.addParticle(ParticleTypes.SPLASH, hit.x+x*r,hit.y-.04,hit.z+z*r,
                    x*r*.45,.18+.045*(i%5),z*r*.45);
            if (i%3==0) level.addParticle(ParticleTypes.BUBBLE,
                    hit.x+x*r,hit.y-.48,hit.z+z*r,x*.02,.09,z*.02);
        }
    }
}
