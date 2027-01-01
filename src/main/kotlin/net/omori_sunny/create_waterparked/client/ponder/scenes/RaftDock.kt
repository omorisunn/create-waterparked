package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.createmod.ponder.api.PonderPalette.RED
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.HopperBlock.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlock.Companion.STOCK
import net.omori_sunny.create_waterparked.content.dock.DockStock
import net.omori_sunny.create_waterparked.content.dock.LaunchLane
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** Show a blocked berth, a successful launch and both ways of getting the boat back. */
internal fun Story.raftDock() {
    val pier = BlockPos(1, 3, 5)
    val tip = pier.center().add(.0, .55, .0)
    val onWater = pier.east(LaunchLane.DISTANCE).below().center().add(.0, .34, .0)
    val empty = ModBlocks.BRASS_RAFT_DOCK.get().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST)
    val loaded = empty.setValue(STOCK, DockStock.TANDEM)
    val obstruction = pier.east(2)
    val gauge = pier.south()
    val power = pier.north()
    val raftItem = ModItems.INFLATABLE_BOAT_1X2

    scene.scaleSceneView(.67f)
    beat(tip) {
        world.setBlock(pier, empty, false)
        show(pier)
        val a = pier.east().north().center().add(-.46, -.54, -.46)
        val b = a.add(3.92, .0, .0)
        val c = b.add(.0, .0, 2.92)
        val d = a.add(.0, .0, 2.92)
        line(a, b, BLUE, 90)
        line(b, c, BLUE, 90)
        line(c, d, BLUE, 90)
        line(d, a, BLUE, 90)
    }
    val comparator = Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH)
    beat(gauge.center()) {
        world.setBlock(gauge, comparator, false)
        show(gauge)
        click(tip, raftItem)
        waitFor(18)
        world.setBlock(pier, loaded, false)
        world.setBlock(gauge, comparator.setValue(POWERED, true), false)
        scene.effects().indicateRedstone(gauge)
    }
    lateinit var raft: Actor
    beat(obstruction.above().center()) {
        place(obstruction, Blocks.GLASS)
        click(tip, ModItems.BRASS_BOAT_HOOK)
        focus(obstruction.center(), RED, 1.05, 42)
        waitFor(45)
        world.setBlock(obstruction, Blocks.AIR.defaultBlockState(), false)
        click(tip)
        waitFor(12)
        world.setBlock(pier, empty, false)
        world.setBlock(gauge, comparator, false)
        line(tip, onWater, GREEN, 29)
        raft = boat(onWater)
    }
    beat(onWater) {
        click(onWater, ModItems.BRASS_BOAT_HOOK)
        waitFor(20)
        line(onWater, tip, BLUE, 24)
        remove(raft)
        val recovered = stack(onWater, raftItem)
        move(recovered, onWater, tip, 24, arc = .9)
        remove(recovered, 25)
    }
    beat(power.center()) {
        world.setBlock(gauge, Blocks.HOPPER.defaultBlockState().setValue(FACING, Direction.NORTH), false)
        val feed = gauge.above().center()
        val delivery = stack(feed, raftItem)
        move(delivery, feed, gauge.center(), 18)
        remove(delivery, 19)
        waitFor(20)
        world.setBlock(pier, loaded, false)
        waitFor(23)
        place(power, Blocks.REDSTONE_BLOCK)
        scene.effects().indicateRedstone(pier)
        world.setBlock(pier, empty.setValue(POWERED, true), false)
        val dispatched = boat(onWater)
        move(dispatched, onWater, onWater.add(4.0, .0, .0), 44)
    }
    beat(tip) {
        world.setBlock(power, Blocks.AIR.defaultBlockState(), false)
        world.setBlock(gauge, Blocks.AIR.defaultBlockState(), false)
        world.setBlock(pier, loaded, false)
        click(tip, sneak = true)
        waitFor(28)
        world.setBlock(pier, empty, false)
        val packed = stack(tip, raftItem)
        move(packed, tip, tip.add(.0, .95, .0), 19)
        remove(packed, 42)
    }
}
