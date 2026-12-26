package net.omori_sunny.create_waterparked.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltRenderer;
import com.simibubi.create.content.kinetics.belt.BeltSlope;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.logistics.box.PackageItem;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.omori_sunny.create_waterparked.client.renderer.TransportedBoatPose;
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Use Create's package placement to avoid scatter, but draw the hull at entity scale.
@Mixin(BeltRenderer.class)
public abstract class BeltRendererBoatAngleMixin {

    @Redirect(
        method = "renderItem",
        at = @At(
            value = "INVOKE",
            target = "Lcom/simibubi/create/content/logistics/box/PackageItem;isPackage(Lnet/minecraft/world/item/ItemStack;)Z"
        )
    )
    private boolean waterparked$boatIsPackage(ItemStack stack) {
        return stack.getItem() instanceof InflatableBoat1x2Item || PackageItem.isPackage(stack);
    }

    @WrapOperation(method = "renderItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;render(Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V"))
    private void waterparked$renderTransportedBoat(ItemRenderer renderer, ItemStack stack, ItemDisplayContext context,
            boolean leftHand, PoseStack ms, MultiBufferSource buffer, int light, int overlay, BakedModel model,
            Operation<Void> original) {
        if (context != ItemDisplayContext.FIXED || !(stack.getItem() instanceof InflatableBoat1x2Item)) {
            original.call(renderer, stack, context, leftHand, ms, buffer, light, overlay, model);
            return;
        }
        ms.pushPose();
        try {
            ItemDisplayContext hull = TransportedBoatPose.applyToPackage(ms);
            original.call(renderer, stack, hull, leftHand, ms, buffer, light, overlay, model);
        } finally {
            ms.popPose();
        }
    }

    @Inject(method = "renderItem", at = @At("HEAD"))
    private void waterparked$alignBoatWithBelt(
        BeltBlockEntity be, float partialTicks, PoseStack ms,
        MultiBufferSource buffer, int light, int overlay,
        Direction beltFacing, net.minecraft.core.Vec3i directionVec, BeltSlope slope,
        int verticality, boolean slopeAlongX, boolean onContraption,
        TransportedItemStack transported, net.minecraft.world.phys.Vec3 beltStartOffset,
        CallbackInfo ci
    ) {
        if (transported.stack.getItem() instanceof InflatableBoat1x2Item) {
            // model +z is the boat's long axis; yaw it onto the travel vector
            transported.angle = Math.round(
                (float) Math.toDegrees(Math.atan2(beltFacing.getStepX(), beltFacing.getStepZ()))
            );
        }
    }
}
