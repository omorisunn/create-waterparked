package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.api.equipment.goggles.IProxyHoveringInformation
import com.simibubi.create.content.equipment.wrench.IWrenchable
import com.simibubi.create.content.kinetics.base.IRotate
import com.simibubi.create.foundation.block.IBE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.*
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.*
import net.minecraft.world.level.block.*
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.BlockEvent
import net.neoforged.neoforge.fluids.FluidUtil
import net.omori_sunny.create_waterparked.content.park.BeachBallItem

internal fun BlockPos.plusCell(c: Cell) = offset(c.x,c.y,c.z)
internal fun BlockGetter.machine(pos: BlockPos) = (getBlockEntity(pos) as? WorkHost)?.work

/** Expandable cells resolve through a checked BE. Other fixtures retain their original proxy rules. */
abstract class WorkPart(properties: Properties) : Block(properties), IWrenchable {
    abstract fun anchor(pos: BlockPos, state: BlockState): BlockPos
    internal val expandable get() = this is SpillwayCell || this is ParkworkBlock && spec.expandable
    internal val isSpillway get() = this is SpillwayCell && kind==WorkKind.FLUME_SPILLWAY || this is ParkworkBlock && spec.spillway
    override fun neighborChanged(state: BlockState,level: Level,pos: BlockPos,block: Block,from: BlockPos,moving: Boolean) {
        super.neighborChanged(state,level,pos,block,from,moving)
        if (expandable && level is ServerLevel && !SpillwayTransaction.busy(level,pos)) level.spillAt(pos)?.let {
            if (!isSpillway && block is WorkPart) it.root()?.checkStructure=true
            it.updatePorts(level)
        }
    }
    override fun getCloneItemStack(state: BlockState,hit: HitResult,level: LevelReader,pos: BlockPos,player: Player): ItemStack {
        if (this !is SpillwayCell) return super.getCloneItemStack(state,hit,level,pos,player)
        val size=WorkSize.entries[state.getValue(SpillwayCell.SIZE)-1]
        return ItemStack(ParkworkRegistry.itemsBySpec.getValue(WorkSpec(kind,size)).get())
    }
    override fun onDestroyedByPlayer(state: BlockState,level: Level,pos: BlockPos,player: Player,willHarvest: Boolean,fluid: FluidState): Boolean {
        if (!expandable) return super.onDestroyedByPlayer(state,level,pos,player,willHarvest,fluid)
        return level is ServerLevel && SpillwayTransaction.cut(level,pos,player,willHarvest,false)
    }
    override fun onSneakWrenched(state: BlockState,context: UseOnContext): InteractionResult {
        if (!expandable) return super.onSneakWrenched(state,context)
        val world=context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        val player=context.player ?: return InteractionResult.FAIL
        return if (SpillwayTransaction.cut(world,context.clickedPos,player,true,true)) InteractionResult.CONSUME else InteractionResult.FAIL
    }
    override fun onBlockExploded(state: BlockState,level: Level,pos: BlockPos,explosion: Explosion) {
        if (expandable && level is ServerLevel) SpillwayTransaction.forced(level,pos,explosion)
        super.onBlockExploded(state,level,pos,explosion)
    }
    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        if (expandable && hit.direction.axis.isHorizontal && hit.direction.axis != state.getValue(FACING).axis) {
            val item=((stack.item as? BlockItem)?.block as? ParkworkBlock)?.spec
            val n=if (this is ParkworkBlock) spec.size.span else state.getValue(SpillwayCell.SIZE)
            val target=if (this is ParkworkBlock) spec.kind else (this as SpillwayCell).kind
            if (item?.kind == target && item.size.span==n) {
                // FAIL falls through to BlockItem.useOn in ServerPlayerGameMode; never place a new base on rejection.
                if (level is ServerLevel && !SpillwayTransaction.extend(level,player,hand,hit)) return ItemInteractionResult.CONSUME
                return ItemInteractionResult.sidedSuccess(level.isClientSide)
            }
        }
        val root = if (expandable) level.spillAt(pos)?.root()?.pos ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION else anchor(pos,state)
        if (stack.item is BeachBallItem && !expandable && level.isLoaded(root) && level.machine(root)?.spec?.kind == WorkKind.BALL_SPOUT)
            return BallFeeder.load(level,root,player,hand,stack,hit)
        if (stack.isEmpty || !level.isLoaded(root) || !player.mayBuild() || !level.mayInteract(player,root))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        val work = level.machine(root) ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (FluidUtil.getFluidHandler(stack).isEmpty) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (level.isClientSide || FluidUtil.interactWithFluidHandler(player,hand,work))
            return ItemInteractionResult.sidedSuccess(level.isClientSide)
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
    }

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val root = anchor(context.clickedPos,state)
        val player = context.player ?: return InteractionResult.PASS
        val level = context.level
        if (expandable) {
            if (level is ServerLevel && !SpillwayTransaction.rotate(level,context.clickedPos,player)) return InteractionResult.FAIL
            return InteractionResult.sidedSuccess(level.isClientSide)
        }
        if (!level.isLoaded(root) || !level.mayInteract(player,root)) return InteractionResult.FAIL
        val host = level.getBlockState(root)
        if (host.block !is ParkworkBlock) return InteractionResult.PASS
        if (!level.isClientSide) {
            val fixture = host.block as? FixtureBlock
            if (fixture != null && !fixture.clearToRotate(level,root,host,player)) return InteractionResult.FAIL
            if (host.block is FountainBlock) {
                if (level.setBlockAndUpdate(root,FountainBlock.turn(host))) level.machine(root)?.resetJetPaths()
            } else if (level.setBlockAndUpdate(root,host.rotate(Rotation.CLOCKWISE_90)) &&
                (host.block as ParkworkBlock).spec.kind.fixture != null) level.machine(root)?.resetJetPaths()
            IWrenchable.playRotateSound(level,root)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }
}

open class ParkworkBlock(val spec: WorkSpec, properties: Properties) : WorkPart(properties), EntityBlock {
    init { registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH)) }
    override fun anchor(pos: BlockPos, state: BlockState) = pos
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) { builder.add(FACING) }
    override fun rotate(state: BlockState, rot: Rotation): BlockState = state.setValue(FACING,rot.rotate(state.getValue(FACING)))
    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state,mirror.getRotation(state.getValue(FACING)))
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity =
        if (spec.isWheel) WheelEntity(pos,state) else ParkworkBlockEntity(pos,state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? {
        if (level.isClientSide && spec.kind == WorkKind.BUBBLE_LIFT) return BlockEntityTicker { world,_,_,be ->
            if (!be.isRemoved && be is WorkHost) with(be.work) { bubble?.client(world,facing,ends,displayRpm) }
        }
        if (level.isClientSide && spec.kind == WorkKind.WHIRLPOOL_JET) return BlockEntityTicker { world,_,_,be ->
            if (!be.isRemoved && be is WorkHost) with(be.work) { whirlpool?.pulse(world,facing,spec.jets,ends) }
        }
        if (level.isClientSide && !spec.isWheel) return null
        return BlockEntityTicker { world,_,_,be ->
            if (be is WheelEntity) be.tick()
            if (world is ServerLevel && !be.isRemoved) (be as? WorkHost)?.work?.tick(world)
        }
    }

    internal open val frame get() = ParkworkRegistry.proxy.get()
    private val shell by lazy {
        spec.cells.filter { it != Cell.ORIGIN && !spec.expandable }.associateWith { frame.part(it,spec.size,spec.flume) }
    }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val world = context.level
        val player = context.player
        if (spec.expandable) {
            val face=context.horizontalDirection.opposite
            if (!SpillwayTransaction.canPlace(context,SpillwayLayout(spec.size,kind=spec.kind).oriented(face.turn),face)) return null
            return defaultBlockState().setValue(FACING,face)
        }
        // Pool-wall paddles and floor diffusers fit in plain still water.
        // Do not clear seagrass, bubble columns or waterlogged blocks.
        val submerged = spec.kind == WorkKind.WAVE_MAKER || spec.kind == WorkKind.BUBBLE_LIFT
        fun blocked(state: BlockState) = when {
            state.isAir -> false
            submerged && state.`is`(Blocks.WATER) && state.fluidState.isSource -> false
            else -> spec.kind == WorkKind.BUBBLE_LIFT || !state.fluidState.isEmpty
        }
        if (submerged && (!world.isLoaded(context.clickedPos) || blocked(world.getBlockState(context.clickedPos)))) return null
        for ((cell,part) in shell) {
            val p = context.clickedPos.plusCell(cell)
            if (!world.isLoaded(p) || world.isOutsideBuildHeight(p) || !world.worldBorder.isWithinBounds(p)) return null
            if (player != null && (!world.mayInteract(player,p) || !player.mayUseItemAt(p,context.clickedFace,context.itemInHand))) return null
            val old = world.getBlockState(p)
            if (old.hasBlockEntity() || !old.canBeReplaced() || blocked(old) ||
                !world.isUnobstructed(part,p,CollisionContext.empty())) return null
        }
        return defaultBlockState().setValue(FACING,context.horizontalDirection.opposite)
    }
    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        super.setPlacedBy(level,pos,state,placer,stack)
        if (level !is ServerLevel) return
        if (spec.expandable) return
        for ((cell,part) in shell) {
            val p = pos.plusCell(cell)
            if (!level.getBlockState(p).canBeReplaced() || !level.setBlock(p,part,UPDATE_ALL)) {
                level.destroyBlock(pos,true)
                return
            }
        }
    }
    internal fun intact(world: ServerLevel, pos: BlockPos): Boolean = shell.all { (c,state) ->
        val p = pos.plusCell(c)
        !world.isLoaded(p) || world.getBlockState(p) === state
    }
    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (replacement.block === this) return
        if (spec.expandable && level is ServerLevel) SpillwayTransaction.forced(level,pos)
        else if (level is ServerLevel && !level.restoringBlockSnapshots) {
            for ((cell,part) in shell) {
                val p = pos.plusCell(cell)
                if (level.isLoaded(p) && level.getBlockState(p) === part) level.removeBlock(p,false)
            }
            level.updateNeighborsAt(pos,this)
        }
        IBE.onRemove(state,level,pos,replacement)
    }
    override fun isSignalSource(state: BlockState) = true
    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, d: Direction) = level.machine(pos)?.signal ?: 0
    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = level.machine(pos)?.analog ?: 0
}

/** A bevel gearbox under the wheel takes a single central vertical shaft, not two off-centre shafts. */
class WheelBlock(spec: WorkSpec, properties: Properties) : ParkworkBlock(spec,properties), IRotate {
    override fun getRotationAxis(state: BlockState) = Direction.Axis.Y
    override fun hasShaftTowards(world: LevelReader, pos: BlockPos, state: BlockState, face: Direction) = face == Direction.DOWN
}

open class ParkworkProxyBlock(properties: Properties) : WorkPart(properties), IProxyHoveringInformation {
    init { registerDefaultState(defaultBlockState().setValue(FLUME,false)) }
    companion object {
        private val INDEX = IntegerProperty.create("cell",0,17)
        private val HALF = BooleanProperty.create("half_width")
        private val FLUME = BooleanProperty.create("flume")
        private val shapes = Array(36) { i ->
            val size = if (i < 18) WorkSize.LARGE else WorkSize.JUMBO
            val spec = WorkSpec.all.first { it.size == size && it.isWheel }
            val b = spec.bounds(Cell.decode(i%18))
            Shapes.box(b[0]/16.0,b[1]/16.0,b[2]/16.0,b[3]/16.0,b[4]/16.0,b[5]/16.0)
        }
    }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) { builder.add(INDEX,HALF,FLUME) }
    fun part(c: Cell, size: WorkSize, flume: Boolean = false): BlockState = defaultBlockState().setValue(INDEX,c.index)
        .setValue(HALF,size == WorkSize.LARGE).setValue(FLUME,flume)
    override fun anchor(pos: BlockPos, state: BlockState) = pos.plusCell(Cell.decode(state.getValue(INDEX)).back)
    override fun getInformationSource(level: Level, pos: BlockPos, state: BlockState) = owner(level,pos,state) ?: pos
    internal fun owner(level: Level, pos: BlockPos, state: BlockState): BlockPos? {
        val c = Cell.decode(state.getValue(INDEX)); val root = anchor(pos,state)
        if (!level.isLoaded(root)) return null
        val spec = (level.getBlockState(root).block as? ParkworkBlock)?.spec ?: return null
        return root.takeIf { c != Cell.ORIGIN && c in spec.cells && state === part(c,spec.size,spec.flume) }
    }
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        if (state.getValue(FLUME)) FlumeBasin.of(if (state.getValue(HALF)) WorkSize.LARGE else WorkSize.JUMBO)
            .shape(Cell.decode(state.getValue(INDEX)))
        else shapes[state.getValue(INDEX) + if (state.getValue(HALF)) 0 else 18]
    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) = getShape(state,level,pos,context)
    override fun getRenderShape(state: BlockState) = RenderShape.INVISIBLE
    private fun relay(state: BlockState, level: BlockGetter, pos: BlockPos): ParkworkMachine? {
        if (state.getValue(FLUME) && level is Level) return owner(level,pos,state)?.let(level::machine)
        val c = Cell.decode(state.getValue(INDEX))
        if (c.y != 0 || (c.x == 0) == (c.z == 0)) return null
        val p = anchor(pos,state)
        return if (level is Level && level.isLoaded(p)) level.machine(p) else null
    }
    override fun isSignalSource(state: BlockState) = true
    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, d: Direction) = relay(state,level,pos)?.signal ?: 0
    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = relay(state,level,pos)?.analog ?: 0
    override fun getCloneItemStack(state: BlockState, hit: HitResult, level: LevelReader, pos: BlockPos, player: Player): ItemStack {
        val root = anchor(pos,state)
        return if (level.hasChunkAt(root)) ItemStack(level.getBlockState(root).block) else ItemStack.EMPTY
    }
    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val root = owner(context.level,context.clickedPos,state) ?: return InteractionResult.PASS
        val player = context.player ?: return InteractionResult.PASS
        if (!context.level.mayInteract(player,root)) return InteractionResult.FAIL
        val target = context.level.getBlockState(root)
        val hit = BlockHitResult(context.clickLocation,context.clickedFace,root,context.isInside)
        return (target.block as ParkworkBlock).onSneakWrenched(target,UseOnContext(player,context.hand,hit))
    }
    override fun onDestroyedByPlayer(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                     willHarvest: Boolean, fluid: FluidState): Boolean {
        if (level !is ServerLevel || !level.isLoaded(anchor(pos,state))) return false
        val root = owner(level,pos,state) ?: return level.removeBlock(pos,false)
        if (!level.mayInteract(player,root) || NeoForge.EVENT_BUS.post(BlockEvent.BreakEvent(level,root,level.getBlockState(root),player)).isCanceled)
            return false
        return level.destroyBlock(root,willHarvest && !player.isCreative,player)
    }
    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !level.restoringBlockSnapshots && replacement.block !== this && !SpillwayTransaction.busy(level,pos))
            owner(level,pos,state)?.let { level.destroyBlock(it,true) }
        super.onRemove(state,level,pos,replacement,moving)
    }
    // If the owner was broken across an unloaded chunk edge, clear only the orphan, never load its chunk.
    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level is ServerLevel) level.scheduleTick(pos,this,100)
    }
    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (level.isLoaded(anchor(pos,state)) && owner(level,pos,state) == null) level.removeBlock(pos,false)
        else level.scheduleTick(pos,this,200)
    }
}
