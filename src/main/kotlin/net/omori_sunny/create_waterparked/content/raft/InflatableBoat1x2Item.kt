package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LayeredCauldronBlock
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes

open class InflatableBoat1x2Item(properties: Properties) : Item(properties) {
    override fun getName(stack: ItemStack): Component {
        val base = super.getName(stack)
        val rgb = stack.get(DataComponents.DYED_COLOR)?.rgb() ?: return base
        val dye = DyeColor.entries.firstOrNull { (it.textureDiffuseColor xor rgb) and 0xFFFFFF == 0 } ?: return base
        return Component.translatable("color.minecraft." + dye.serializedName).append(" ").append(base)
    }

    override fun hasCustomEntity(stack: ItemStack): Boolean = stack.count == 1

    open fun createBoat(level: Level): InflatableBoat1x2Entity =
        InflatableBoat1x2Entity(ModEntityTypes.INFLATABLE_BOAT_1X2, level)

    internal fun prepare(level: Level, stack: ItemStack, at: Vec3, yaw: Float): InflatableBoat1x2Entity? {
        if (stack.isEmpty || !stack.`is`(this)) return null
        val boat = createBoat(level)
        boat.moveTo(at.x, at.y, at.z, yaw, 0f)
        val box = boat.placementBox(yaw).deflate(1e-6)
        if (!level.worldBorder.isWithinBounds(box) || box.minY < level.minBuildHeight || box.maxY > level.maxBuildHeight ||
            !level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ)) ||
            !level.noCollision(boat, box) || level.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, box).isNotEmpty()) return null
        for (pos in BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            val fluid = level.getFluidState(pos)
            if (!fluid.isEmpty && !fluid.`is`(FluidTags.WATER)) return null
        }
        boat.setHull(stack)
        return boat
    }

    override fun createEntity(world: Level, location: Entity, itemstack: ItemStack): Entity? {
        if (world.isClientSide || location !is ItemEntity || itemstack.count != 1 || location.persistentData.getBoolean(PACKED)) return null
        return prepare(world, itemstack, location.position(), location.yRot)?.also {
            it.xRot = location.xRot
            it.deltaMovement = location.deltaMovement.scale(1.5)
        }
    }

    fun deploy(level: Level, stack: ItemStack, at: Vec3, yaw: Float, rider: Player? = null, velocity: Vec3 = Vec3.ZERO): Boolean {
        if (level.isClientSide || rider?.isPassenger == true) return false
        val boat = prepare(level, stack, at, yaw) ?: return false
        boat.deltaMovement = velocity
        if (!level.addFreshEntity(boat)) return false
        if (rider != null && !rider.startRiding(boat)) {
            boat.discard()
            return false
        }
        return true
    }

    private fun place(level: Level, stack: ItemStack, player: Player, hit: BlockPos, face: Direction, at: Vec3): InteractionResult {
        if (player.isSpectator || !level.mayInteract(player, hit) || !player.mayUseItemAt(hit, face, stack)) return InteractionResult.FAIL
        if (level.isClientSide) return InteractionResult.SUCCESS
        if (!deploy(level, stack, at.add(0.0, -.02, 0.0), player.yRot)) return InteractionResult.FAIL
        stack.consume(1, player)
        return InteractionResult.CONSUME
    }

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        val level = context.level
        val stack = context.itemInHand
        val state = level.getBlockState(context.clickedPos)
        if (state.`is`(Blocks.WATER_CAULDRON) && stack.has(DataComponents.DYED_COLOR)) {
            if (!level.mayInteract(player, context.clickedPos) || !player.mayUseItemAt(context.clickedPos, context.clickedFace, stack)) return InteractionResult.FAIL
            if (level.isClientSide) return InteractionResult.SUCCESS
            // Unlike leather armour, boats stack. Wash exactly one or leave the
            // stack and the water untouched when there is nowhere to put it.
            if (stack.count == 1) stack.remove(DataComponents.DYED_COLOR)
            else {
                val washed = stack.copyWithCount(1).also { it.remove(DataComponents.DYED_COLOR) }
                if (player.inventory.freeSlot < 0 && player.inventory.getSlotWithRemainingSpace(washed) < 0) return InteractionResult.FAIL
                if (!player.inventory.add(washed)) return InteractionResult.FAIL
                stack.shrink(1)
            }
            LayeredCauldronBlock.lowerFillLevel(state, level, context.clickedPos)
            return InteractionResult.CONSUME
        }
        if (context.clickedFace != Direction.UP) return InteractionResult.PASS
        val hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.ANY)
        if (hit.type == HitResult.Type.BLOCK && !level.getFluidState(hit.blockPos).isEmpty && hit.location.y > context.clickLocation.y + 1e-5) return InteractionResult.PASS
        return place(context.level, context.itemInHand, player, context.clickedPos, context.clickedFace, context.clickLocation)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        val hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.ANY)
        if (hit.type != HitResult.Type.BLOCK) return InteractionResultHolder.pass(stack)
        val fluid = level.getFluidState(hit.blockPos)
        if (!fluid.`is`(FluidTags.WATER)) return InteractionResultHolder.pass(stack)
        val at = Vec3(hit.location.x, hit.blockPos.y + fluid.getHeight(level, hit.blockPos).toDouble(), hit.location.z)
        return InteractionResultHolder(place(level, stack, player, hit.blockPos, hit.direction, at), stack)
    }
}

private const val PACKED = "WaterparkedPacked"

/** Dropping a recovered boat must bypass automatic inflation, even when the water is clear. */
internal fun dropPackedBoat(world: Level, at: Vec3, stack: ItemStack): Boolean {
    val drop = ItemEntity(world, at.x, at.y, at.z, stack)
    drop.persistentData.putBoolean(PACKED, true)
    drop.setDefaultPickUpDelay()
    return world.addFreshEntity(drop)
}
