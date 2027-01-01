package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.vehicle.Boat
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity

internal enum class LotusBloom : StringRepresentable {
    BUD, OPEN, FADING, PINNED;

    override fun getSerializedName() = name.lowercase()
    val transient get() = this == OPEN || this == FADING
    val brightness get() = if (this == BUD) 3 else 14
    fun contact() = if (this == PINNED) PINNED else OPEN
    fun advance() = when (this) {
        OPEN -> FADING
        FADING -> BUD
        else -> this
    }
    fun toggle() = if (this == PINNED) BUD else PINNED
    fun printed() = if (transient) BUD else this
}

/**
 * The lantern occupies air above the source. Boats and swimmers touch its cell without colliding.
 * Two short phases keep the lamp open under a resting boat, without polling entities or tracking IDs.
 */
internal class FloatingLotusLanternBlock(properties: Properties) : Block(properties), IWrenchable, SchematicStateFilter {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(BLOOM, LotusBloom.BUD))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(BLOOM)
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().takeIf { context.level.getBlockState(context.clickedPos).isAir }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        val bed = level.getBlockState(pos.below())
        return (bed.`is`(Blocks.WATER) || bed.block is GlazedPoolPlanterBlock) && bed.fluidState.isSource
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos) =
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState() else state

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        if (state.getValue(BLOOM) == LotusBloom.BUD) BUD else FLOWER

    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS

    override fun filterStates(existing: BlockEntity?, requested: BlockState): BlockState =
        requested.setValue(BLOOM, requested.getValue(BLOOM).printed())

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        if (level !is ServerLevel) return
        // A schematic may supply the flower before the destination has been filled.
        if (!state.canSurvive(level, pos)) level.scheduleTick(pos, this, 1)
        else if (state.getValue(BLOOM).transient) level.scheduleTick(pos, this, PHASE_TICKS)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (!state.canSurvive(level, pos)) {
            level.destroyBlock(pos, true)
            return
        }
        val bloom = state.getValue(BLOOM)
        if (bloom.transient) level.setBlock(pos, state.setValue(BLOOM, bloom.advance()), UPDATE_CLIENTS)
    }

    private fun visitor(entity: Entity): Boolean {
        if (!entity.isAlive || entity.isPassenger || entity.isSpectator || entity.noPhysics) return false
        return when (entity) {
            is Player -> entity !is FakePlayer && entity.isInWater && !entity.abilities.flying
            is InflatableBoat1x2Entity -> entity.slidePose == null && entity.pose != Pose.SITTING
            is Boat -> true
            else -> false
        }
    }

    override fun entityInside(state: BlockState, level: Level, pos: BlockPos, entity: Entity) {
        if (level !is ServerLevel) return
        val bloom = state.getValue(BLOOM)
        if (bloom.contact() == bloom || !visitor(entity) || level.getBlockState(pos) !== state) return
        if (level.setBlock(pos, state.setValue(BLOOM, bloom.contact()), UPDATE_CLIENTS) && bloom == LotusBloom.BUD) {
            level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, .55f, 1.18f)
            level.sendParticles(ParticleTypes.END_ROD, pos.x + .5, pos.y + .28, pos.z + .5, 3, .16, .05, .16, .005)
        }
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (player is FakePlayer || !player.isAlive || player.isSpectator || !player.mainHandItem.isEmpty ||
            !player.mayBuild() || !level.mayInteract(player, pos)) return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state) {
            val next = state.getValue(BLOOM).toggle()
            if (level.setBlock(pos, state.setValue(BLOOM, next), UPDATE_CLIENTS)) {
                val sound = if (next == LotusBloom.PINNED) SoundEvents.COPPER_BULB_TURN_ON else SoundEvents.COPPER_BULB_TURN_OFF
                level.playSound(null, pos, sound, SoundSource.BLOCKS, .65f, 1.25f)
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        const val ID = "floating_lotus_lantern"
        private const val PHASE_TICKS = 30
        private val CODEC = simpleCodec(::FloatingLotusLanternBlock)
        val BLOOM: EnumProperty<LotusBloom> = EnumProperty.create("bloom", LotusBloom::class.java)
        private val BUD = box(2.0, -1.75, 2.0, 14.0, 7.0, 14.0)
        private val FLOWER = box(1.0, -1.75, 1.0, 15.0, 4.5, 15.0)
    }
}
