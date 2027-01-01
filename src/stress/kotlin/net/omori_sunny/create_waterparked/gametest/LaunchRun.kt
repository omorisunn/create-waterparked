package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** Alternate two real boats through an obstructed berth, a powered current and a retrieval hook. */
internal class LaunchRun(private val test: GameTestHelper) {
    private val world = test.level
    private val jet = BlockPos(1, 2, 2)
    private val dock = jet.above()
    private val pos = test.absolutePos(dock)
    private val barrier = dock.east(2)
    private val hook = ModItems.BRASS_BOAT_HOOK
    private val guest = test.makeMockPlayer(GameType.SURVIVAL)
    private val stock = listOf(ModItems.INFLATABLE_BOAT_1X2, ModItems.INFLATABLE_BOAT_2X2).mapIndexed { i, item ->
        ItemStack(item).apply {
            set(DataComponents.CUSTOM_NAME, Component.literal("Ferry ${i + 1}"))
            set(DataComponents.DYED_COLOR, DyedItemColor(if (i == 0) 0x1eaca0 else 0xc63935, true))
        }
    }
    private val vessels get() = world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, test.bounds)
    private val rack get() = test.getBlockEntity<BrassRaftDockBlockEntity>(dock)

    init {
        for (x in 1..24) for (z in 0..4) for (y in 1..2) {
            val boundary = y == 1 || z == 0 || z == 4 || x == 1 || x == 24
            val block = if (boundary) Blocks.PRISMARINE else Blocks.WATER
            world.setBlock(test.absolutePos(BlockPos(x, y, z)), block.defaultBlockState(), Block.UPDATE_CLIENTS)
        }
        test.setBlock(jet, ModBlocks.BRASS_CURRENT_JET.get().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST))
        test.setBlock(jet.south(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.NORTH))
        test.getBlockEntity<CreativeMotorBlockEntity>(jet.south()).generatedSpeed.setValue(32)
        test.setBlock(dock, ModBlocks.BRASS_RAFT_DOCK.get().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST))
        guest.setPos(Vec3.atBottomCenterOf(pos.east(8).north(2)))
        guest.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(hook))
    }

    fun step(tick: Int) {
        val item = stock[(tick / 80) % 2]
        when (tick % 80) {
            0 -> {
                check(vessels.isEmpty() && !rack.occupied)
                val port = checkNotNull(world.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP))
                check(port.insertItem(0, item.copy(), false).isEmpty)
                test.setBlock(jet.west(), Blocks.REDSTONE_BLOCK)
                test.setBlock(barrier, Blocks.GLASS)
                test.setBlock(dock.west(), Blocks.REDSTONE_BLOCK)
            }
            4 -> {
                check(vessels.isEmpty() && rack.occupied)
                test.setBlock(barrier, Blocks.AIR)
            }
            8 -> {
                check(vessels.isEmpty() && rack.occupied && test.getBlockState(dock).getValue(POWERED))
                test.setBlock(dock.west(), Blocks.AIR)
            }
            10 -> test.setBlock(dock.west(), Blocks.REDSTONE_BLOCK)
            18 -> {
                val boat = vessels.single()
                check(!rack.occupied && ItemStack.matches(boat.createItemStack(), item))
                check(test.getBlockState(jet).getValue(POWERED) && kotlin.math.abs(boat.x - (pos.x + 3.5)) < .01)
                test.setBlock(dock.west(), Blocks.AIR)
                test.setBlock(jet.west(), Blocks.AIR)
            }
            60 -> {
                val boat = vessels.single()
                check(boat.x > pos.x + 6.5) { "Current moved the boat only ${boat.x - pos.x - 3.5} blocks" }
                // Mock players do not tick. Advance past the previous use cooldown.
                guest.cooldowns.removeCooldown(hook)
                guest.lookAt(EntityAnchorArgument.Anchor.EYES, boat.boundingBox.center)
                check(hook.use(world, guest, InteractionHand.MAIN_HAND).result.consumesAction())
                val slot = guest.inventory.items.indices.single { ItemStack.matches(item, guest.inventory.items[it]) }
                check(ItemStack.matches(item, guest.inventory.removeItemNoUpdate(slot)))
                check(boat.isRemoved)
            }
            79 -> {
                check(vessels.isEmpty() && !rack.occupied && guest.inventory.items.count { !it.isEmpty } == 1)
                check(world.getEntitiesOfClass(ItemEntity::class.java, test.bounds).isEmpty())
            }
        }
    }
}
