package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.fluids.FluidStack

enum class FluidCategory { WATER, LAVA, HONEY, CHOCOLATE, MILK, TEA, POTION, GENERIC }

/** Identity deliberately excludes tank volume. Never expose the mutable sample, even to a codec. */
class FluidKey(stack: FluidStack) {
    init { require(!stack.isEmpty) }

    private val sample = stack.copyWithAmount(1)
    private val hash = FluidStack.hashFluidAndComponents(sample)

    fun copyStack(amount: Int = 1): FluidStack {
        require(amount > 0)
        return sample.copyWithAmount(amount)
    }

    override fun hashCode() = hash
    override fun equals(other: Any?) = this === other || (other is FluidKey && hash == other.hash &&
        FluidStack.isSameFluidSameComponents(sample, other.sample))
}

/** Freeze stack-aware traits on the game thread. Workers consume the numbers, never query FluidType. */
data class SlideFluidSpec(
    val key: FluidKey, val category: FluidCategory = FluidCategory.GENERIC,
    val viscosity: Int = 1000, val temperature: Int = 300, val lightLevel: Int = 0,
    val speedFactor: Double = 1.0
) {
    constructor(stack: FluidStack, category: FluidCategory = FluidCategory.GENERIC, viscosity: Int = 1000,
                temperature: Int = 300, lightLevel: Int = 0, speedFactor: Double = 1.0) :
        this(FluidKey(stack), category, viscosity, temperature, lightLevel, speedFactor)

    init {
        require(viscosity > 0 && temperature >= 0 && lightLevel in 0..15)
        require(speedFactor.isFinite() && speedFactor >= 0.0)
    }

    val relativeViscosity: Double = (viscosity / 1000.0).coerceIn(0.25, 16.0)
    val stack: FluidStack get() = key.copyStack()
}

/** Sprite identifiers, not atlas objects. Safe to resolve this class on a dedicated server. */
data class ClientFluidVisual(
    val stillTexture: ResourceLocation, val flowingTexture: ResourceLocation = stillTexture,
    val tintArgb: Int = -1, val lightLevel: Int = 0, val foamArgb: Int = -1, val mistArgb: Int = tintArgb,
    val rippleStrength: Double = 1.0
) {
    init { require(lightLevel in 0..15 && rippleStrength.isFinite() && rippleStrength >= 0.0) }
}
