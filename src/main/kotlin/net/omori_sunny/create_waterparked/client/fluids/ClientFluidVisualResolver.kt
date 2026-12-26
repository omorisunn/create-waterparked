package net.omori_sunny.create_waterparked.client.fluids

import net.minecraft.core.component.DataComponents
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions
import net.neoforged.neoforge.fluids.FluidStack
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.fluids.FluidTraits
import kotlin.math.sqrt

/** Returns texture identifiers only; never holds an atlas sprite across a resource reload. */
object ClientFluidVisualResolver {
    @JvmStatic fun resolve(stack: FluidStack): ClientFluidVisual = resolve(FluidTraits.resolve(stack))
    @JvmStatic fun resolve(spec: SlideFluidSpec): ClientFluidVisual {
        val stack = spec.stack
        val ext = runCatching { IClientFluidTypeExtensions.of(stack.fluid) }.getOrNull()
        val flow = runCatching { ext?.getFlowingTexture(stack) }.getOrNull()
        val still = runCatching { ext?.getStillTexture(stack) }.getOrNull() ?: flow
            ?: ResourceLocation.withDefaultNamespace("block/white_concrete")
        val potion = stack.get(DataComponents.POTION_CONTENTS)?.color
        val rawTint = if (potion != null) potion or 0xd8000000.toInt() else
            runCatching { ext?.getTintColor(stack) }.getOrNull() ?: -1
        val plainWater = spec.category == FluidCategory.WATER && potion == null && stack.componentsPatch.isEmpty
        val tint = when {
            plainWater -> 0xcc44c8f6.toInt()
            spec.category == FluidCategory.HONEY -> (rawTint and 0x00ffffff) or 0xe4000000.toInt()
            spec.category == FluidCategory.POTION -> (rawTint and 0x00ffffff) or 0xd8000000.toInt()
            else -> rawTint
        }
        val base = if (tint and 0xffffff != 0xffffff) tint else when (spec.category) {
            FluidCategory.LAVA -> 0xffb830
            FluidCategory.HONEY -> 0xffc642
            FluidCategory.CHOCOLATE -> 0x7a442a
            FluidCategory.TEA -> 0xb86e3c
            FluidCategory.WATER -> 0x44c8f6
            else -> 0xffffff
        }
        fun pale(amount: Double): Int {
            fun channel(shift: Int) = (((base shr shift and 255)*(1-amount)+255*amount).toInt() shl shift)
            return 0xff000000.toInt() or channel(16) or channel(8) or channel(0)
        }
        val lava = spec.category == FluidCategory.LAVA
        val foam = when {
            plainWater -> 0xfff2fcff.toInt()
            lava -> 0xffffea78.toInt()
            spec.category == FluidCategory.HONEY -> 0xfffff2c2.toInt()
            spec.category == FluidCategory.CHOCOLATE -> 0xffe6b581.toInt()
            else -> pale(.72)
        }
        return ClientFluidVisual(still, flow ?: still, tint, spec.lightLevel,
            foam, if (lava) 0xff5a4138.toInt() else pale(.36),
            (1/sqrt(spec.relativeViscosity)).coerceIn(.15,1.4))
    }
}
