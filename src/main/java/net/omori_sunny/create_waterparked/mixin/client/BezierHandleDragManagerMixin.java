package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager;
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager.*;
import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit;
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity;
import net.omori_sunny.create_waterparked.config.ModConfig;
import net.omori_sunny.create_waterparked.client.editor.SlideHandle;
import net.omori_sunny.create_waterparked.client.editor.SlideHandles;
import net.omori_sunny.create_waterparked.client.editor.ToolDepthRules;
import net.omori_sunny.create_waterparked.client.editor.WaterparkedToolArbiter;
import net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor;
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit;
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials;
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// allow slide handles and sector control point dragging
@Mixin(BezierHandleDragManager.class)
public abstract class BezierHandleDragManagerMixin {

    private static final float MIN_DRAG_LIFT = (float) SlideAnchorLiftContract.MIN_RAW_LIFT;
    private static final float LIFT_SNAP_FLOOR = (MIN_DRAG_LIFT + (float) SlideAnchorLiftContract.DEFAULT_RAW_LIFT) / 2;
    private static final float LIFT_SNAP_DIVISOR = 2f;

    @Shadow private static BlockPos dragLiftAnchorPos;
    @Shadow private static BlockPos dragTiltAnchorPos;
    @Shadow private static BlockPos dragEndpointPos;
    @Shadow private static String dragActiveEdgeKey;
    @Shadow private static CoasterBezierHandleEdit.PreviewResult preview;
    @Shadow private static CoasterBezierHandleEdit.PreviewResult tiltPreview;
    @Shadow private static CoasterBezierHandleEdit.PreviewResult liftPreview;
    @Shadow private static float openEndpointPreviewExtensionBlocks;
    @Shadow private static boolean dragging;
    @Shadow private static boolean draggingTilt;
    @Shadow private static boolean draggingLift;
    @Shadow private static boolean draggingOpenEndpoint;
    @Shadow private static boolean useKeyWasDown;
    @Shadow private static void cancelInner(Minecraft mc, boolean clearMessage) { throw new AssertionError(); }
    @Shadow private static HandlePick hoverPick;
    @Shadow private static TiltHover hoverTilt;
    @Shadow private static LiftHover hoverLift;
    @Shadow private static OpenEndpointHover hoverOpenEndpoint;

    // Simulated Coasters draws a composite status and snap tutorial in the
    // same row. A slide needs only the value of the handle currently moving.
    @Inject(method = {"renderBezierEditAnchorStatusHud", "renderBezierSnapControlHintHud"},
            at = @At("HEAD"), cancellable = true)
    private static void waterslide$quietEditor(Minecraft mc, GuiGraphics gui, CallbackInfo ci) {
        if (WaterparkedToolArbiter.slideSession(mc)) ci.cancel();
    }

    @Inject(method = "showTangentGuideAlignmentActionBar", at = @At("HEAD"), cancellable = true)
    private static void waterslide$quietSnap(Minecraft mc, int axes, CallbackInfo ci) {
        if (WaterparkedToolArbiter.slideSession(mc)) ci.cancel();
    }

    @WrapOperation(method = {"showLiveLiftReadout", "showLiveOpenEndExtensionReadout", "showLiveTiltAngleReadout",
            "cancelInner(Lnet/minecraft/client/Minecraft;Z)V"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;displayClientMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private static void waterslide$handleValue(LocalPlayer player, Component value, boolean overlay, Operation<Void> original) {
        if (WaterparkedToolArbiter.slideSession(Minecraft.getInstance())) {
            SlideControlPointEditor.setHandleValue(value);
        } else {
            original.call(player, value, overlay);
        }
    }

    @WrapOperation(
        method = "liftDragVirtualTarget(Lnet/minecraft/client/Minecraft;"
            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/phys/Vec3;)"
            + "Lnet/minecraft/world/phys/Vec3;",
        at = @At(
            value = "INVOKE",
            target = "Ldev/silvergold/simulatedcoasters/track/CoasterBezierHandleEdit;"
                + "snapLiftBlocksToNearestHalf(F)F"
        )
    )
    private static float waterslide$liftSnap(float value, Operation<Float> original) {
        Level level = Minecraft.getInstance().level;
        if (level != null && dragLiftAnchorPos != null && level.getBlockEntity(dragLiftAnchorPos) instanceof WaterslideAnchorBlockEntity) {
            float max = Math.max(ModConfig.INSTANCE.maxSlideLift(), MIN_DRAG_LIFT);
            float clamped = Mth.clamp(value, MIN_DRAG_LIFT, max);
            if (clamped < LIFT_SNAP_FLOOR) return MIN_DRAG_LIFT;
            return Mth.clamp(Math.round(clamped * LIFT_SNAP_DIVISOR) / LIFT_SNAP_DIVISOR, MIN_DRAG_LIFT, max);
        }
        return original.call(value);
    }

    // The original tick still owns the grab, movement and release. Supply just the
    // selected handle, including when Coasters switches to the opposite tangent.
    @Inject(method = "rayPickClosestTangentHandle", at = @At("HEAD"), cancellable = true)
    private static void waterslide$tangent(Minecraft mc, CallbackInfoReturnable<HandlePick> cir) {
        if (WaterparkedToolArbiter.slideSession(mc))
            cir.setReturnValue(WaterparkedToolArbiter.libraryPick(mc) instanceof SlideHandle.Tangent t ? t.getPick() : null);
    }

    @Inject(method = "rayPickClosestTiltHandle", at = @At("HEAD"), cancellable = true)
    private static void waterslide$tilt(Minecraft mc, CallbackInfoReturnable<TiltHover> cir) {
        if (WaterparkedToolArbiter.slideSession(mc))
            cir.setReturnValue(WaterparkedToolArbiter.libraryPick(mc) instanceof SlideHandle.Tilt t ? t.getPick() : null);
    }

    @Inject(method = "rayPickClosestLiftHandle", at = @At("HEAD"), cancellable = true)
    private static void waterslide$lift(Minecraft mc, CallbackInfoReturnable<LiftHover> cir) {
        if (WaterparkedToolArbiter.slideSession(mc))
            cir.setReturnValue(WaterparkedToolArbiter.libraryPick(mc) instanceof SlideHandle.Lift l ? l.getPick() : null);
    }

    @Inject(method = "rayPickOpenEndpointHandle", at = @At("HEAD"), cancellable = true)
    private static void waterslide$open(Minecraft mc, CallbackInfoReturnable<OpenEndpointHover> cir) {
        if (WaterparkedToolArbiter.slideSession(mc))
            cir.setReturnValue(WaterparkedToolArbiter.libraryPick(mc) instanceof SlideHandle.OpenEnd o ? o.getPick() : null);
    }

    @Inject(method = "resolveHover", at = @At("HEAD"), cancellable = true)
    private static void waterslide$hover(Minecraft mc, CallbackInfo ci) {
        if (!WaterparkedToolArbiter.slideSession(mc)) return;
        waterslide$setHover(BezierHandleDragManager.isDraggingHandle() ? null : WaterparkedToolArbiter.libraryPick(mc));
        ci.cancel();
    }

    @Unique
    private static void waterslide$setHover(SlideHandle hit) {
        hoverPick = hit instanceof SlideHandle.Tangent t ? t.getPick() : null;
        hoverTilt = hit instanceof SlideHandle.Tilt t ? t.getPick() : null;
        hoverLift = hit instanceof SlideHandle.Lift l ? l.getPick() : null;
        hoverOpenEndpoint = hit instanceof SlideHandle.OpenEnd o ? o.getPick() : null;
    }

    @Inject(method = "tryBeginDrag", at = @At("HEAD"), cancellable = true)
    private static void waterslide$onlyOnPress(Minecraft mc, double x, double y, CallbackInfo ci) {
        if (WaterparkedToolArbiter.slideSession(mc) && !WaterparkedToolArbiter.libraryOwner()) ci.cancel();
    }

    // Coasters re-tests the candidate against the interpolated camera. The fresh
    // use event already tested the player's bounded ray, including occlusion.
    @WrapOperation(method = "tryBeginDrag", at = @At(value = "INVOKE",
        target = "Ldev/silvergold/simulatedcoasters/client/track/BezierHandleDragManager;raySphere("
            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;D)D"))
    private static double waterslide$acceptedTip(Vec3 eye, Vec3 view, Vec3 tip, double radius, Operation<Double> original) {
        return WaterparkedToolArbiter.libraryOwner() ? eye.distanceTo(tip) : original.call(eye, view, tip, radius);
    }

    @Inject(method = "releaseCommit", at = @At("HEAD"), cancellable = true)
    private static void waterslide$checkPreview(Minecraft mc, CallbackInfo ci) {
        if (!WaterparkedToolArbiter.slideSession(mc)) return;
        boolean valid = draggingOpenEndpoint ? ToolDepthRules.validExtension(openEndpointPreviewExtensionBlocks)
            : SlideHandles.validPreview(BezierHandleDragManager.currentDragPreview());
        if (!valid) {
            cancelInner(mc, false);
            WaterparkedToolArbiter.invalid(mc);
            ci.cancel();
        }
    }

    @WrapOperation(method = "releaseCommit", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/network/PacketDistributor;sendToServer("
            + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;"
            + "[Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"), require = 4)
    private static void waterslide$sendRelease(CustomPacketPayload nativePacket, CustomPacketPayload[] extra,
                                               Operation<Void> original, Minecraft mc) {
        var request = WaterparkedToolArbiter.releasePacket(mc, nativePacket, true);
        if (request != null) original.call(request, extra);
    }

    @Unique
    private static void waterslide$pliersPreview(BrassPliersEditor.Kind kind, BlockPos endpoint, String edge,
            CoasterBezierHandleEdit.PreviewResult result) {
        dragging = kind == BrassPliersEditor.Kind.TANGENT;
        draggingTilt = kind == BrassPliersEditor.Kind.TILT;
        draggingLift = kind == BrassPliersEditor.Kind.LIFT;
        dragActiveEdgeKey = edge;
        dragEndpointPos = dragging ? endpoint : null;
        dragTiltAnchorPos = draggingTilt ? endpoint : null;
        dragLiftAnchorPos = draggingLift ? endpoint : null;
        preview = dragging ? result : null;
        tiltPreview = draggingTilt ? result : null;
        liftPreview = draggingLift ? result : null;
    }

    @Inject(
        method = "loadPrimary(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/core/BlockPos;)Lcom/simibubi/create/content/trains/track/BezierConnection;",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void waterslide$loadPrimary(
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

    @Inject(method = "clientTick(Lnet/minecraft/client/Minecraft;)V", at = @At("HEAD"), cancellable = true)
    private static void waterslide$clientTick(Minecraft mc, CallbackInfo ci) {
        SlideControlPointEditor.setHandleValue(null);
        if (WaterparkedToolArbiter.tickHandle(mc)) {
            cancelInner(mc, false);
            useKeyWasDown = mc.options.keyUse.isDown();
            ci.cancel();
            return;
        }
        // Pliers publish a temporary preview through Coasters' dragging fields. It is
        // not a second owner. Real Coasters drags must see the original key-up tick.
        if (WaterparkedToolArbiter.libraryOwner() ||
            (BezierHandleDragManager.isDraggingHandle() && !BrassPliersEditor.isDragging())) {
            // Each update can return early without writing its field. Only a freshly computed
            // preview may authorize the release; in particular, never reuse a prior extension.
            if (!mc.options.keyUse.isDown() && WaterparkedToolArbiter.slideSession(mc)) {
                if (draggingOpenEndpoint) openEndpointPreviewExtensionBlocks = Float.NaN;
                if (dragging) preview = null;
                if (draggingTilt) tiltPreview = null;
                if (draggingLift) liftPreview = null;
            }
            return;
        }
        boolean local = BrassPliersEditor.isDragging() || WaterslideRadiusEdit.isDragging() ||
            WaterslideSectorEdit.isDraggingControlPoint();
        if (local) {
            waterslide$setHover(null);
            useKeyWasDown = mc.options.keyUse.isDown();
        }
        BrassPliersEditor.onClientTickRaw(mc, BezierHandleDragManagerMixin::waterslide$pliersPreview);
        WaterslideRadiusEdit.mixinClientTick(mc);
        WaterslideSectorEdit.mixinClientTick(mc);
        if (local || net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor.anyDragging())
            ci.cancel();
    }

    @Inject(method = "isHoveringOrDraggingAnyHandle(Lnet/minecraft/client/Minecraft;)Z", at = @At("HEAD"), cancellable = true)
    private static void waterslide$anyHandle(Minecraft mc, CallbackInfoReturnable<Boolean> cir) {
        if (hoveringOrDraggingAny(mc) ||
            net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.pickHitsAttachment()) {
            cir.setReturnValue(true);
            return;
        }
        // Coasters' wrench listener runs at the same priority as ours. Its
        // four native hover fields cannot represent a slide radius or a sector
        // boundary. Report those hits before it consumes the click as a curve
        // selection, including when pliers stand in for the wrench.
        SlideHandle hit = WaterparkedToolArbiter.libraryPick(mc);
        if (hit instanceof SlideHandle.Radius || hit instanceof SlideHandle.Sector) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "shouldSuppressVanillaUse(Lnet/minecraft/client/Minecraft;)Z", at = @At("HEAD"), cancellable = true)
    private static void waterslide$suppressUse(Minecraft mc, CallbackInfoReturnable<Boolean> cir) {
        if (hoveringOrDraggingAny(mc)) {
            cir.setReturnValue(true);
        }
    }


    @WrapOperation(
        method = {"shouldShowBezierEditAnchorStatusHud(Lnet/minecraft/client/Minecraft;)Z", "clientTick"},
        at = @At(
            value = "INVOKE",
            target = "Lcom/tterrag/registrate/util/entry/ItemEntry;isIn(Lnet/minecraft/world/item/ItemStack;)Z"
        )
    )
    private static boolean pliers$hudGate(
        com.tterrag.registrate.util.entry.ItemEntry<?> entry,
        net.minecraft.world.item.ItemStack stack,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original
    ) {
        return original.call(entry, stack) ||
            net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor.isPlierStack(stack);
    }

    private static boolean hoveringOrDraggingAny(Minecraft mc) {
        return WaterslideRadiusEdit.isDragging() || WaterslideSectorEdit.isDraggingControlPoint() ||
            BrassPliersEditor.isDragging() || WaterparkedToolArbiter.libraryOwner() ||
            net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor
                .anyHoveringOrDragging(mc);
    }
}
