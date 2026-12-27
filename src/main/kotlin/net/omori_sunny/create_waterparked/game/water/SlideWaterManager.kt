package net.omori_sunny.create_waterparked.game.water

import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.minecraft.server.level.ServerLevel

// Water source tracking and drain.
object SlideWaterManager {

    private const val REPORT_INTERVAL = 200L
    private const val TICKS_PER_SECOND = 20.0

    private val DEBUG = CreateWaterparked.LOGGER.isDebugEnabled

    @JvmStatic
    fun tickServer(level: ServerLevel, be: WaterslideAnchorBlockEntity) {
        // source anchors drain continuously
        if (be.legCount() == 0 || !be.hasWater() ||
            !ModConfig.multiFluidSlides() && !be.slideFluid().fluid.isSame(net.minecraft.world.level.material.Fluids.WATER)) {
            be.resetDrainAccum()
            return
        }
        if (DEBUG && level.gameTime % REPORT_INTERVAL == 0L) {
            CreateWaterparked.LOGGER.debug("Water anchor {} amount={} mb", be.blockPos, be.waterAmount())
        }
        val rate = ModConfig.waterDrainRate()
        if (rate <= 0.0) return
        be.addDrainAccum(rate / TICKS_PER_SECOND)
        val want = be.waterDrainAccum().toInt()
        if (want <= 0) return
        val drained = be.drainWater(want)
        be.addDrainAccum(-drained.toDouble())
        if (drained < want) be.resetDrainAccum()
        if (drained > 0 && be.slideFluid().fluid.isSame(net.minecraft.world.level.material.Fluids.WATER)) {
            ServerWaterSimulation.deliverDrainedWaterToFlumes(level, be.blockPos, drained)
        }
    }
}
