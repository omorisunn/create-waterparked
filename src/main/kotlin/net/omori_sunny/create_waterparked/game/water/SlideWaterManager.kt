package net.omori_sunny.create_waterparked.game.water

import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.material.Fluids
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation.Supply

// Water source tracking and drain.
object SlideWaterManager {

    private const val REPORT_INTERVAL = 200L
    private const val TICKS_PER_SECOND = 20.0

    private val DEBUG = CreateWaterparked.LOGGER.isDebugEnabled

    @JvmStatic
    fun tickServer(level: ServerLevel, be: WaterslideAnchorBlockEntity) =
        tickServer(level, be, ServerWaterSimulation.spaceKey(MainSlideSpaceAccess(level)))

    internal fun tickServer(level: ServerLevel, be: WaterslideAnchorBlockEntity, space: FlowSpaceKey.World,
                            now: Long = level.gameTime) {
        // Disconnecting a source also discards the partial mB.
        if (be.legCount() == 0 || !be.canSupplySlide(ModConfig.multiFluidSlides())) {
            be.resetDrainAccum()
            return
        }
        if (DEBUG && now % REPORT_INTERVAL == 0L) {
            CreateWaterparked.LOGGER.debug("Water anchor {} amount={} mb", be.blockPos, be.waterAmount())
        }
        val rate = ModConfig.waterDrainRate()
        if (rate <= 0.0) return
        when (ServerWaterSimulation.supply(space, be.blockPos, now)) {
            Supply.STARTING -> return
            Supply.OFFLINE -> return be.resetDrainAccum()
            Supply.RUNNING -> Unit
        }
        be.addDrainAccum(rate / TICKS_PER_SECOND)
        val want = be.waterDrainAccum().toInt()
        if (want <= 0) return
        // The actual debit retains fluid identity even on the last mB.
        val drained = be.drainSlideFluid(want)
        be.addDrainAccum(-drained.amount.toDouble())
        if (drained.amount < want) be.resetDrainAccum()
        if (!drained.isEmpty && drained.fluid === Fluids.WATER && drained.isComponentsPatchEmpty) {
            ServerWaterSimulation.deliverRunoff(level, space, be.blockPos, drained.amount)
        }
    }
}
