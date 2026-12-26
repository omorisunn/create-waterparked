package net.omori_sunny.create_waterparked.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit;
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths;
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity;
import net.omori_sunny.create_waterparked.config.ModConfig;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlock;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials;
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract;
import net.omori_sunny.create_waterparked.game.SlideEditFailure;
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement;
import net.omori_sunny.create_waterparked.network.WaterslideHandleEditPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// allow waterslide in the bezier editor
@Mixin(CoasterBezierHandleEdit.class)
public abstract class CoasterBezierHandleEditMixin {

    @Shadow private static void applyPreviewResult(ServerLevel level, CoasterBezierHandleEdit.PreviewResult preview) {
        throw new AssertionError();
    }

    // Never let a packet load an unknown chunk just to determine what kind of anchor is there.
    @Unique
    private static WaterslideAnchorBlockEntity waterslide$loaded(ServerPlayer player, BlockPos pos, CallbackInfo ci) {
        ServerLevel level = player.serverLevel();
        if (!level.hasChunkAt(pos)) {
            ci.cancel();
            return null;
        }
        if (level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be) return be;
        if (level.getBlockState(pos).getBlock() instanceof WaterslideAnchorBlock) {
            ci.cancel();
            SlideEditFailure.MISSING.reject(player);
        }
        return null;
    }

    @Inject(method = "commitLift", at = @At("HEAD"), cancellable = true)
    private static void waterslide$preflightLift(ServerPlayer player, BlockPos pos, Vec3 target, CallbackInfo ci) {
        ServerLevel level = player.serverLevel();
        var be = waterslide$loaded(player, pos, ci);
        if (be == null) return;
        ci.cancel();
        if (!WaterslideHandleEditPayload.canEdit(player, be, target, false)) return;
        Float lift = CoasterBezierHandleEdit.computeLiftBlocksFromVirtualTarget(level, pos, target);
        if (lift == null || !Float.isFinite(lift)) {
            SlideEditFailure.INVALID.reject(player);
            return;
        }
        // CCS normally sets the field, recalculates, then rolls back on failure. Publish the exact checked curves instead.
        var preview = CoasterBezierHandleEdit.computeLiftPreview(level, pos, target);
        if (!WaterslideTrackPlacement.canCommitPreview(player, be, preview, false)) return;
        be.setLiftBlocks(lift);
        applyPreviewResult(level, preview);
        player.displayClientMessage(CoasterBezierHandleEdit.liftMetersComponent(lift).withColor(0xffdd55), true);
    }

    @Inject(method = "commitTilt", at = @At("HEAD"), cancellable = true)
    private static void waterslide$preflightTilt(ServerPlayer player, BlockPos pos, Vec3 target, CallbackInfo ci) {
        var be = waterslide$loaded(player, pos, ci);
        if (be == null) return;
        ci.cancel();
        if (!WaterslideHandleEditPayload.canEdit(player, be, target, false)) return;
        ServerLevel level = player.serverLevel();
        Double bank = CoasterBezierHandleEdit.computeJointBankRadiansFromVirtualTarget(level, pos, target);
        if (bank == null || !Float.isFinite(bank.floatValue())) {
            SlideEditFailure.INVALID.reject(player);
            return;
        }
        var preview = CoasterBezierHandleEdit.computeTiltPreview(level, pos, target);
        if (!WaterslideTrackPlacement.canCommitPreview(player, be, preview, false)) return;
        be.setJointBankRadians(bank.floatValue());
        applyPreviewResult(level, preview);
        player.displayClientMessage(CoasterBezierHandleEdit.jointBankDegreesComponent(bank).withColor(0xffdd55), true);
    }

    @Inject(method = "commit", at = @At("HEAD"), cancellable = true)
    private static void waterslide$preflightTangent(ServerPlayer player, BlockPos host, BlockPos remote,
                                                    int endpoint, Vec3 offset, CallbackInfo ci) {
        var from = waterslide$loaded(player, host, ci);
        if (from == null) return;
        ci.cancel();
        ServerLevel level = player.serverLevel();
        var local = from.getAnchorPeerCurvesView().get(remote);
        if (local == null || !level.hasChunkAt(remote) || !(level.getBlockEntity(remote) instanceof WaterslideAnchorBlockEntity to)
            || !to.getAnchorPeerCurvesView().containsKey(host)) {
            SlideEditFailure.MISSING.reject(player);
            return;
        }
        double lengthSqr = offset.lengthSqr();
        if ((endpoint != 0 && endpoint != 1) || !Double.isFinite(lengthSqr) || lengthSqr < 1e-12 || lengthSqr > 8192.0 * 8192.0) {
            SlideEditFailure.INVALID.reject(player);
            return;
        }
        // The endpoint index is relative to the primary, not the packet's host.
        var be = local.isPrimary() == (endpoint == 0) ? from : to;
        if (!WaterslideHandleEditPayload.canEdit(player, be, offset, true)) return;
        var preview = CoasterBezierHandleEdit.computePreview(level, host, remote, endpoint, offset);
        if (WaterslideTrackPlacement.canCommitPreview(player, be, preview, true)) applyPreviewResult(level, preview);
    }

    @Inject(method = "commitOpenEndExtension", at = @At("HEAD"), cancellable = true)
    private static void waterslide$preflightExtension(ServerPlayer player, BlockPos pos, Vec3 target, CallbackInfo ci) {
        var be = waterslide$loaded(player, pos, ci);
        if (be == null) return;
        if (!WaterslideHandleEditPayload.canEdit(player, be, target, false)) {
            ci.cancel();
            return;
        }
        var preview = CoasterBezierHandleEdit.computeOpenEndExtensionPreview(player.serverLevel(), pos, target, false);
        if (!preview.valid() || !Float.isFinite(preview.extensionBlocks())) {
            ci.cancel();
            SlideEditFailure.INVALID.reject(player);
        }
    }

    @WrapOperation(method = "computeTiltPreview", at = @At(value = "INVOKE",
        target = "Ldev/silvergold/simulatedcoasters/track/CoasterTrackPlacement;curveWithStartAndReferenceNormalAtAnchorEndpoint("
            + "Lnet/minecraft/world/level/Level;Lcom/simibubi/create/content/trains/track/BezierConnection;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)"
            + "Lcom/simibubi/create/content/trains/track/BezierConnection;"))
    private static BezierConnection waterslide$tiltCenter(Level level, BezierConnection curve, BlockPos pos,
                                                         Vec3 start, Vec3 normal, Operation<BezierConnection> original) {
        if (level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be && !be.getLegacySlideGeometry()) {
            start = be.resolvedSlideCenter(be.rawSlideLift());
        }
        return original.call(level, curve, pos, start, normal);
    }

    @WrapOperation(method = {"computePreview", "computeLiftPreview", "computeTiltPreview"}, at = @At(value = "INVOKE",
        target = "Ldev/silvergold/simulatedcoasters/track/CoasterPeerCurveHandleLengths;copyEdgeLengths("
            + "Lcom/simibubi/create/content/trains/track/BezierConnection;Lcom/simibubi/create/content/trains/track/BezierConnection;)V"))
    private static void waterslide$previewLengths(BezierConnection source, BezierConnection destination, Operation<Void> original) {
        if (!WaterslideTrackMaterials.isWaterslide(source)) {
            original.call(source, destination);
            return;
        }
        var lengths = CoasterPeerCurveHandleLengths.getCanonicalLengths(source);
        if (lengths != null) CoasterPeerCurveHandleLengths.putPreviewCanonical(destination, lengths.getFirst(), lengths.getSecond());
    }

    @Inject(
        method = "computeLiftBlocksFromVirtualTarget(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;)Ljava/lang/Float;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$liftDrag(
        Level level,
        BlockPos pos,
        Vec3 target,
        CallbackInfoReturnable<Float> cir
    ) {
        if (!(level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be)) return;
        float raw = be.rawSlideLift();
        cir.setReturnValue(SlideAnchorLiftContract.dragLift(be.resolvedSlideCenter(raw), be.slideLiftNormal(),
            target, raw, ModConfig.INSTANCE.maxSlideLift()));
    }

    @Inject(
        method = "liftVirtualTargetWorldForStoredLift(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;F)"
            + "Lnet/minecraft/world/phys/Vec3;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$liftTarget(
        Level level,
        BlockPos pos,
        Vec3 target,
        float storedLift,
        CallbackInfoReturnable<Vec3> cir
    ) {
        if (!(level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be)) return;
        float raw = be.rawSlideLift();
        Vec3 snapped = SlideAnchorLiftContract.handleTarget(be.resolvedSlideCenter(raw), be.slideLiftNormal(),
            target, raw, storedLift);
        cir.setReturnValue(snapped != null ? snapped : target);
    }

    @Inject(
        method = "fetchPrimary(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/core/BlockPos;)Lcom/simibubi/create/content/trains/track/BezierConnection;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$fetchPrimary(
        Level level,
        BlockPos host,
        BlockPos remote,
        CallbackInfoReturnable<BezierConnection> cir
    ) {
        if (!(level.getBlockEntity(host) instanceof CoasterAnchorpointBlockEntity ape)) return;
        BezierConnection c = ape.getAnchorPeerCurvesView().get(remote);
        if (c != null && !c.isPrimary() && WaterslideTrackMaterials.isWaterslide(c)) {
            cir.setReturnValue(c.secondary());
        }
    }

    @Inject(
        method = "handleAxisClampReference(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)"
            + "Ldev/silvergold/simulatedcoasters/track/CoasterBezierHandleEdit$HandleAxisClampSpec;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$skipAxisClamp(Level level, BlockPos from, BlockPos to, CallbackInfoReturnable<?> cir) {
        if (!ModConfig.INSTANCE.disableSlideCurveAngleLimit()) return;
        BezierConnection c = CoasterBezierHandleEdit.fetchPrimary(level, from, to);
        if (c == null) c = CoasterBezierHandleEdit.fetchPrimary(level, to, from);
        if (c != null && WaterslideTrackMaterials.isWaterslide(c)) {
            cir.setReturnValue(null);
        }
    }

    @WrapOperation(
        method = "incidentPrimaryCoasterCurves(Lnet/minecraft/world/level/Level;"
            + "Ldev/silvergold/simulatedcoasters/track/anchor/CoasterAnchorpointBlockEntity;)Ljava/util/List;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;equals(Ljava/lang/Object;)Z")
    )
    private static boolean waterslide$incident(ResourceLocation self, Object other, Operation<Boolean> original) {
        return coasterOrWaterslideEquals(self, other, original);
    }

    @WrapOperation(
        method = "computePreview(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/phys/Vec3;)"
            + "Ldev/silvergold/simulatedcoasters/track/CoasterBezierHandleEdit$PreviewResult;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;equals(Ljava/lang/Object;)Z")
    )
    private static boolean waterslide$preview(ResourceLocation self, Object other, Operation<Boolean> original) {
        return coasterOrWaterslideEquals(self, other, original);
    }

    @WrapOperation(
        method = "snapBezierTangentVirtualTargetWithGuidePlanes(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/phys/Vec3;ZD)"
            + "Ldev/silvergold/simulatedcoasters/track/CoasterBezierHandleEdit$TangentGuideSnapResult;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;equals(Ljava/lang/Object;)Z")
    )
    private static boolean waterslide$snap(ResourceLocation self, Object other, Operation<Boolean> original) {
        return coasterOrWaterslideEquals(self, other, original);
    }

    @WrapOperation(
        method = "lambda$applyPreviewResult$1(Ldev/silvergold/simulatedcoasters/track/CoasterBezierHandleEdit$PreviewResult;"
            + "Lnet/minecraft/server/level/ServerLevel;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;equals(Ljava/lang/Object;)Z")
    )
    private static boolean waterslide$apply(ResourceLocation self, Object other, Operation<Boolean> original) {
        return coasterOrWaterslideEquals(self, other, original);
    }

    private static boolean coasterOrWaterslideEquals(ResourceLocation self, Object other, Operation<Boolean> original) {
        return WaterslideTrackMaterials.isCoasterOrWaterslideEquals(self, other) || original.call(self, other);
    }

    @Inject(
        method = "liftedWorldCenterFromCanonicalTangent(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;)"
            + "Lnet/minecraft/world/phys/Vec3;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$plainLiftedCenter(
        Level level,
        BlockPos pos,
        Vec3 tangent,
        CallbackInfoReturnable<Vec3> cir
    ) {
        if (level.getBlockEntity(pos) instanceof WaterslideAnchorBlockEntity be && !be.getLegacySlideGeometry()) {
            cir.setReturnValue(CoasterAnchorpointBlockEntity.worldCenter(level, pos));
        }
    }
}
