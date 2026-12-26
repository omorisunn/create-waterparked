package net.omori_sunny.create_waterparked.mixin;

import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import com.simibubi.create.content.fluids.PipeConnection;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.fluids.FluidStack;
import net.omori_sunny.create_waterparked.game.fluids.PipePressureTrack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(value = PipeConnection.class, remap = false)
public abstract class PipeConnectionPressureMixin implements PipePressureTrack {
    @Shadow public Direction side;
    @Shadow Optional<PipeConnection.Flow> flow;
    @Shadow Optional<FlowSource> source;
    @Shadow Optional<FluidNetwork> network;
    @Shadow public abstract Couple<Float> getPressure();
    @Shadow public abstract void resetNetwork();
    @Shadow public abstract void addPressure(boolean inbound, float amount);
    @Shadow public abstract boolean hasPressure();
    @Unique private Lease waterparked$owner;
    @Unique private float waterparked$ownIn;
    @Unique private float waterparked$ownOut;

    @Override public boolean waterparkedFree() {
        return waterparked$owner == null && !hasPressure() && flow.isEmpty();
    }

    @Unique private boolean waterparked$exclusive() {
        return getPressure().getFirst() == waterparked$ownIn && getPressure().getSecond() == waterparked$ownOut &&
            (flow.isEmpty() || (flow.get().inbound == (waterparked$ownIn > 0) &&
                FluidStack.isSameFluidSameComponents(flow.get().fluid, waterparked$owner.sample)));
    }

    @Override public boolean waterparkedOwns(Lease lease) {
        return lease == waterparked$owner && !lease.closed && waterparked$exclusive() && !(source.orElse(null) instanceof OpenEndedPipe);
    }

    @Override public boolean waterparkedInstall(Lease lease, boolean inbound, float amount) {
        if (lease.closed || !waterparkedFree() || !(amount > 0) || !Float.isFinite(amount)) return false;
        // Force Create to re-resolve the actual endpoint instead of a stale blocked/open source.
        source = Optional.empty();
        network = Optional.empty();
        addPressure(inbound, amount);
        waterparked$owner = lease;
        waterparked$ownIn = inbound ? amount : 0;
        waterparked$ownOut = inbound ? 0 : amount;
        return true;
    }

    @Unique private static float waterparked$residual(float pressure, float own) {
        if (own == 0 || pressure < own) return pressure;
        return pressure - own;
    }

    @Override public boolean waterparkedRelease(Lease lease) {
        if (lease == null || lease != waterparked$owner) return false;
        lease.closed = true;
        if (waterparked$exclusive()) {
            resetNetwork();
            network = Optional.empty();
            flow = Optional.empty();
            if (!(source.orElse(null) instanceof OpenEndedPipe)) source = Optional.empty();
        }
        Couple<Float> pressure = getPressure();
        pressure.set(true, waterparked$residual(pressure.getFirst(), waterparked$ownIn));
        pressure.set(false, waterparked$residual(pressure.getSecond(), waterparked$ownOut));
        waterparked$owner = null;
        waterparked$ownIn = waterparked$ownOut = 0;
        return true;
    }

    // A native pump wins before its contribution is added. Never later subtract it as ours.
    @Inject(method = {"wipePressure", "addPressure", "deserializeNBT"}, at = @At("HEAD"))
    private void waterparked$forget(CallbackInfo ci) {
        if (waterparked$owner != null) waterparkedRelease(waterparked$owner);
    }

    @Inject(method = "serializeNBT", at = @At("RETURN"))
    private void waterparked$strip(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        if (clientPacket || waterparked$owner == null) return;
        CompoundTag connection = tag.getCompound(side.getName());
        ListTag values = connection.getList("Pressure", Tag.TAG_FLOAT);
        if (values.size() == 2) {
            float in = waterparked$residual(values.getFloat(0), waterparked$ownIn);
            float out = waterparked$residual(values.getFloat(1), waterparked$ownOut);
            if (in == 0 && out == 0) connection.remove("Pressure");
            else {
                values.set(0, FloatTag.valueOf(in));
                values.set(1, FloatTag.valueOf(out));
            }
        }
        if (waterparked$exclusive()) connection.remove("Flow");
    }
}
