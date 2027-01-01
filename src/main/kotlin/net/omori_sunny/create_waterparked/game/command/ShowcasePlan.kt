package net.omori_sunny.create_waterparked.game.command

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.*
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** Immutable after construction. Iteration order is commit order; the reverse is safe teardown order. */
internal class ShowcasePlan(val origin: BlockPos) {
    fun at(x: Int,y: Int,z: Int) = origin.offset(x,y,z)
    val box = AABB(origin).expandTowards(19.0,8.0,12.0)
    val blocks = linkedMapOf<BlockPos,BlockState>()
    val hosts = linkedMapOf<BlockPos,MutableMap<Int,Int>>()
    val mainTank = at(3,3,4)
    val supply = at(12,3,1)
    val collector = at(17,3,1)
    val chest = at(4,3,9)
    val motor = at(12,4,1)
    val sample = at(9,3,4)
    val pump = at(13,3,1)
    val framePositions = (2..10).map { at(it,4,8) }
    val mainHosts = linkedSetOf<BlockPos>()
    val tanks = listOf(mainTank,supply,collector)
    private fun place(p: BlockPos,state: BlockState) {
        check(box.contains(p.x+.5,p.y+.5,p.z+.5) && blocks.put(p,state) == null) { "Duplicate or invalid block $p" }
    }
    private fun put(x: Int,y: Int,z: Int,block: Block) = place(at(x,y,z),block.defaultBlockState())
    private fun slot(pos: BlockPos,index: Int,word: Int) {
        val c = MicroCell(word)
        check(index in 0..26 && (c.part != FLUID_PORT || c.face.centerIndex == index))
        check(hosts.getOrPut(pos) { linkedMapOf() }.put(index,word) == null)
    }

    init {
        val power = setOf(at(4,2,4),at(15,2,1))
        for (y in 0..2) for (x in 0..19) for (z in 0..12) {
            if (y > 0 && x in 13..17 && z in 4..9 || at(x,y,z) in power) continue
            val rim = x == 0 || x == 19 || z == 0 || z == 12
            val pool = x in 12..18 && z in 3..10
            put(x,y,z,when {
                y == 0 -> Blocks.POLISHED_ANDESITE
                rim && (x+z)%4 == 0 -> Blocks.SEA_LANTERN
                rim && y == 1 -> AllBlocks.BRASS_BLOCK.get()
                rim || pool || x == 11 -> Blocks.SMOOTH_QUARTZ
                y == 1 -> Blocks.CYAN_CONCRETE
                x in 2..10 && z in 3..6 -> Blocks.QUARTZ_BRICKS
                (x+z)%2 == 0 -> Blocks.LIGHT_BLUE_CONCRETE
                else -> Blocks.CYAN_CONCRETE
            })
        }
        for (x in 2..10) {
            for (y in 3..5) put(x,y,2,if (y == 5 && x%2 == 0) Blocks.SEA_LANTERN else Blocks.SMOOTH_QUARTZ)
            put(x,3,7,if (x%2 == 0) Blocks.STRIPPED_SPRUCE_LOG else Blocks.SPRUCE_PLANKS)
            put(x,4,7,Blocks.STRIPPED_BIRCH_WOOD)
            put(x,5,7,if (x%2 == 0) Blocks.RED_WOOL else Blocks.WHITE_WOOL)
            put(x,5,8,if (x%2 == 0) Blocks.RED_WOOL else Blocks.WHITE_WOOL)
        }
        for ((k,word) in ShowcaseCircuit.layout) {
            val p = at(4+k.bx,3+k.by,4+k.bz)
            slot(p,k.index,word); mainHosts.add(p)
        }
        repeat(27) { i -> slot(sample,i,COPPER_PIPE.word(N)) }
        // The independent bench demonstrates Create pressure, not a synthetic drain on a pipe.
        for ((i,word) in ShowcaseCircuit.bench.withIndex()) slot(at(15+i/3,3,1),12+i%3,word)
        for (p in hosts.keys) place(p,MicroRegistry.block.get().defaultBlockState())
        for (p in tanks) place(p,AllBlocks.FLUID_TANK.get().defaultBlockState())
        place(chest,Blocks.CHEST.defaultBlockState().setValue(HORIZONTAL_FACING,Direction.SOUTH))
        place(pump,AllBlocks.MECHANICAL_PUMP.get().defaultBlockState().setValue(FACING,Direction.EAST))
        place(at(14,3,1),AllBlocks.FLUID_PIPE.get().defaultBlockState().setValue(WEST,true).setValue(EAST,true)
            .setValue(NORTH,false).setValue(SOUTH,false).setValue(UP,false).setValue(DOWN,false))
        place(at(13,4,1),AllBlocks.COGWHEEL.get().defaultBlockState().setValue(AXIS,Direction.Axis.X))
        for (y in 1..2) for (x in 13..17) for (z in 4..9) put(x,y,z,Blocks.WATER)
        for (p in power) place(p,Blocks.REDSTONE_BLOCK.defaultBlockState())
        place(motor,AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING,Direction.EAST))
    }

    fun contents(): List<ItemStack> = buildList {
        // Only the first row of the chest is mirrored by the nine display frames.
        for (item in ModItems.parkGear.take(framePositions.size)) add(ItemStack(item).apply {
            if (item === ModItems.BRASS_WATER_BLASTER) set(ModDataComponents.BLASTER_WATER,1000)
        })
        for (item in MicroRegistry.orderedCreativeItems()) {
            if ((item as? MicroPartItem)?.part == CREATIVE_PUMP) continue
            add(ItemStack(item,16))
        }
        add(AllItems.WRENCH.asStack())
        for (boat in listOf(ModItems.INFLATABLE_BOAT_1X2,ModItems.INFLATABLE_BOAT_2X2)) add(ItemStack(boat).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(DyeColor.RED.textureDiffuseColor,true))
        })
        add(ItemStack(Items.BLUE_DYE)); add(ItemStack(Items.WATER_BUCKET)); add(ItemStack(ModItems.COKE_TUBE_DRINK))
        check(size == 27)
    }
}
