package net.omori_sunny.create_waterparked.game.fluids;

import net.neoforged.neoforge.fluids.FluidStack;

/** Identity token shared by a single installed tree. A native wipe closes the entire inlet immediately. */
public interface PipePressureTrack {
    final class Lease {
        public final FluidStack sample;
        public boolean closed;

        public Lease(FluidStack sample) {
            this.sample = sample.copyWithAmount(1);
        }
    }

    boolean waterparkedFree();
    boolean waterparkedOwns(Lease lease);
    boolean waterparkedInstall(Lease lease, boolean inbound, float amount);
    boolean waterparkedRelease(Lease lease);
}
