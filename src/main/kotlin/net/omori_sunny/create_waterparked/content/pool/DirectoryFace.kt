package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.util.StringRepresentable
import net.minecraft.world.item.DyeColor

internal enum class ParkDestination : StringRepresentable {
    POOL, STAIRS, EXIT, FIRST_AID, FOOD, TOILETS, CHANGING, SLIDES;

    private val key = name.lowercase()
    override fun getSerializedName() = key
    fun next() = entries[(ordinal + 1) % entries.size]

    fun describe(arrow: DirectoryArrow): Component = Component.translatable(
        "create_waterparked.directory.read",
        Component.translatable("create_waterparked.directory.destination.$key"),
        Component.translatable("create_waterparked.directory.arrow.${arrow.serializedName}")
    )
}

internal enum class DirectoryArrow : StringRepresentable {
    UP, RIGHT, DOWN, LEFT;

    private val key = name.lowercase()
    override fun getSerializedName() = key
    fun next() = entries[(ordinal + 1) % entries.size]

    // The horizontal arrow always points to the same side of the building, even from behind.
    fun reflected() = when (this) {
        LEFT -> RIGHT
        RIGHT -> LEFT
        else -> this
    }

    fun visible(back: Boolean) = if (back) reflected() else this

    companion object {
        /** On either face, the destination is to the viewer's left and the arrow is on the right. */
        fun hitArrow(facing: Direction, back: Boolean, dx: Double, dz: Double): Boolean {
            val right = if (back) facing.clockWise else facing.counterClockWise
            return dx * right.stepX + dz * right.stepZ >= 0
        }
    }
}

/** Both tint layers come from the same dye. Light backgrounds use dark ink, including in inventory. */
internal object DirectoryEnamel {
    val DEFAULT = DyeColor.CYAN
    private const val DARK = 0x0d1725
    private const val LIGHT = 0xfffbeb

    fun tint(enamel: DyeColor, layer: Int): Int {
        val rgb = when (layer) {
            0 -> when (enamel) {
                DyeColor.WHITE -> 0xfff8df
                DyeColor.ORANGE -> 0xff9b45
                DyeColor.MAGENTA -> 0x94226a
                DyeColor.LIGHT_BLUE -> 0x65ceed
                DyeColor.YELLOW -> 0xffd456
                DyeColor.LIME -> 0x92d83b
                DyeColor.PINK -> 0xff8ca4
                DyeColor.GRAY -> 0x424958
                DyeColor.LIGHT_GRAY -> 0xc6d1c9
                DyeColor.CYAN -> 0x00616a
                DyeColor.PURPLE -> 0x5b2d88
                DyeColor.BLUE -> 0x284c96
                DyeColor.BROWN -> 0x764233
                DyeColor.GREEN -> 0x1b6542
                DyeColor.RED -> 0xb1273c
                DyeColor.BLACK -> 0x121a2a
            }
            1 -> when (enamel) {
                DyeColor.WHITE, DyeColor.ORANGE, DyeColor.LIGHT_BLUE, DyeColor.YELLOW,
                DyeColor.LIME, DyeColor.PINK, DyeColor.LIGHT_GRAY -> DARK
                else -> LIGHT
            }
            else -> return -1
        }
        return rgb or 0xff000000.toInt()
    }
}
