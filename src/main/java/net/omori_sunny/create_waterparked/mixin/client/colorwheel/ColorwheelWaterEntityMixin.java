package net.omori_sunny.create_waterparked.mixin.client.colorwheel;

import dev.djefrey.colorwheel.engine.ClrwlVertexView;
import dev.engine_room.flywheel.lib.model.QuadMesh;
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat;
import net.omori_sunny.create_waterparked.client.compat.shaderpack.ComplementaryWaterAdapter;
import net.omori_sunny.create_waterparked.client.compat.shaderpack.ShaderpackWaterAdapters;
import net.omori_sunny.create_waterparked.client.water.render.SlideWaterMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.djefrey.colorwheel.engine.ClrwlMeshPool", remap = false)
public abstract class ColorwheelWaterEntityMixin {
    @Inject(method = "computeExtendedQuadData", at = @At("TAIL"), remap = false, require = 0)
    private void waterparked$stampWaterEntity(QuadMesh mesh, ClrwlVertexView view, CallbackInfo ci) {
        if (!(mesh instanceof SlideWaterMesh water) || view == null || !IrisColorwheelCompat.waterShadingActive()) return;
        boolean fullTile = ShaderpackWaterAdapters.INSTANCE.active() == ComplementaryWaterAdapter.INSTANCE;
        short stamp = (short) IrisColorwheelCompat.waterStampId();
        for (int i = 0; i < view.vertexCount(); i++) {
            view.entityX(i, stamp);
            view.entityY(i, (short) 0);
            if (fullTile) view.midU(i, water.waterMidU(view.u(i)));
        }
    }
}
