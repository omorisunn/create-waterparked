package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.content.logistics.box.PackageItem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.border.WorldBorder
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** An open end can still have a low roof or a partial block on the receiving side. */
internal object RollerOutlet {
    const val NUDGE = .15

    // A negative margin insets the border by the cargo radius. AABB overlap alone
    // would still accept a box whose centre was already outside the play area.
    fun insideBorder(border: WorldBorder, at: Vec3, stack: ItemStack): Boolean =
        border.isWithinBounds(at.x, at.z, 1e-6 - radius(stack))

    fun flatSpawn(level: Level, desired: Vec3, direction: Direction, stack: ItemStack, cut: BlockPos? = null): Vec3? {
        if (!insideBorder(level.worldBorder, desired, stack)) return null
        val cell = BlockPos.containing(desired)
        if (!level.isLoaded(cell)) return null
        val parcel = stack.item is PackageItem
        // A Create package can straddle the roller and the receiving cell. Loose stacks
        // already clear the lip. Avoid collision scans altogether at an open exit.
        val lip = if (parcel) cell.relative(direction.opposite) else null
        if (lip != null && !level.isLoaded(lip)) return null
        // During teardown the low roller behind a parcel may already be a full block.
        if (cell.y + 1 < level.maxBuildHeight && level.isEmptyBlock(cell) && level.isEmptyBlock(cell.above()) &&
            (lip == null || lip != cut && level.isEmptyBlock(lip.above()))) return desired

        // Other mods can replace an ItemEntity with a drop of arbitrary size and origin.
        if (!parcel && stack.item.hasCustomEntity(stack)) return desired
        val radius = radius(stack)
        val height = height(stack)
        fun fits(at: Vec3) = fits(level, at, radius, height)
        if (fits(desired)) return desired

        // Clear the lintel behind a wide parcel before trying a lower launch. Keep the
        // normal throw velocity and let vanilla clip the hop against a ceiling.
        val pastLip = if (radius > NUDGE) desired.relative(direction, radius + 1.0 / 64 - NUDGE) else desired
        if (pastLip !== desired && fits(pastLip)) return pastLip
        val low = Vec3(pastLip.x, cell.y + 1.0 - height, pastLip.z)
        return low.takeIf { it.y >= cell.y + RollerDeckFace.UPPER.surface && it.y < desired.y && fits(it) }
    }

    // A replacement can occupy the old controller before its inventory is drained.
    // Prefer the cut itself and keep a displaced drop within one loaded neighbour.
    fun brokenSpawn(level: Level, cut: BlockPos, direction: Direction, stack: ItemStack): Vec3 {
        val floor = Vec3.atBottomCenterOf(cut)
        val origin = floor.add(.0, RollerDeckFace.UPPER.surface, .0)
        val radius = radius(stack)
        val height = height(stack)
        val parcel = stack.item is PackageItem
        if (!parcel || level.getFluidState(cut).isEmpty) {
            if (fits(level, origin, radius, height)) return origin
            // A slab or a hatch can leave enough space against the floor or ceiling.
            if (parcel && height <= 1.0 && !level.getBlockState(cut).isCollisionShapeFullBlock(level, cut)) {
                if (fits(level, floor, radius, height)) return floor
                val top = floor.add(.0, 1 - height, .0)
                if (fits(level, top, radius, height)) return top
            }
        }
        val sides = listOf(Direction.UP, direction.clockWise, direction.counterClockWise,
            direction.opposite, direction, Direction.DOWN)
        for (side in sides) {
            if (side == Direction.DOWN && (!parcel || height > 1)) continue
            val cell = cut.relative(side)
            if (cell.y !in level.minBuildHeight until level.maxBuildHeight || !level.isLoaded(cell)) continue
            if (parcel && !level.getFluidState(cell).isEmpty) continue
            // Start against the shared face. A short package could otherwise fit
            // beyond a closed trapdoor or a wall-mounted panel.
            val at = when (side) {
                Direction.UP -> floor.add(.0, 1.0, .0)
                Direction.DOWN -> floor.subtract(.0, height, .0)
                else -> origin.relative(side, 1.0)
            }
            val gap = maxOf(.0, .5 - radius)
            val path = bounds(at, radius, height).expandTowards(-side.stepX * gap, .0, -side.stepZ * gap)
            val border = level.worldBorder
            if (path.maxY <= level.maxBuildHeight && border.isWithinBounds(path.minX, path.minZ) &&
                border.isWithinBounds(path.maxX, path.maxZ) && level.noBlockCollision(null, path)) return at
        }
        // A fully sealed cell has no safe opening. Keep the drop here so Create
        // can spill its contents without sending cargo through the enclosure.
        return origin
    }

    private fun radius(stack: ItemStack) =
        (if (stack.item is PackageItem) PackageItem.getWidth(stack) else EntityType.ITEM.width) * .5

    private fun height(stack: ItemStack) =
        (if (stack.item is PackageItem) PackageItem.getHeight(stack) else EntityType.ITEM.height).toDouble()

    private fun bounds(at: Vec3, radius: Double, height: Double) =
        AABB(at.x - radius, at.y, at.z - radius, at.x + radius, at.y + height, at.z + radius).deflate(1e-6)

    private fun fits(level: Level, at: Vec3, radius: Double, height: Double): Boolean {
        val box = bounds(at, radius, height)
        return box.maxY <= level.maxBuildHeight && level.worldBorder.isWithinBounds(at.x, at.z, 1e-6 - radius) &&
            level.noBlockCollision(null, box)
    }
}
