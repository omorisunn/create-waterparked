package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.TagParser
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.EnderChestBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkType
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.ChunkDataEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object LegacyPoolBlocksGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun legacyBoothConvertsOnce(test: GameTestHelper) {
        val old = "create_waterparked:brass_ender_locker"
        val key = ResourceLocation.parse(old)
        test.assertTrue(key !in BuiltInRegistries.BLOCK.keySet() && key !in BuiltInRegistries.ITEM.keySet(),
            "Removed storage must not occupy a registry entry")
        val stack = ItemStack.parseOptional(test.level.registryAccess(),
            TagParser.parseTag("""{id:"$old",count:16}"""))
        test.assertTrue(stack.`is`(Items.ENDER_CHEST) && stack.count == 16, "Old inventory stack must retain its count")
        val state = """{Name:"$old",Properties:{facing:east,waterlogged:"true"}}"""
        val block = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), TagParser.parseTag(state))
        test.assertTrue(block.`is`(Blocks.ENDER_CHEST) && block.getValue(WATERLOGGED) &&
            block.getValue(HORIZONTAL_FACING) == Direction.EAST, "Old fixture orientation or water lost")

        // Simulate the stage of ChunkSerializer.read before postLoad restores vanilla block entities.
        val chunk = LevelChunk(test.level, ChunkPos(0, 0))
        val section = chunk.getSection(chunk.getSectionIndex(0))
        section.setBlockState(0, 0, 0, block)
        section.setBlockState(1, 0, 0, Blocks.ENDER_CHEST.defaultBlockState())
        val tag = TagParser.parseTag("""{sections:[{block_states:{palette:[$state]}}],block_entities:[{id:"minecraft:ender_chest",x:1,y:0,z:0}]}""")
        NeoForge.EVENT_BUS.post(ChunkDataEvent.Load(chunk, tag, ChunkType.LEVELCHUNK))
        test.assertTrue(chunk.blockEntities[BlockPos.ZERO] is EnderChestBlockEntity && chunk.isUnsaved,
            "Converted chest must render and be saved")
        test.assertTrue(chunk.blockEntities.size == 1, "A vanilla chest with saved data must be left to postLoad")
        test.succeed()
    }
}
