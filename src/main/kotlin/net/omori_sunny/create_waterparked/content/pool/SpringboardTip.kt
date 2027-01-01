package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities

/** Render anchor for a moving lip. No ticker, saved animation or packets. */
internal class SpringboardTip(pos: BlockPos, state: BlockState) :
    BlockEntity(ModBlockEntities.SPRINGBOARD_TIP,pos,state)
