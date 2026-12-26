package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.silvergold.simulatedcoasters.client.track.BezierHandleOverlayRenderTypes;
import dev.silvergold.simulatedcoasters.client.track.BezierHandleOverlay;
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity;
import net.omori_sunny.create_waterparked.client.editor.SlideHandles;
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit;
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit;
import net.omori_sunny.create_waterparked.client.editor.WaterslideEditorRenderTypes;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials;
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// slide handles plus sector control point overlays
@Mixin(BezierHandleOverlay.class)
public abstract class BezierHandleOverlayMixin {

    // Both branches (idle and live preview) use the anchor's lift axis, never the banked wall normal.
    @WrapOperation(method = "renderAnchorLiftHandle", at = @At(value = "INVOKE",
        target = "Ldev/silvergold/simulatedcoasters/client/track/CoasterAnchorClientSpace;toRenderDirection("
            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 waterslide$liftAxis(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
            Vec3 direction, Operation<Vec3> original, @Local(argsOnly = true) CoasterAnchorpointBlockEntity be) {
        return original.call(level, pos, be instanceof WaterslideAnchorBlockEntity slide ? slide.slideLiftNormal() : direction);
    }

    @WrapOperation(method = "renderAnchorLiftHandle", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/phys/Vec3;add(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 waterslide$liftTip(Vec3 center, Vec3 offset, Operation<Vec3> original,
            @Local(argsOnly = true) CoasterAnchorpointBlockEntity be) {
        return be instanceof WaterslideAnchorBlockEntity slide ? SlideHandles.liftTip(slide) : original.call(center, offset);
    }

    @WrapOperation(
        method = "renderWrenchRangeCurves(Lnet/minecraft/client/Minecraft;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "Lnet/minecraft/world/phys/Vec3;Lorg/joml/Matrix4f;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;equals(Ljava/lang/Object;)Z")
    )
    private static boolean waterslide$renderHandles(ResourceLocation self, Object other, Operation<Boolean> original) {
        return WaterslideTrackMaterials.isCoasterOrWaterslideEquals(self, other) || original.call(self, other);
    }

    @WrapOperation(
        method = "renderWrenchRangeCurves(Lnet/minecraft/client/Minecraft;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "Lnet/minecraft/world/phys/Vec3;Lorg/joml/Matrix4f;)V",
        at = @At(
            value = "INVOKE",
            target = "Lcom/tterrag/registrate/util/entry/ItemEntry;isIn(Lnet/minecraft/world/item/ItemStack;)Z"
        )
    )
    private static boolean pliers$overlayGate(
        com.tterrag.registrate.util.entry.ItemEntry<?> entry,
        net.minecraft.world.item.ItemStack stack,
        Operation<Boolean> original
    ) {
        return original.call(entry, stack) ||
            net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor.isPlierStack(stack);
    }

    @WrapOperation(
        method = "renderCurve",
        at = @At(
            value = "INVOKE",
            target = "Ldev/silvergold/simulatedcoasters/client/track/BezierHandleOverlay;"
                + "handleControlPointWorld(Lcom/simibubi/create/content/trains/track/BezierConnection;"
                + "Lcom/simibubi/create/content/trains/track/BezierConnection;I)"
                + "Lnet/minecraft/world/phys/Vec3;"
        )
    )
    private static net.minecraft.world.phys.Vec3 pliers$previewStarts(
        com.simibubi.create.content.trains.track.BezierConnection bc0,
        com.simibubi.create.content.trains.track.BezierConnection bc1,
        int idx,
        Operation<net.minecraft.world.phys.Vec3> original
    ) {
        com.simibubi.create.content.trains.track.BezierConnection edited =
            net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor.lastEdited();
        if (edited != null && bc1 == edited && bc0 != edited) {
            return original.call(edited, edited, idx);
        }
        return original.call(bc0, bc1, idx);
    }

    @Inject(method = "renderWrenchRangeCurves", at = @At("RETURN"))
    private static void waterslide$renderSectorControlPoints(
        Minecraft mc,
        PoseStack ms,
        MultiBufferSource buffer,
        Vec3 cameraPos,
        Matrix4f cameraRotation,
        CallbackInfo ci
    ) {
        WaterslideSectorEdit.renderControlPoints(mc, ms, buffer, cameraPos, cameraRotation);
        WaterslideRadiusEdit.renderHandle(mc, ms, buffer, cameraPos, cameraRotation);
        if (buffer instanceof MultiBufferSource.BufferSource bufferSource) {
            bufferSource.endBatch(WaterslideEditorRenderTypes.INSTANCE.getSEE_THROUGH_LINES());
            bufferSource.endBatch(WaterslideEditorRenderTypes.INSTANCE.getCOLORED_QUADS());
            WaterslideEditorRenderTypes.INSTANCE.endBoundaryHandleBillboardBatches(bufferSource);
            BezierHandleOverlayRenderTypes.endTangentHandleBillboardBatches(bufferSource);
        }
    }
}
