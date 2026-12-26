package net.omori_sunny.create_waterparked.client.particle

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxController

/** Binary/source bridge for legacy sessions. Only Post tick sees committed transforms and consumes credit.
 * Neither receipt of a trajectory nor a visual's render frequency is a splash trigger. */
@Suppress("UNUSED_PARAMETER")
object WaterslideSplashSpawner {
    fun tickStanding(mc: Minecraft) = SlideFxController.tick(mc)
    fun tickSliding(mc: Minecraft) = Unit
    fun onSlideStart(mc: Minecraft, bodyCenter: Vec3, vel: Vec3, speedBlocksPerSecond: Double, watered: Boolean) {
        // A session hint is not itself a hit. The controller still requires a measured first contact.
        if (watered && speedBlocksPerSecond.isFinite() && speedBlocksPerSecond > .0)
            SlideFxController.hintEntry(mc,speedBlocksPerSecond)
    }
    fun sprayAtLip(level: ClientLevel, pos: Vec3, tangent: Vec3, side: Vec3, sign: Double) = Unit
}
