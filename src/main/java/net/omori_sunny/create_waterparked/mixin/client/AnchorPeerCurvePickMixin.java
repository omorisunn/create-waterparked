package net.omori_sunny.create_waterparked.mixin.client;
// Mixin: radius-aware coaster curve pick + fake ghost block hit for the slide.

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalFloatRef;
import com.simibubi.create.content.trains.track.BezierConnection;
import dev.silvergold.simulatedcoasters.client.track.AnchorPeerCurveHit;
import dev.silvergold.simulatedcoasters.client.track.AnchorPeerCurvePick;
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths;
import net.createmod.catnip.data.Couple;
import net.omori_sunny.create_waterparked.client.editor.WaterslideGhostPlacement;
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit;
import net.omori_sunny.create_waterparked.config.ModConfig;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.Objects;
import java.util.Optional;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnchorPeerCurvePick.class)
public abstract class AnchorPeerCurvePickMixin {

    private static final float RADIUS_PADDING = 0.45f;

    @Inject(method = "refineAfterCreatePass", at = @At("TAIL"))
    private static void waterslide$ghostHitAfterRefine(Minecraft mc, CallbackInfo ci) {
        try {
            net.minecraft.world.phys.BlockHitResult hit = WaterslideGhostPlacement.fakeGhostHit(mc);
            if (hit != null) {
                mc.hitResult = hit;
                AnchorPeerCurveHit.clear();
            }
        } catch (Throwable t) {
            net.omori_sunny.create_waterparked.CreateWaterparked.INSTANCE.getLOGGER().warn(
                "[WaterslideGhostHit] refine pass failed", t
            );
        }
    }

    // secondary() builds a fresh connection, discarding its bounds, step table
    // and Coasters' parallel frames on every pick. Reuse an exact, loaded twin
    // only. Peers can temporarily disagree during edits and chunk transitions.
    @WrapOperation(method = "refineAfterCreatePass", require = 0, at = @At(
        value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/track/BezierConnection;secondary()"
            + "Lcom/simibubi/create/content/trains/track/BezierConnection;"
    ))
    private static BezierConnection waterslide$primary(BezierConnection raw, Operation<BezierConnection> original) {
        if (raw.isPrimary() || !WaterslideTrackMaterials.isWaterslide(raw)) return original.call(raw);
        Level level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(raw.bePositions.getSecond()) instanceof WaterslideAnchorBlockEntity peer &&
            !peer.isRemoved()) {
            BezierConnection primary = peer.getAnchorPeerCurvesView().get(raw.bePositions.getFirst());
            if (primary != null && primary.isPrimary() && primary.getMaterial() == raw.getMaterial() &&
                primary.hasGirder == raw.hasGirder && waterslide$reversed(raw.bePositions, primary.bePositions) &&
                waterslide$reversed(raw.starts, primary.starts) && waterslide$reversed(raw.axes, primary.axes) &&
                waterslide$reversed(raw.normals, primary.normals) && waterslide$reversed(raw.smoothing, primary.smoothing) &&
                waterslide$sameHandles(raw, primary))
                return primary;
        }
        return original.call(raw);
    }

    @Unique
    private static boolean waterslide$sameHandles(BezierConnection a, BezierConnection b) {
        // Coasters can give one endpoint a temporary drag preview. Lengths
        // are in canonical block order even when the curves run in reverse.
        Couple<Double> left = CoasterPeerCurveHandleLengths.getCanonicalLengths(a);
        Couple<Double> right = CoasterPeerCurveHandleLengths.getCanonicalLengths(b);
        return left == right || left != null && right != null &&
            Objects.equals(left.getFirst(), right.getFirst()) && Objects.equals(left.getSecond(), right.getSecond());
    }

    @Unique
    private static boolean waterslide$reversed(Couple<?> a, Couple<?> b) {
        if (a == null || b == null) return a == b;
        return Objects.equals(a.getFirst(), b.getSecond()) && Objects.equals(a.getSecond(), b.getFirst());
    }

    @WrapOperation(
        method = "refineAfterCreatePass",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;contains(Lnet/minecraft/world/phys/Vec3;)Z"
        )
    )
    private static boolean waterslide$curveContains(
        AABB box,
        Vec3 vec,
        Operation<Boolean> original,
        @Local(name = "bc") BezierConnection bc,
        @Share("waterslideStart") LocalFloatRef start,
        @Share("waterslideEnd") LocalFloatRef end
    ) {
        // Every candidate passes contains() before either clip. Scope the
        // preview radii to this pick so dragging a handle updates immediately.
        Level level = Minecraft.getInstance().level;
        if (level == null || !WaterslideTrackMaterials.isWaterslide(bc)) {
            start.set(0f); // Slide radii are strictly positive.
            return original.call(box, vec);
        }
        float fallback = ModConfig.INSTANCE.defaultSlideRadius();
        start.set(WaterslideRadiusEdit.INSTANCE.radiusAt(level, bc.bePositions.getFirst(), fallback));
        end.set(WaterslideRadiusEdit.INSTANCE.radiusAt(level, bc.bePositions.getSecond(), fallback));
        return original.call(inflateByRadius(box, start.get(), end.get()), vec);
    }

    @WrapOperation(
        method = "refineAfterCreatePass",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;clip(Lnet/minecraft/world/phys/Vec3;"
                + "Lnet/minecraft/world/phys/Vec3;)Ljava/util/Optional;",
            ordinal = 0
        )
    )
    private static Optional<Vec3> waterslide$curveClip(
        AABB box,
        Vec3 from,
        Vec3 to,
        Operation<Optional<Vec3>> original,
        @Share("waterslideStart") LocalFloatRef start,
        @Share("waterslideEnd") LocalFloatRef end
    ) {
        return original.call(inflateByRadius(box, start.get(), end.get()), from, to);
    }

    @WrapOperation(
        method = "refineAfterCreatePass",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;clip(Lnet/minecraft/world/phys/Vec3;"
                + "Lnet/minecraft/world/phys/Vec3;)Ljava/util/Optional;",
            ordinal = 1
        )
    )
    private static Optional<Vec3> waterslide$segmentClip(
        AABB box,
        Vec3 from,
        Vec3 to,
        Operation<Optional<Vec3>> original,
        @Share("waterslideStart") LocalFloatRef start,
        @Share("waterslideEnd") LocalFloatRef end,
        @Local(name = "t1") float t1
    ) {
        if (start.get() <= 0f) return original.call(box, from, to);
        float half = Mth.lerp(t1, start.get(), end.get()) + RADIUS_PADDING;
        return new AABB(-half, -half, -half, half, half, half).clip(from, to);
    }

    private static AABB inflateByRadius(AABB box, float start, float end) {
        return start <= 0f ? box : box.inflate(Math.max(start, end) + RADIUS_PADDING);
    }
}
